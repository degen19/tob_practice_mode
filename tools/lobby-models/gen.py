"""Builds the ToB lobby's models: its floor, the symbol round Mr. Mordaut, the bosses, the pillars and the stations.

Run from the repo root: python3 tools/lobby-models/gen.py
Writes the models (pack/models/tob_lobby_*.dat), their locs (pack/configs/tob_lobby_floor.toml), the enums of floor
tiles (enum.tob_lobby_tiles: lobby tile x * 64 + z -> its loc) and of the starlight round the disc
(enum.tob_lobby_void_stars: zone x * 6 + z -> its loc), how many ticks each boss takes to settle after a mode switch,
rising to its pose or calming to its idle where a resting form follows (enum.tob_lobby_settle_ticks), and their ids at the end of the module's gamevals.toml.
The bosses, crumbling pillars, notice board and display case come from tools/lobby-models/poses.json.gz (poses/poses.py).
Units: 128 to a tile; +x east, +z north, -y up. A tile's model is centred on it. The layout here mirrors TobLobby.kt.
"""
import gzip
import json
import math
import os
import random
import struct

OUT = "content/raids/tob-bloat/pack/src/main/resources/pack/models"
CONFIGS = "content/raids/tob-bloat/pack/src/main/resources/pack/configs/tob_lobby_floor.toml"
GAMEVALS = "content/raids/tob-bloat/src/main/resources/gamevals.toml"
POSES = "tools/lobby-models/poses.json.gz"
GAMEVALS_MARK = "# The lobby's models: written by tools/lobby-models/gen.py, everything below this line."
OLD_MARK = "# The lobby's floor: written by tools/lobby-models/gen.py, everything below this line."
MODEL_BASE = 63000
LOC_BASE = 63500
TILE = 128
HALF = TILE // 2
SIZE = 48
CENTRE = SIZE / 2 + 0.5
RADIUS = 20.0
LIFT = 3
TILE_KEY = 64
EXTRA_LOCS = ["tob_lobby_trapdoor"]

BOSS_RING = 15
PILLAR_RING = 18.2
BOSSES = [("maiden", 45, 6, (0, 7)), ("bloat", 90, 5, (9, 6)), ("nylocas", 135, 3, (0, 0)), ("sotetseg", 225, 5, (0, 7)), ("xarpus", 270, 5, (20, 6)), ("verzik", 315, 7, (33, 7))]
PILLARS = ["standing", "crumble_1", "standing", "crumble_3", "crumble_2", "standing", "crumble_1", "crumble_2"]
# The collapse frame each crumbling pillar is frozen at (poses.py's pillars()): in Entry they stand whole, and a mode
# switch plays the collapse to it (to Normal) or back from it (to Entry) on the falling pillar.
CRUMBLE_FRAMES = {"crumble_1": 4, "crumble_2": 6, "crumble_3": 7}
HOLD = 600
STATION_DEGREES = 34
# The scales the bosses inherit from A Taste of Hope (128, the default, can't be set over them in the npc configs).
FROZEN = 255
NPC_SCALES = {"bloat": (132, 132), "nylocas": (170, 170), "xarpus": (64, 64)}
STATION_RING = 7.6
TRAPDOOR = (0, 17.5)
SPAWN = (180, 7)


def hsl(h, s, l):
    return (h << 10) | (s << 7) | max(0, min(127, int(l)))


VOID = hsl(0, 0, 1)
RIM = hsl(0, 1, 16)
SYMBOL_LINE = hsl(8, 3, 88)
SYMBOL_GLOW = (8, 4)


def smart(v):
    if -64 <= v < 64:
        return struct.pack(">B", v + 64)
    return struct.pack(">H", v + 0xC000)


class Model:
    """An OSRS model in the original format, with per-face alpha (0 solid, 255 gone), priority and shading type."""

    def __init__(self):
        self.verts = []
        self.index = {}
        self.faces = []
        self.vskins = []
        self.skin = None

    def vert(self, x, y, z, skin=None, shared=True):
        v = (int(round(x)), int(round(y)), int(round(z)))
        key = (v if skin is None else v + (skin,)) if shared else len(self.verts)
        if key not in self.index:
            self.index[key] = len(self.verts)
            self.verts.append(v)
            self.vskins.append(skin)
        return self.index[key]

    def tri(self, a, b, c, colour, alpha=0, priority=0, flat=0, skin=None):
        if len({a, b, c}) == 3:
            self.faces.append((a, b, c, colour, alpha, priority, flat, skin))

    def poly(self, points, y, colour, alpha=0, priority=0):
        """A convex polygon (x, z) at height y, drawn from both sides."""
        ids = [self.vert(x, y, z) for x, z in points]
        for i in range(1, len(ids) - 1):
            self.tri(ids[0], ids[i + 1], ids[i], colour, alpha, priority)
            self.tri(ids[0], ids[i], ids[i + 1], colour, alpha, priority)

    def add(self, other, dx=0, dz=0):
        ids = [self.vert(x + dx, y, z + dz, k) for (x, y, z), k in zip(other.verts, other.vskins)]
        for a, b, c, *rest in other.faces:
            self.tri(ids[a], ids[b], ids[c], *rest)

    def encode(self):
        flags, xs, ys, zs = bytearray(), bytearray(), bytearray(), bytearray()
        px = py = pz = 0
        for x, y, z in self.verts:
            f = 0
            if x != px:
                f |= 1
                xs += smart(x - px)
            if y != py:
                f |= 2
                ys += smart(y - py)
            if z != pz:
                f |= 4
                zs += smart(z - pz)
            flags.append(f)
            px, py, pz = x, y, z
        types, idx, colours = bytearray(), bytearray(), bytearray()
        priorities, shading, alphas = bytearray(), bytearray(), bytearray()
        last = 0
        for a, b, c, colour, alpha, priority, flat, _ in self.faces:
            types.append(1)
            idx += smart(a - last) + smart(b - a) + smart(c - b)
            last = c
            colours += struct.pack(">H", colour)
            priorities.append(priority)
            shading.append(flat)
            alphas.append(alpha)
        has_shading = any(shading)
        has_alpha = any(alphas)
        labelled = self.skin is not None or any(k is not None for k in self.vskins)
        default = self.skin or 0
        skins = bytes(default if k is None else k for k in self.vskins) if labelled else b""
        face_skins = bytes(default if f[7] is None else f[7] for f in self.faces) if labelled else b""
        body = flags + types + priorities + face_skins + (shading if has_shading else b"") + skins + (alphas if has_alpha else b"") + idx + colours + xs + ys + zs
        footer = struct.pack(">HHBBBBBBHHHH", len(self.verts), len(self.faces), 0, int(has_shading), 255, int(has_alpha), int(labelled), int(labelled), len(xs), len(ys), len(zs), len(idx))
        return bytes(body + footer)


