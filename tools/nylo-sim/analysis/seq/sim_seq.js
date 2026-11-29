// sim_seq.js <weights> <scale> [rooms=150] [first=4]: the bots' first attacks after each wave from 20, labelled as
// blert_seq.py does, as JSON {seat: {wave: [[label, ...] per room]}}
const S = '/home/claude/tob_practice_mode/tools/nylo-sim/';
const { Room, WAVES } = require(S + 'sim'); const { LinearPolicy } = require(S + 'policy'); const { unflat } = require(S + 'es');
const j = require(require('path').resolve(process.argv[2])); const scale = +process.argv[3];
const N = +(process.argv[4] || 150), FIRST = +(process.argv[5] || 4);
const pol = new LinearPolicy(unflat(Float64Array.from(j.theta), j.nf, j.roles || ['G', 'R', 'M']));
const SHORT = { crossbows: 'xbow', chins: 'chin', smash: 'obligator', thrust: 'obligator', barrage: 'barrage', blades: 'blades' };
function label(n, wave) {
  if (n.split) return 'split' + n.style;
  const w = n.wave, sp = WAVES[w - 1].spawns, same = sp.filter((s) => s.lane === n.lane);
  let slot = '';
  if (same.length > 1) slot = n.lane === 'S' ? (n.spawnX === Math.min(...same.map((s) => s.x)) ? 'w' : 'e') : (n.spawnZ === Math.max(...same.map((s) => s.y)) ? 'n' : 's');
  const body = `${n.lane}${n.big ? 'B' : 's'}${n.rot[0]}`;
  return w >= wave ? `w${w}${n.lane}${slot}${n.big ? 'B' : 's'}${n.rot[0]}` : `old${body}(-${wave - w})`;
}
const out = {};
const orig = Room.prototype.attack;
Room.prototype.attack = function (p, w, n, wanted, all) {
  const wave = this.wave;
  if (wave >= 20) {
    const t0 = this.waveAt[wave] ?? this.t;
    const rows = ((out[p.role] ||= {})[wave] ||= {});
    const row = (rows[this.seed] ||= []);
    if (row.length < FIRST) row.push(`${label(n, wave)}:${SHORT[w] || w}@${this.t - t0 >= 0 ? '+' : ''}${this.t - t0}`);
  }
  return orig.call(this, p, w, n, wanted, all);
};
const origSpawn = Room.prototype.spawnNylo;
Room.prototype.spawnNylo = function (sp) { const k = this.nylos.length; const r = origSpawn.call(this, sp); for (const n of this.nylos.slice(k)) { n.spawnX = sp.x; n.spawnZ = sp.y; } return r; };
for (let s = 0; s < N; s++) {
  const r = new Room(700000 + s, pol, { scale });
  r.seed = s; r.waveAt = {};
  const step = r.step.bind(r); let w = 0;
  r.step = () => { step(); if (r.wave !== w) { w = r.wave; r.waveAt[w] = r.t - 1; } };
  r.run();
}
const res = {};
for (const [seat, waves] of Object.entries(out)) { res[seat] = {}; for (const [w, rooms] of Object.entries(waves)) res[seat][w] = Object.values(rooms); }
console.log(JSON.stringify(res));
