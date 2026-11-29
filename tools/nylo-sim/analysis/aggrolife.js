// aggrolife.js <weights> <scale>: how long nylos that spawn aggressive live (to death or expiry), and splits
const S = '/home/claude/tob_practice_mode/tools/nylo-sim/';
const { Room } = require(S + 'sim'); const { LinearPolicy } = require(S + 'policy'); const { unflat } = require(S + 'es');
const j = require(require('path').resolve(process.argv[2])); const scale = +process.argv[3];
const pol = new LinearPolicy(unflat(Float64Array.from(j.theta), j.nf, j.roles || ['G', 'R', 'M']));
const orig = Room.prototype.nylo; const out = { aggro: [], split: [] }; let expired = 0;
Room.prototype.nylo = function (n) {
  if (n._k === undefined) n._k = n.aggro ? 'aggro' : n.split ? 'split' : '';
  const before = n.diedAt < 0 && n.exploding < 0;
  orig.call(this, n);
  if (before && n._k && (n.diedAt >= 0 || n.exploding >= 0)) { out[n._k].push(this.t - n.born); if (n.exploding >= 0) expired++; }
};
const N = 100; for (let s = 0; s < N; s++) new Room(700000 + s, pol, { scale }).run();
const q = (a, p) => [...a].sort((x, y) => x - y)[Math.floor(p * a.length)];
for (const k in out) console.log(k, 'per room', (out[k].length / N).toFixed(1), 'median', q(out[k], 0.5), 'p90', q(out[k], 0.9));
console.log('aggro/split expired per room', (expired / N).toFixed(1));