def square(x0, z0, x1, z1):
    return [(x0, z0), (x1, z0), (x1, z1), (x0, z1)]


def ring_spot(degrees, radius):
    """TobLobby.ring: the tile [radius] out from the middle at [degrees] clockwise from north (rounded half up)."""
    a = math.radians(degrees)
    c = SIZE // 2
    return c + math.floor(radius * math.sin(a) + 0.5), c + math.floor(radius * math.cos(a) + 0.5)


def npc_centre(spot, size):
    """Where an NPC of [size] placed on [spot] stands: its south-west tile is the spot less half its size."""
    return spot[0] - size // 2 + size / 2, spot[1] - size // 2 + size / 2


def loc_centre(spot, size):
    return spot[0] - size // 2 + size / 2, spot[1] - size // 2 + size / 2


def clip_disc(points, cx, cz, r):
    """The convex polygon [points] cut to the disc of radius r round (cx, cz), arcs drawn every few degrees."""
    out = []
    n = len(points)
    for i in range(n):
        p, q = points[i], points[(i + 1) % n]
        if math.hypot(p[0] - cx, p[1] - cz) <= r:
            out.append(p)
        dx, dz = q[0] - p[0], q[1] - p[1]
        fx, fz = p[0] - cx, p[1] - cz
        a = dx * dx + dz * dz
        b = 2 * (fx * dx + fz * dz)
        c = fx * fx + fz * fz - r * r
        disc = b * b - 4 * a * c
        if disc > 0 and a > 0:
            for t in sorted([(-b - math.sqrt(disc)) / (2 * a), (-b + math.sqrt(disc)) / (2 * a)]):
                if 0 < t < 1:
                    out.append((p[0] + t * dx, p[1] + t * dz))
    if len(out) < 3:
        return []
    mx = sum(p[0] for p in out) / len(out)
    mz = sum(p[1] for p in out) / len(out)
    out.sort(key=lambda v: math.atan2(v[1] - mz, v[0] - mx))
    arc = []
    for i in range(len(out)):
        p, q = out[i], out[(i + 1) % len(out)]
        arc.append(p)
        if abs(math.hypot(p[0] - cx, p[1] - cz) - r) < 0.5 and abs(math.hypot(q[0] - cx, q[1] - cz) - r) < 0.5:
            a0 = math.atan2(p[1] - cz, p[0] - cx)
            a1 = math.atan2(q[1] - cz, q[0] - cx)
            while a1 - a0 > math.pi:
                a1 -= 2 * math.pi
            while a0 - a1 > math.pi:
                a1 += 2 * math.pi
            steps = max(1, int(abs(a1 - a0) / math.radians(6)))
            for s in range(1, steps):
                a = a0 + (a1 - a0) * s / steps
                arc.append((cx + r * math.cos(a), cz + r * math.sin(a)))
    return arc


def clip_box(points, x0, z0, x1, z1):
    """Sutherland-Hodgman: the convex polygon [points] cut to a box."""
    def cut(pts, inside, cross):
        out = []
        for i in range(len(pts)):
            p, q = pts[i], pts[(i + 1) % len(pts)]
            if inside(p):
                out.append(p)
                if not inside(q):
                    out.append(cross(p, q))
            elif inside(q):
                out.append(cross(p, q))
        return out

    def at_x(x):
        return lambda p, q: (x, p[1] + (q[1] - p[1]) * (x - p[0]) / (q[0] - p[0]))

    def at_z(z):
        return lambda p, q: (p[0] + (q[0] - p[0]) * (z - p[1]) / (q[1] - p[1]), z)

    pts = points
    for inside, cross in ((lambda p: p[0] >= x0, at_x(x0)), (lambda p: p[0] <= x1, at_x(x1)), (lambda p: p[1] >= z0, at_z(z0)), (lambda p: p[1] <= z1, at_z(z1))):
        if len(pts) < 3:
            return []
        pts = cut(pts, inside, cross)
    return pts if len(pts) >= 3 else []


# ---- Light: each boss throws a pool of its colour on the floor, the symbol a warm one, and the edge falls to dark.

def lights():
    out = [(CENTRE, CENTRE, 8.0, SYMBOL_GLOW[0], 3, 11.0)]
    for name, deg, size, (hue, sat) in BOSSES:
        x, z = npc_centre(ring_spot(deg, BOSS_RING), size)
        out.append((x, z, size / 2 + 4, hue, sat, 13.0))
    return out


LIGHTS = lights()


def light_at(x, z, out):
    base = 8 - 3 * max(0.0, (out - 12) / (RADIUS - 12))
    best, total = (0.0, 0, 1), 0.0
    for lx, lz, radius, hue, sat, strength in LIGHTS:
        d = math.hypot(x - lx, z - lz)
        if d < radius:
            w = strength * (1 - d / radius) ** 2
            total += w
            if w > best[0]:
                best = (w, hue, sat)
    if best[0] > 0.3:
        return base + total, best[1], min(best[2], int(1 + best[0]))
    return base + total, 0, 1


