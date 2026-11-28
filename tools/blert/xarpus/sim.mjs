// sim.mjs: the sim's median and splits for the solo-trio plans (verzikSim checked out next to this repo).
import { evalXarpus, normalizePlan } from '../../../../verziksim.js/engine/xarpussolve.js';
import { HEALS_DEFAULT } from '../../../../verziksim.js/engine/xarpus.js';
import { blankPlayer } from '../../../../verziksim.js/engine/loadout.js';
const P = (open, dps, x = {}) => ({ startSpec: 100, surge: false, lbCycles: 0, open, horn: false, dps, fix: 'tick', ...x });
const B = (p, spec) => ({ p, spec, now: -1 });
const plan = (players, remaul, backups, x = {}) => ({ players, remaul, backups, defTarget: 20, holdZcb: true, zcbAsap: false, chally: false, challyAt: 5, zcbBelow: 450, ...x });
const plans = {
  1: plan([P('maul', 'claws', { lbCycles: 2 })], { 0: [0], 1: [0] }, []),
  2: plan([P('maul', 'claws'), P('maul', 'zcb', { startSpec: 95 })], { 0: [0, 1], 1: [0], 2: [] }, [B(1, 'maul'), B(1, 'ralos'), B(1, 'ralos'), B(1, 'bgs'), B(0, 'bgs')], { chally: true }),
  3: plan([P('maul', 'claws'), P('maul', 'zcb', { startSpec: 95 }), P('bgs', 'zcb', { startSpec: 95 })], { 0: [0, 1, 2], 1: [0, 1], 2: [] }, [B(0, 'ralos'), B(1, 'ralos'), B(2, 'ralos'), B(0, 'bgs')], { holdZcb: false }),
};
const fmt = (t) => { const cs = t * 60; return `${Math.floor(cs / 6000)}:${String(Math.floor(cs / 100) % 60).padStart(2, '0')}.${Math.floor(cs / 10) % 10}`; };
const q = (v, f) => v.slice().sort((a, b) => a - b)[Math.floor(v.length * f)];
for (const t of [1, 2, 3]) {
  const base = Array.from({ length: t }, (_, i) => { const g = blankPlayer(i); g.weapons = [...g.weapons, 'Elder maul', 'Bandos godsword']; return { name: g.name, gear: g }; });
  const res = evalXarpus([normalizePlan(structuredClone(plans[t]))], base, t, 0, 3000, 'xe3', { heals: HEALS_DEFAULT[t] });
  const sp = res[0].split;
  console.log(`team ${t}: median ${q(res[0].totals, 0.5)} ticks (${fmt(q(res[0].totals, 0.5))}), to screech ${q(sp.toScreech, 0.5)}, screech->end ${q(sp.kill, 0.5)}`);
}
