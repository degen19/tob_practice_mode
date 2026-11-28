"""PPO for where Bloat players stand between swings, and whether a staller stalls after a swing.

The policy picks, every walking tick a player is free to move, one tile within a run of where they stand. It can
only pick tiles that keep their next swing on time (a swing that's due must be taken if any tile in reach is
free), so nobody loses a tick by construction; within that it learns to keep players out of each other's sight
and his. Each tile is scored by a linear function of its features (one weight set per role), softmax over the
tiles; stallers also get a logistic stall/no-stall choice after each swing.

The return of a room is -(ticks) - NECK*pnecks - DEATH*deaths - STUN*stuns - OVERLAP*(player pairs in each other's
sight while one of them is in his), and every decision in the room shares it (advantage = return - batch mean,
normalised). Updates are PPO's clipped surrogate on that.

python3 ppo.py <procedure.json> <out.json> [iterations] [rooms per iteration]
python3 ppo.py eval <procedure.json> <policy.json> [rooms]
"""
import json
import math
import os
import random
import statistics
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import team
from team import OUTER, RING_SET, footprint, in_reach, plan_tile, ray_clear, route, steps_to

FEATURES = ["seen", "mates_see", "exposed_see", "stallers_see", "lane", "hand_next", "hand_soon", "slack", "moved", "under", "front", "stay", "hidden_way"]
STALL_FEATURES = ["bias", "seen", "hp", "necks", "mates_see", "late"]
NECK, DEATH, STUN, OVERLAP, WATCH, GAMMA = 30.0, 150.0, 15.0, float(os.environ.get("PPO_OVERLAP", 4)), float(os.environ.get("PPO_WATCH", 3)), 0.85
CLIP, STEP, EPOCHS = 0.2, 0.15, 4


def overlap(ps, bx, by):
    live = [p for p in ps if not p.dead and 8 <= p.pos[0] <= 23]
    n = 0
    for i, a in enumerate(live):
        for b in live[i + 1:]:
            if ray_clear(*a.pos, *b.pos) and (ray_clear(bx + 2, by + 2, *a.pos) or ray_clear(bx + 2, by + 2, *b.pos)):
                n += 1
    return n