# ---- Rubble, as OpenScim scatters it: fine chips thickening toward the edge, heaps at the pillars, fallen drums.

def chip(m, cx, cz, rad, h, top, side, rnd, n=None):
    n = n or 3 + int(rnd.random() * 3)
    a0 = rnd.random() * 2 * math.pi
    pts = []
    for e in range(n):
        a = a0 + e / n * 2 * math.pi + (rnd.random() - 0.5) * 0.5
        r = rad * (0.5 + rnd.random() * 0.5)
        pts.append((cx + math.cos(a) * r, cz + math.sin(a) * r))
    y0 = -LIFT
    t = [m.vert(x * TILE, y0 - h * TILE, z * TILE) for x, z in pts]
    b = [m.vert(x * TILE, y0, z * TILE) for x, z in pts]
    for i in range(1, n - 1):
        m.tri(t[0], t[i], t[i + 1], top)
        m.tri(t[0], t[i + 1], t[i], top)
    for i in range(n):
        j = (i + 1) % n
        for f in ((b[i], b[j], t[j]), (b[i], t[j], t[i]), (b[i], t[j], b[j]), (b[i], t[i], t[j])):
            m.tri(*f, side)


def drum(m, cx, cz, angle, length, rad, top, side, cap):
    u, v = math.cos(angle), math.sin(angle)
    px, pz = -v, u
    steps = 8
    ends = []
    for s in (-0.5, 0.5):
        ring = []
        for k in range(steps):
            a = k / steps * 2 * math.pi
            ox, oy = math.cos(a) * rad, math.sin(a) * rad
            ring.append(m.vert((cx + u * length * s + px * ox) * TILE, -LIFT - (rad + oy) * TILE, (cz + v * length * s + pz * ox) * TILE))
        ends.append(ring)
    for k in range(steps):
        j = (k + 1) % steps
        a, b, c, d = ends[0][k], ends[0][j], ends[1][j], ends[1][k]
        colour = top if k in (1, 2) else side
        for f in ((a, b, c), (a, c, d), (a, c, b), (a, d, c)):
            m.tri(*f, colour)
    for ring in ends:
        for k in range(1, steps - 1):
            m.tri(ring[0], ring[k], ring[k + 1], cap)
            m.tri(ring[0], ring[k + 1], ring[k], cap)


def grey(l, j=0):
    return hsl(0, 0, l + j)


# Half the rubble fades away in Entry (the hall less ruined) and back in Normal: those pieces are drawn per zone, at
# each of these face alphas (opaque first), so the lobby can step through them.
RUBBLE_FADE = [0, 80, 150, 210]
RUBBLE_FADE_SHARE = 0.5