class Policy:
    def __init__(self, weights=None, explore=True, rng=None):
        w = weights or {}
        self.w = {role: np.array(w.get(role, default(role)), dtype=float) for role in ("stall", "free")}
        self.ws = np.array(w.get("stall_choice", [3.0, 1.0, 0.0, 0.0, 0.0, 0.0]), dtype=float)
        self.explore = explore
        self.stallers = bool(w.get("move_stallers", False))
        self.rng = rng or random.Random(0)
        self.steps = []
        self.stall_steps = []
        self.overlap = 0
        self.cost = {}
        self.free = [0, 0, 0, 0]
        self.prev = None

    def to_json(self):
        return {"features": FEATURES, "stall_features": STALL_FEATURES, "stall": self.w["stall"].round(3).tolist(),
                "free": self.w["free"].round(3).tolist(), "stall_choice": self.ws.round(3).tolist(), "move_stallers": self.stallers}

    def choose(self, p, ps, room, t, hands_by, nxt, wpn, fallback):
        if p.stall and not self.stallers:
            return None
        bx, by = room.sw
        nb = team.future_sw(room, 1)
        hx, hy = nb[0] - bx, nb[1] - by
        cand = [c for c in OUTER if max(abs(c[0] - p.pos[0]), abs(c[1] - p.pos[1])) <= 2 and steps_to(p.pos, c, bx, by) <= 2]
        if not cand:
            return None
        if wpn:
            swing = [c for c in cand if in_reach(c, bx, by) and c not in hands_by.get(t + 1, ())]
            if swing:
                cand = swing
            goal, budget = None, 0
        else:
            ready = nxt if nxt is not None and nxt < 10 ** 6 else t + 5
            goal = plan_tile(p, room, t, hands_by, [q.pos for q in ps if q.stall and q is not p], ready=max(ready, t + 1), side="any")
            budget = 2 * max(0, ready - t - 1)
            ok = [c for c in cand if steps_to(c, goal, bx, by) <= budget]
            cand = ok or [min(cand, key=lambda c: steps_to(c, goal, bx, by))]
        others = [q for q in ps if q is not p and not q.dead and 8 <= q.pos[0] <= 23]
        exposed = [q for q in others if ray_clear(bx + 2, by + 2, *q.pos)]
        stallers = [q for q in others if q.stall]
        hand_next = hands_by.get(t + 1, set())
        soon = set().union(*[v for when, v in hands_by.items() if t + 1 < when <= t + (5 if p.stall else 3)]) if hands_by else set()
        under = footprint(bx, by)
        seen_set = {c for c in OUTER if ray_clear(bx + 2, by + 2, *c)}
        f = np.array([[
            float(ray_clear(bx + 2, by + 2, *c) or ray_clear(nb[0] + 2, nb[1] + 2, *c)),
            float(sum(ray_clear(*q.pos, *c) for q in others)),
            float(sum(ray_clear(*q.pos, *c) for q in exposed)),
            float(sum(ray_clear(*q.pos, *c) for q in stallers)),
            float(c in RING_SET),
            float(c in hand_next),
            float(c in soon),
            (budget - steps_to(c, goal, bx, by)) / max(1, budget) if goal else 0.0,
            max(abs(c[0] - p.pos[0]), abs(c[1] - p.pos[1])) / 2,
            float(c in under),
            float(((c[0] - bx - 2) * hx + (c[1] - by - 2) * hy) > 0),
            float(c == p.pos),
            float(goal is not None and len(route(c, goal, bx, by, seen_set)) - 1 <= budget),
        ] for c in cand])
        role = "stall" if p.stall else "free"
        z = f @ self.w[role]
        z = z - z.max()
        pr = np.exp(z) / np.exp(z).sum()
        i = self.rng.choices(range(len(cand)), weights=pr)[0] if self.explore else int(np.argmax(pr))
        self.steps.append((role, f, i, math.log(pr[i] + 1e-12), p.i, t))
        return cand[i]

    def stall(self, p, ps, room, t):
        bx, by = room.sw
        others = [q for q in ps if q is not p and not q.dead and 8 <= q.pos[0] <= 23]
        x = np.array([1.0, float(ray_clear(bx + 2, by + 2, *p.pos)), p.hp / p.max_hp, p.necks / 6,
                      float(sum(ray_clear(*q.pos, *p.pos) for q in others)), min(t, 60) / 60])
        q = 1 / (1 + math.exp(-float(x @ self.ws)))
        a = (self.rng.random() < q) if self.explore else q >= 0.5
        self.stall_steps.append((x, a, math.log(q if a else 1 - q + 1e-12), p.i, t))
        return a

    def tick(self, ps, room, t, acts):
        now = {p.i: (p.hp, p.necks_used, p.dead) for p in ps}
        if room.mode == "walk":
            bx, by = room.sw
            self.overlap += overlap(ps, bx, by)
            live = [p for p in ps if not p.dead and 8 <= p.pos[0] <= 23]
            swung = {a[0] for a in acts}
            for a in live:
                if not a.stall and t >= a.first:
                    self.free[0] += 1
                    self.free[1] += a.i in swung
                    self.free[2] += ray_clear(bx + 2, by + 2, *a.pos)
                    self.free[3] += any(ray_clear(*q.pos, *a.pos) for q in live if q.stall)
            for a in live:
                pairs = sum(1 for b in live if b is not a and ray_clear(*a.pos, *b.pos) and (ray_clear(bx + 2, by + 2, *a.pos) or ray_clear(bx + 2, by + 2, *b.pos)))
                watched = not a.stall and any(b.stall and ray_clear(*b.pos, *a.pos) for b in live if b is not a)
                self.cost[(a.i, t)] = self.cost.get((a.i, t), 0) + OVERLAP * pairs + WATCH * watched
        if self.prev:
            for i, (hp, used, dead) in now.items():
                php, pused, pdead = self.prev[i]
                c = max(0, php - hp) + NECK * (used - pused) + (DEATH if dead and not pdead else 0)
                self.cost[(i, t)] = self.cost.get((i, t), 0) + c
        self.prev = now

    def to_go(self, i, t, end):
        g, k = 0.0, 0
        for u in range(t, min(end, t + 15)):
            g += GAMMA ** k * self.cost.get((i, u), 0)
            k += 1
        return -g


def default(role):
    return [-3.0, -0.5, -2.0, -2.0 if role == "free" else 0.0, 2.0, -8.0, -3.0, 0.5, -0.2, -2.0, 0.0, 0.3, 1.0]


def episode(proc, seed, weights, explore=True):
    pol = Policy(weights, explore, random.Random(seed * 7919 + 1))
    r = team.run(proc, seed, policy=pol)
    ticks = r["ticks"] if r["ticks"] is not None else 300
    ret = -(ticks + NECK * r["necks"] + DEATH * r["deaths"] + STUN * r["stuns"] + OVERLAP * pol.overlap)
    return ret, pol, r


def untracked(proc):
    p = json.loads(json.dumps(proc))
    p.pop("bloat_track", None)
    for q in p["players"]:
        q.pop("track", None)
    return p


def train(proc, iters, per, init=None):
    pol = Policy(init)
    weights = pol.to_json()
    rng = random.Random(1)
    for it in range(iters):
        batch = [episode(proc, rng.randrange(10 ** 9), weights) for _ in range(per)]
        rets = np.array([b[0] for b in batch])
        steps, stalls = [], []
        for ret, p, r in batch:
            end = (r["ticks"] or 300) + 1
            steps += [(role, f, i, old, p.to_go(pi, t, end)) for role, f, i, old, pi, t in p.steps]
            stalls += [(x, act, old, p.to_go(pi, t + 1, end)) for x, act, old, pi, t in p.stall_steps]
        for group in (steps, stalls):
            if group:
                g = np.array([x[-1] for x in group])
                g = (g - g.mean()) / (g.std() + 1e-6)
                group[:] = [x[:-1] + (a,) for x, a in zip(group, g)]
        cur = Policy(weights, explore=False)
        for _ in range(EPOCHS):
            grads = {"stall": np.zeros(len(FEATURES)), "free": np.zeros(len(FEATURES))}
            gs = np.zeros(len(STALL_FEATURES))
            for role, f, i, old, a in steps:
                z = f @ cur.w[role]
                z = z - z.max()
                pr = np.exp(z) / np.exp(z).sum()
                ratio = math.exp(math.log(pr[i] + 1e-12) - old)
                if (a > 0 and ratio > 1 + CLIP) or (a < 0 and ratio < 1 - CLIP):
                    continue
                grads[role] += a * ratio * (f[i] - pr @ f)
            for x, act, old, a in stalls:
                q = 1 / (1 + math.exp(-float(x @ cur.ws)))
                ratio = math.exp(math.log(q if act else 1 - q + 1e-12) - old)
                if (a > 0 and ratio > 1 + CLIP) or (a < 0 and ratio < 1 - CLIP):
                    continue
                gs += a * ratio * ((1 - q) if act else -q) * x
            for role in grads:
                cur.w[role] += STEP * grads[role] / (np.linalg.norm(grads[role]) + 1e-9)
            cur.ws += STEP * gs / (np.linalg.norm(gs) + 1e-9)
        weights = cur.to_json()
        res = [b[2] for b in batch]
        done = [r["ticks"] for r in res if r["ticks"] is not None and r["deaths"] == 0]
        print(f"iter {it}: return {rets.mean():.1f}, success {len(done) / per:.0%}, median {statistics.median(done) if done else '-'}, "
              f"pnecks {statistics.mean(r['necks'] for r in res):.1f}, overlap {statistics.mean(b[1].overlap for b in batch):.0f}, free {weights['free']}", flush=True)
    return weights


def evaluate(proc, weights, n):
    out = []
    for seed in range(n):
        if weights is None:
            pol = Policy(None, explore=False)
            pol.choose = lambda *a, **k: None
            pol.stall = lambda *a, **k: True
            r = team.run(proc, seed, policy=pol)
        else:
            _, pol, r = episode(proc, seed, weights, explore=False)
        out.append((r, pol.overlap, pol.free))
    done = [r["ticks"] for r, *_ in out if r["ticks"] is not None and r["deaths"] == 0]
    return {"success": round(len(done) / n, 2), "median": statistics.median(done) if done else None,
            "deaths": round(sum(r["deaths"] for r, *_ in out) / n, 2), "pnecks": round(statistics.mean(r["necks"] for r, *_ in out), 1),
            "stuns": round(statistics.mean(r["stuns"] for r, *_ in out), 2), "overlap": round(statistics.mean(o for _, o, _ in out), 1),
            "free swings/10t": round(10 * sum(f[1] for *_, f in out) / max(1, sum(f[0] for *_, f in out)), 2),
            "free seen %": round(100 * sum(f[2] for *_, f in out) / max(1, sum(f[0] for *_, f in out))),
            "free watched %": round(100 * sum(f[3] for *_, f in out) / max(1, sum(f[0] for *_, f in out)))}


if __name__ == "__main__":
    if sys.argv[1] == "eval":
        proc = untracked(json.load(open(sys.argv[2])))
        n = int(sys.argv[4]) if len(sys.argv) > 4 else 100
        print("rules ", evaluate(proc, None, n))
        print("policy", evaluate(proc, json.load(open(sys.argv[3])), n))
    else:
        proc = untracked(json.load(open(sys.argv[1])))
        init = json.load(open(sys.argv[5])) if len(sys.argv) > 5 else None
        w = train(proc, int(sys.argv[3]) if len(sys.argv) > 3 else 30, int(sys.argv[4]) if len(sys.argv) > 4 else 24, init)
        json.dump(w, open(sys.argv[2], "w"), indent=1)