def rubble():
    """Chips, heaps and drums in lobby tile coordinates. The ones that stay are sorted into the tile each one's middle
    falls on; the half that fades in and out ([RUBBLE_FADE_SHARE], its own draw, so nothing moves) into the 8x8 zone
    each one's middle falls on, relative to the zone's middle tile."""
    scale = RADIUS / 15.5
    bosses = [(npc_centre(ring_spot(deg, BOSS_RING), size), size) for _, deg, size, _ in BOSSES]
    pillars = [loc_centre(ring_spot(22.5 + 45 * k, PILLAR_RING), 3) for k in range(8)]
    stations = [ring_spot(d, STATION_RING) for d in (-STATION_DEGREES, STATION_DEGREES)]
    keep_clear = [(CENTRE, CENTRE + 1, 2.5), (CENTRE, CENTRE, 6.4)]
    keep_clear += [(x + 0.5, z + 0.5, 2.2) for x, z in stations + [ring_spot(*TRAPDOOR)]]
    keep_clear += [(x + 0.5, z + 0.5, 3.2) for x, z in [ring_spot(*SPAWN)]]
    keep_clear += [(x, z, size / 2 + 1.6) for (x, z), size in bosses]

    def clear(x, z, pad=0.0):
        if math.hypot(x - CENTRE, z - CENTRE) > RADIUS - 0.5:
            return False
        return all(math.hypot(x - cx, z - cz) >= r + pad for cx, cz, r in keep_clear) and all(math.hypot(x - px, z - pz) >= 1.6 for px, pz in pillars)

    pieces = {}
    fading = {}
    fades = random.Random(2718281828)
    fade_now = [False]

    def piece(x, z):
        if fade_now[0]:
            key = (int(math.floor(x)) // 8, int(math.floor(z)) // 8)
            if key not in fading:
                fading[key] = Model()
            return fading[key], (key[0] * 8 + 4.5, key[1] * 8 + 4.5)
        key = (int(math.floor(x)), int(math.floor(z)))
        if key not in pieces:
            pieces[key] = Model()
        return pieces[key], (key[0] + 0.5, key[1] + 0.5)

    def decide():
        fade_now[0] = fades.random() < RUBBLE_FADE_SHARE

    def put_chip(x, z, rad, h, l, rnd, n=None):
        m, (tx, tz) = piece(x, z)
        chip(m, x - tx, z - tz, rad, h, grey(l), grey(l, -9), rnd, n)

    rnd = random.Random(1013904242)
    drums = []
    for _ in range(400):
        if len(drums) >= 7:
            break
        r = rnd.random() * 2 * math.pi
        d = (12.5 + rnd.random() * 2) * scale * 0.87
        x, z = CENTRE + math.cos(r) * d, CENTRE + math.sin(r) * d
        angle = r + math.pi / 2 + (rnd.random() + rnd.random() + rnd.random() - 1.5) * math.radians(40)
        length = (1.3 + rnd.random() * 1.1) * scale
        ends = [(x + math.cos(angle) * length / 2 * s, z + math.sin(angle) * length / 2 * s) for s in (-1, 1)]
        if not all(clear(ex, ez, 0.6) for ex, ez in ends + [(x, z)]):
            continue
        l = 36 + int(rnd.random() * 10) - 5
        decide()
        m, (tx, tz) = piece(x, z)
        drum(m, x - tx, z - tz, angle, length, (0.15 + rnd.random() * 0.1) * 1.3, grey(l, 6), grey(l, -8), grey(l))
        drums.append(ends)
    rnd = random.Random(305419896)
    for px, pz in pillars:
        for _ in range(4):
            a = rnd.random() * 2 * math.pi
            d = 1.6 + rnd.random() * 0.9
            cx, cz = px + math.cos(a) * d, pz + math.sin(a) * d
            if math.hypot(cx - CENTRE, cz - CENTRE) > RADIUS - 0.5:
                continue
            decide()
            for _ in range(4 + int(rnd.random() * 4)):
                b = rnd.random() * 2 * math.pi
                e = rnd.random() * 0.6
                put_chip(cx + math.cos(b) * e, cz + math.sin(b) * e, 0.1 + rnd.random() * 0.25, 0.08 + rnd.random() * 0.25, 34 + int(rnd.random() * 10) - 5, rnd, 4 + int(rnd.random() * 3))
        for _ in range(26):
            a = rnd.random() * 2 * math.pi
            d = 1.5 + rnd.random() * 1.8
            x, z = px + math.cos(a) * d, pz + math.sin(a) * d
            if math.hypot(x - CENTRE, z - CENTRE) > RADIUS - 0.4:
                continue
            decide()
            put_chip(x, z, 0.05 + rnd.random() * 0.15, 0.02 + rnd.random() * 0.08, rnd.choice([28, 34, 38]) + int(rnd.random() * 10) - 5, rnd)
    placed, tries = 0, 0
    while placed < 230 and tries < 20000:
        tries += 1
        r = (3.5 + rnd.random() * 11.5) * scale
        t = rnd.random() * 2 * math.pi
        x, z = CENTRE + math.cos(t) * r, CENTRE + math.sin(t) * r
        if not clear(x, z, 0.3):
            continue
        rr = r / scale
        c = 0.03 if rr < 5.5 else 0.08 if rr < 8 else 0.15 if rr < 10.5 else 0.35 if rr < 13.5 else 0.9
        if any(math.hypot(x - ex, z - ez) < 1.6 for ends in drums for ex, ez in ends):
            c += 0.4
        if rnd.random() >= c / 2.2:
            continue
        g = rnd.random()
        if rr < 6:
            o, h = 0.02 + rnd.random() * 0.04, 0.01 + rnd.random() * 0.02
        elif g < 0.5:
            o, h = 0.02 + rnd.random() * 0.03, 0.01 + rnd.random() * 0.03
        elif g < 0.85:
            o, h = 0.05 + rnd.random() * 0.1, 0.02 + rnd.random() * 0.08
        else:
            o, h = 0.15 + rnd.random() * 0.2, 0.05 + rnd.random() * 0.15
        decide()
        put_chip(x, z, o * 1.6, h, rnd.choice([28, 34, 38]) + int(rnd.random() * 10) - 5, rnd)
        placed += 1
    return pieces, fading


def faded(m, alpha):
    """[m] with every face at [alpha] (0 opaque, 255 gone)."""
    out = Model()
    out.verts = list(m.verts)
    out.faces = [f[:4] + (max(f[4], alpha),) + f[5:] for f in m.faces]
    for attr in ("skin", "vskins"):
        if hasattr(m, attr):
            setattr(out, attr, getattr(m, attr))
    return out


# ---- The floor: four facets a tile in slightly different shades (scim's glossy look), lit as above, with a thin seam.

def floor_tile(tx, tz, extra):
    x, z = tx + 0.5, tz + 0.5
    out = math.hypot(x - CENTRE, z - CENTRE)
    l, hue, sat = light_at(x, z, out)
    rnd = random.Random(tx * 977 + tz * 131)
    m = Model()
    cx, cz = (CENTRE - x) * TILE, (CENTRE - z) * TILE
    edge = out > RADIUS - 0.75
    r = RADIUS * TILE

    def lay(points, y, colour):
        if edge:
            points = clip_disc(points, cx, cz, r)
        if points:
            m.poly(points, y, colour)

    seam = hsl(hue, sat, l - 3)
    inner = HALF - 4
    for a, b in (((-HALF, -HALF), (HALF, -inner)), ((-HALF, inner), (HALF, HALF)), ((-HALF, -inner), (-inner, inner)), ((inner, -inner), (HALF, inner))):
        lay(square(a[0], a[1], b[0], b[1]), -LIFT, seam)
    fx, fz = rnd.uniform(-20, 20), rnd.uniform(-20, 20)
    corners = [(-inner, -inner), (inner, -inner), (inner, inner), (-inner, inner)]
    for i in range(4):
        shade = max(1, min(60, int(l + rnd.choice([-2, -1, -1, 0, 0, 1, 2]))))
        lay([(fx, fz), corners[i], corners[(i + 1) % 4]], -LIFT, hsl(hue, sat, shade))
    if edge:
        for i in range(96):
            a0, a1 = 2 * math.pi * i / 96, 2 * math.pi * (i + 1) / 96
            band = [(cx + (r - 14) * math.cos(a0), cz + (r - 14) * math.sin(a0)), (cx + r * math.cos(a0), cz + r * math.sin(a0)), (cx + r * math.cos(a1), cz + r * math.sin(a1)), (cx + (r - 14) * math.cos(a1), cz + (r - 14) * math.sin(a1))]
            band = clip_box(band, -HALF, -HALF, HALF, HALF)
            if band:
                m.poly(band, -LIFT - 2, RIM)
    if extra is not None:
        m.add(extra)
    return m


def void_tile():
    m = Model()
    m.poly(square(-HALF, -HALF, HALF, HALF), -LIFT, VOID)
    return m


VOID_STARS = 0.35


def void_stars(zx, zz):
    """Starlight scattered at random over the black round the disc, one 8x8 zone a model (a pattern a tile repeated
    in lines). Placed on the zone's middle tile; None where the zone is all disc."""
    rnd = random.Random(31337 + zx * 101 + zz * 7)
    ox, oz = zx * 8 + 4.5, zz * 8 + 4.5
    m = Model()
    for _ in range(int(64 * VOID_STARS * 3)):
        x, z = zx * 8 + rnd.random() * 8, zz * 8 + rnd.random() * 8
        if math.hypot(x - CENTRE, z - CENTRE) < RADIUS + 0.6 or rnd.random() > 1 / 3:
            continue
        size = rnd.uniform(3, 8) * (2 if rnd.random() < 0.04 else 1)
        light = rnd.choice([55, 70, 85, 100, 115])
        colour = hsl(42, 1, light) if rnd.random() < 0.7 else hsl(48, 3, light - 10)
        cx, cz = (x - ox) * TILE, (z - oz) * TILE
        m.poly([(cx - size, cz), (cx, cz - size), (cx + size, cz), (cx, cz + size)], -LIFT - 1, colour, 0, 3)
    return m if m.faces else None


def star(m, x, y, z, size, facing, rnd):
    """A speck of starlight: a small upright diamond turned to face [facing]."""
    light = rnd.choice([70, 85, 100, 115, 125])
    colour = hsl(42, 1, light) if rnd.random() < 0.7 else hsl(48, 3, light - 10)
    ux, uz = -math.sin(facing), math.cos(facing)
    pts = [(x - ux * size, y, z - uz * size), (x, y - size, z), (x + ux * size, y, z + uz * size), (x, y + size, z)]
    ids = [m.vert(*p) for p in pts]
    for f in ((ids[0], ids[1], ids[2]), (ids[0], ids[2], ids[3]), (ids[0], ids[2], ids[1]), (ids[0], ids[3], ids[2])):
        m.tri(*f, colour, 0, 3)


SKY_SEGMENTS = 16
SKY_RING = 22.5
SKY_STARS = 81


def sky(k):
    """One sixteenth of a ring of stars standing round the hall beyond the rim, the night sky the void has none of."""
    rnd = random.Random(7000 + k)
    sx, sz = ring_spot(360 / SKY_SEGMENTS * (k + 0.5), SKY_RING)
    ox, oz = (sx + 0.5 - CENTRE) * TILE, (sz + 0.5 - CENTRE) * TILE
    m = Model()
    a0 = 2 * math.pi * k / SKY_SEGMENTS
    for i in range(SKY_STARS):
        a = a0 + rnd.random() * 2 * math.pi / SKY_SEGMENTS
        r = rnd.uniform(23.5, 27) * TILE
        x, z = r * math.sin(a), r * math.cos(a)
        y = -rnd.uniform(2.5, 22) * TILE
        big = rnd.random() < 0.03
        star(m, x - ox, y, z - oz, rnd.uniform(10, 16) * (2.2 if big else 1), a, rnd)
    return m


# ---- Light effects, all faint and see-through: a swirl and a glow on the floor, a shaft of light from above.

def disc_glow(m, radius, hue, sat, light, peak, priority=0, y=-LIFT - 5):
    rings = 10
    for k in range(rings):
        r0, r1 = radius * k / rings, radius * (k + 1) / rings
        strength = peak * (1 - (k + 0.5) / rings) ** 1.5
        alpha = int(255 * (1 - strength))
        for i in range(32):
            a0, a1 = 2 * math.pi * i / 32, 2 * math.pi * (i + 1) / 32
            m.poly([(r0 * math.cos(a0), r0 * math.sin(a0)), (r1 * math.cos(a0), r1 * math.sin(a0)), (r1 * math.cos(a1), r1 * math.sin(a1)), (r0 * math.cos(a1), r0 * math.sin(a1))], y, hsl(hue, sat, light), alpha, priority)


def swirl(m, size, hue, sat):
    """OpenScim's boss vortex: three sets of eight curling arms, fading out to their tips."""
    n = (size / 2 + 0.8) / 3 * TILE
    y = -LIFT - 8

    def arms(r0, r1, segs, turn, w0, w1, op0, op1, light):
        for e in range(8):
            a = e / 8 * 2 * math.pi + math.pi / 4
            for k in range(segs):
                t0, t1 = k / segs, (k + 1) / segs
                ra, rb = (r0 + (r1 - r0) * t0) * n, (r0 + (r1 - r0) * t1) * n
                aa, ab = a + t0 * turn, a + t1 * turn
                wa, wb = w0 + (w1 - w0) * t0, w0 + (w1 - w0) * t1
                op = op0 + (op1 - op0) * (t0 + t1) / 2
                pts = [(math.cos(aa - wa) * ra, math.sin(aa - wa) * ra), (math.cos(aa + wa) * ra, math.sin(aa + wa) * ra), (math.cos(ab + wb) * rb, math.sin(ab + wb) * rb), (math.cos(ab - wb) * rb, math.sin(ab - wb) * rb)]
                m.poly(pts, y, hsl(hue, sat, light), int(255 * (1 - min(0.95, op))), 1)

    arms(0, 0.8, 16, 2, 0.35, 0.2, 0.6, 0.3, 22)
    arms(0.8, 2, 20, 2.5, 0.25, 0.05, 0.4, 0, 48)
    arms(2, 3, 16, 3, 0.17, 0.02, 0.2, 0, 48)


def shaft(m, size, hue, sat, faint=0.13):
    """Nested cones of light from high above, brightest at the floor."""
    scale = (size / 2 + 0.5) / 1.8
    for r0, r1, height, op, light, segs in ((0.35, 0.12, 15, 0.45, 90, 16), (0.9, 0.4, 13, 0.3, 70, 18), (1.5, 1.05, 11, 0.2, 55, 20), (1.9, 1.4, 12, 0.12, 45, 24)):
        bands = 8
        for b in range(bands):
            t0, t1 = b / bands, (b + 1) / bands
            ra, rb = (r0 + (r1 - r0) * t0) * scale * TILE, (r0 + (r1 - r0) * t1) * scale * TILE
            ya, yb = -(t0 * height * TILE) - 20, -(t1 * height * TILE) - 20
            alpha = int(255 * (1 - faint * op * (1 - (t0 + t1) / 2) ** 1.8))
            if alpha >= 254:
                continue
            for k in range(segs):
                a0, a1 = 2 * math.pi * k / segs, 2 * math.pi * (k + 1) / segs
                v = [m.vert(ra * math.cos(a0), ya, ra * math.sin(a0)), m.vert(ra * math.cos(a1), ya, ra * math.sin(a1)), m.vert(rb * math.cos(a1), yb, rb * math.sin(a1)), m.vert(rb * math.cos(a0), yb, rb * math.sin(a0))]
                for f in ((v[0], v[1], v[2]), (v[0], v[2], v[3]), (v[0], v[2], v[1]), (v[0], v[3], v[2])):
                    m.tri(*f, hsl(hue, sat, light), alpha, 10)


def boss_light(size, hue, sat, offset):
    m = Model()
    inner = Model()
    disc_glow(inner, (size / 2 + 0.5) * TILE, hue, sat, 50, 0.3)
    swirl(inner, size, hue, sat)
    shaft(inner, size, hue, sat)
    m.add(inner, offset[0] * TILE, offset[1] * TILE)
    return m


def symbol():
    """OpenScim's circle round Mr. Mordaut in thin pale-gold lines: three rings, a scale of ticks, two squares as a star."""
    m = Model()
    big = 5.8 * TILE
    width = 0.028 * big
    y = -LIFT - 6

    def seg(p, q, w):
        dx, dz = q[0] - p[0], q[1] - p[1]
        n = math.hypot(dx, dz) or 1
        ox, oz = -dz / n * w / 2, dx / n * w / 2
        m.poly([(p[0] + ox, p[1] + oz), (q[0] + ox, q[1] + oz), (q[0] - ox, q[1] - oz), (p[0] - ox, p[1] - oz)], y, SYMBOL_LINE, 40, 2)

    def circle(r, w, steps=96):
        for i in range(steps):
            a0, a1 = 2 * math.pi * i / steps, 2 * math.pi * (i + 1) / steps
            seg((r * math.cos(a0), r * math.sin(a0)), (r * math.cos(a1), r * math.sin(a1)), w)

    circle(0.94 * big, width)
    circle(0.80 * big, width)
    circle(0.40 * big, width * 0.8)
    for i in range(48):
        a = 2 * math.pi * i / 48
        r1 = (0.91 if i % 4 == 0 else 0.86) * big
        seg((0.82 * big * math.cos(a), 0.82 * big * math.sin(a)), (r1 * math.cos(a), r1 * math.sin(a)), width * 0.7)
    corner = 0.78 * big
    for rot in (0, math.pi / 4):
        pts = [(corner * math.cos(rot + k * math.pi / 2 + math.pi / 4), corner * math.sin(rot + k * math.pi / 2 + math.pi / 4)) for k in range(4)]
        for k in range(4):
            seg(pts[k], pts[(k + 1) % 4], width * 0.8)
    disc_glow(m, 6.5 * TILE, SYMBOL_GLOW[0], SYMBOL_GLOW[1], 70, 0.25)
    shaft(m, 9, SYMBOL_GLOW[0], 3)
    return m


def facing_middle(centre):
    """The turn that points a model's front (south, -z) at the middle of the hall from [centre]."""
    return math.atan2(CENTRE - centre[0], -(CENTRE - centre[1]))


def from_pose(p, scale=(128, 128), turn=0.0):
    """A posed model; [scale] is the width and height scale its NPC still applies (the pose already has it in).

    [turn] is built in: an npc's facing reaches a client only on the tick it changes, so anyone arriving after the
    lobby is built sees each npc's spawn direction. The stations face the middle from south that way; the bosses stand
    on the eight compass points round it, so their spawn direction faces them in (and their real models can turn too).

    Every vertex and face carries the one label no animation touches: without labels a client counts them all as label 0,
    which the bosses' stand animations fold away (and Bloat's fades out).
    """
    m = Model()
    m.skin = FROZEN
    c, s = math.cos(turn), math.sin(turn)
    ids = []
    for x, y, z in p["v"]:
        x, y, z = x * 128 / scale[0], y * 128 / scale[1], z * 128 / scale[0]
        ids.append(m.vert(x * c - z * s, y, x * s + z * c))
    for f in p["f"]:
        m.tri(ids[f[0]], ids[f[1]], ids[f[2]], f[3], f[4], f[6], f[7])
    return m


SEQ_BASE = 15400
CYCLES_PER_TICK = 30


def transitions(data):
    """The bosses' mode-switch animations from poses.py's runs of frames: calm (to Entry) and rising (back to Normal)
    each end on a frame that holds (frameStep 1 steps back onto it). A loop moves a frozen pose's live faces, from the
    frame it's frozen at: round and round, or once and holding."""
    seqs = data["sequences"]
    out = {}
    for name, t in data["bosses"].items():
        for kind in ("calm", "rising", "loop"):
            if kind not in t:
                continue
            run = []
            for seq, first, last in t[kind]:
                pairs = list(zip(seqs[str(seq)]["frames"], seqs[str(seq)]["delays"]))
                first, last = (len(pairs) - 1 if i < 0 else i for i in (first, last))
                run += pairs[first:last + 1] if first <= last else list(reversed(pairs[last:first + 1]))
            out[f"tob_lobby_{name}_{kind}"] = ([f for f, _ in run], [d for _, d in run], 1 if kind != "loop" or t.get("hold") else -1)
    return out


def pillar_falls(fall):
    """Each crumbling pillar's mode-switch runs of the collapse: "_fall" from whole to its frame, "_rise" back, each
    holding its last frame (frameStep 1) until the frozen pillar replaces it."""
    pairs = list(zip(fall["sequence"]["frames"], fall["sequence"]["delays"]))
    out = {}
    for name, last in CRUMBLE_FRAMES.items():
        run = pairs[: last + 1]
        back = list(reversed(run))
        out[f"tob_lobby_pillar_{name}_fall"] = ([f for f, _ in run] + [run[-1][0]], [d for _, d in run] + [HOLD], 1)
        out[f"tob_lobby_pillar_{name}_rise"] = ([f for f, _ in back] + [back[-1][0]], [d for _, d in back] + [HOLD], 1)
    return out


def live_model(r, scale):
    """A pose held still (FROZEN) with some faces left live for its stand animation to move: Bloat's flies, Maiden's
    swirl, Verzik's ring, the lights an idle fades.

    The live faces come from the unposed model with their own labels, and every one of its vertices comes along
    (labelled, mostly unused): an animation turns a label round the middle of all that label's vertices, so without the
    rest of them it would swing the live faces round the wrong point. A "shift" moves them all together (Bloat's flies
    over to where his head is in the stomp).
    """
    m = Model()
    m.skin = FROZEN
    live = set(r["live"])
    held, raw = r["held"], r["raw"]
    sx, sy = 128 / scale[0], 128 / scale[1]
    ids = [m.vert(x * sx, y * sy, z * sx) for x, y, z in held["v"]]
    for j, f in enumerate(held["f"]):
        if j in live or f[4] >= 250:
            continue
        m.tri(ids[f[0]], ids[f[1]], ids[f[2]], f[3], f[4], f[6], f[7])
    if live:
        dx, dy, dz = r.get("shift", (0, 0, 0))
        own = [m.vert((x + dx) * sx, (y + dy) * sy, (z + dz) * sx, raw["vs"][i], shared=False) for i, (x, y, z) in enumerate(raw["v"])]
        for j in sorted(live):
            f = raw["f"][j]
            m.tri(own[f[0]], own[f[1]], own[f[2]], f[3], f[4], f[6], f[7], raw["fs"][j])
    return m


def save(name, model):
    with open(os.path.join(OUT, name + ".dat"), "wb") as f:
        f.write(model.encode())


def main():
    with gzip.open(POSES, "rt") as f:
        poses = json.load(f)
    os.makedirs(OUT, exist_ok=True)
    for f in os.listdir(OUT):
        if f.startswith("tob_lobby_"):
            os.remove(os.path.join(OUT, f))
    models = {}
    pieces, fading = rubble()
    tiles = {}
    seen = {}
    for tx in range(SIZE):
        for tz in range(SIZE):
            if math.hypot(tx + 0.5 - CENTRE, tz + 0.5 - CENTRE) > RADIUS + 0.75:
                continue
            data = floor_tile(tx, tz, pieces.get((tx, tz))).encode()
            if data not in seen:
                seen[data] = f"tob_lobby_tile_{len(seen)}"
                models[seen[data]] = data
            tiles[(tx, tz)] = seen[data]
    models["tob_lobby_void"] = void_tile().encode()
    rubble_steps = [{} for _ in RUBBLE_FADE]
    for (zx, zz), m in sorted(fading.items()):
        for step, alpha in enumerate(RUBBLE_FADE):
            name = f"tob_lobby_rubble_{zx}_{zz}_{step}"
            models[name] = faded(m, alpha).encode()
            rubble_steps[step][zx * (SIZE // 8) + zz] = name
    rubble_locs = [n for step in rubble_steps for n in step.values()]
    starry = {}
    for zx in range(SIZE // 8):
        for zz in range(SIZE // 8):
            m = void_stars(zx, zz)
            if m is not None:
                name = f"tob_lobby_void_stars_{zx}_{zz}"
                models[name] = m.encode()
                starry[zx * (SIZE // 8) + zz] = name
    skies = []
    for k in range(SKY_SEGMENTS):
        models[f"tob_lobby_sky_{k}"] = sky(k).encode()
        skies.append(f"tob_lobby_sky_{k}")
    models["tob_lobby_symbol"] = symbol().encode()
    lights = []
    for name, deg, size, (hue, sat) in BOSSES:
        spot = ring_spot(deg, BOSS_RING)
        centre = npc_centre(spot, size)
        scale = NPC_SCALES.get(name, (128, 128))
        p = poses[name]
        models[f"tob_lobby_{name}"] = (live_model(p, scale) if "held" in p else from_pose(p, scale)).encode()
        offset = (centre[0] - spot[0] - 0.5, centre[1] - spot[1] - 0.5)
        models[f"tob_lobby_{name}_light"] = boss_light(size, hue, sat, offset).encode()
        lights.append(f"tob_lobby_{name}_light")
    for name, r in poses["rests"].items():
        models[f"tob_lobby_{name}_resting"] = live_model(r, NPC_SCALES.get(name, (128, 128))).encode()
    for name in ("crumble_1", "crumble_2", "crumble_3"):
        models[f"tob_lobby_pillar_{name}"] = from_pose(poses[name]).encode()
    board, gear = (npc_centre(ring_spot(d, STATION_RING), 3) for d in (-STATION_DEGREES, STATION_DEGREES))
    models["tob_lobby_notice_board"] = from_pose(poses["board"], turn=facing_middle(board)).encode()
    models["tob_lobby_display_case"] = from_pose(poses["case"], turn=facing_middle(gear)).encode()
    for name, data in models.items():
        with open(os.path.join(OUT, name + ".dat"), "wb") as f:
            f.write(data)
    animations = transitions(poses["transitions"])
    animations.update(pillar_falls(poses["pillar_fall"]))
    floors = sorted({n for n in tiles.values() if n.startswith("tob_lobby_tile_")}, key=lambda n: int(n.rsplit("_", 1)[1])) + ["tob_lobby_void"]
    scenery = ["tob_lobby_symbol"] + lights + skies + list(starry.values())
    pillars = [f"tob_lobby_pillar_{n}" for n in ("crumble_1", "crumble_2", "crumble_3")]
    with open(CONFIGS, "w") as f:
        f.write("# The lobby's floor, symbol, boss lights, crumbling pillars and the bosses' mode-switch animations: written by\n")
        f.write("# tools/lobby-models/gen.py.\n")
        for name in floors:
            f.write(f'\n[[object]]\nid = "loc.{name}"\nobjectModels = ["models.{name}"]\nobjectTypes = [22]\ninteractive = 0\nblockWalk = 0\nblockRange = false\n')
        for name in scenery + rubble_locs:
            f.write(f'\n[[object]]\nid = "loc.{name}"\nobjectModels = ["models.{name}"]\ninteractive = 0\nblockWalk = 0\nblockRange = false\n')
        for name in pillars:
            f.write(f'\n[[object]]\nid = "loc.{name}"\ninherit = "loc.tob_dungeon_verzik_pillar"\nobjectModels = ["models.{name}"]\n')
        recolour = poses["pillar_fall"]["recolour"]
        f.write("\n# Verzik's collapsing pillar at the standing pillar's size, coloured as the crumble models: the mode switch\n")
        f.write('# plays the collapse (or the rebuild) on it, then the pillar settles on the frozen model.\n')
        f.write(f'[[object]]\nid = "loc.tob_lobby_pillar_falling"\ninherit = "loc.tob_dungeon_verzik_pillar_collapse"\nsizeX = 3\nsizeY = 3\nanimationId = -1\n')
        f.write(f'originalColours = {[int(k) for k in recolour]}\nmodifiedColours = {list(recolour.values())}\n')
        for name, (frames, delays, step) in animations.items():
            f.write(f'\n[[animation]]\nid = "seq.{name}"\nframeIDs = {frames}\nframeDelays = {delays}\nframeStep = {step}\nmaxLoops = 99\n')
        f.write('\n[[enum]]\nisServerOnly = true\nid = "enum.tob_lobby_settle_ticks"\nkeyType = "NPC"\nvalueType = "INT"\n\n[enum.values]\n')
        for name, (frames, delays, step) in animations.items():
            if name.endswith("_rising") or name.replace("_calm", "") in (f"tob_lobby_{n}" for n in poses["rests"]):
                # a tick over the animation, so the held pose is on screen before the frozen model replaces it
                f.write(f'"npc.{name}" = {-(-sum(delays) // CYCLES_PER_TICK) + 1}\n')
        f.write('\n[[enum]]\nisServerOnly = true\nid = "enum.tob_lobby_pillar_ticks"\nkeyType = "LOC"\nvalueType = "INT"\n\n[enum.values]\n')
        for name in CRUMBLE_FRAMES:
            delays = animations[f"tob_lobby_pillar_{name}_fall"][1]
            f.write(f'"loc.tob_lobby_pillar_{name}" = {-(-sum(delays[:-1]) // CYCLES_PER_TICK) + 1}\n')
        f.write('\n[[enum]]\nisServerOnly = true\nid = "enum.tob_lobby_tiles"\nkeyType = "INT"\nvalueType = "LOC"\n\n[enum.values]\n')
        for (x, z), name in sorted(tiles.items()):
            f.write(f'{x * TILE_KEY + z} = "loc.{name}"\n')
        for step, zones in enumerate(rubble_steps):
            f.write(f'\n[[enum]]\nisServerOnly = true\nid = "enum.tob_lobby_rubble_{step}"\nkeyType = "INT"\nvalueType = "LOC"\n\n[enum.values]\n')
            for key, name in sorted(zones.items()):
                f.write(f'{key} = "loc.{name}"\n')
        f.write('\n[[enum]]\nisServerOnly = true\nid = "enum.tob_lobby_void_stars"\nkeyType = "INT"\nvalueType = "LOC"\n\n[enum.values]\n')
        for key, name in sorted(starry.items()):
            f.write(f'{key} = "loc.{name}"\n')
    names = list(models)
    locs = floors + scenery + pillars + EXTRA_LOCS + ["tob_lobby_pillar_falling"] + rubble_locs
    with open(GAMEVALS) as f:
        text = f.read()
    for mark in (GAMEVALS_MARK, OLD_MARK):
        if mark in text:
            text = text[: text.index(mark)]
    text = text.rstrip("\n") + "\n\n" + GAMEVALS_MARK + "\n[gamevals.models]\n"
    text += "".join(f"{n} = {MODEL_BASE + i}\n" for i, n in enumerate(names))
    live = {f"tob_lobby_{n}_live": poses["transitions"]["sequences"][f"npc:{t['npc']}"][0] for n, t in poses["transitions"]["bosses"].items()}
    text += "".join(f"{n} = {m}\n" for n, m in live.items())
    text += "\n[gamevals.loc]\n" + "".join(f"{n} = {LOC_BASE + i}\n" for i, n in enumerate(locs))
    text += "\n[gamevals.seq]\n" + "".join(f"{n} = {SEQ_BASE + i}\n" for i, n in enumerate(animations))
    with open(GAMEVALS, "w") as f:
        f.write(text)
    print(len(tiles), "tiles in", len(floors), "models;", len(names), "models,", len(locs), "locs")


if __name__ == "__main__":
    main()
