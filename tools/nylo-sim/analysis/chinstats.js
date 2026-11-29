// chinstats.js <weights> <scale>: chins a room, how many splash wrong colours, and nylos every player is nulled on
const S = '/home/claude/tob_practice_mode/tools/nylo-sim/';
const { Room } = require(S + 'sim'); const { LinearPolicy } = require(S + 'policy'); const { unflat } = require(S + 'es');
const j = require(require('path').resolve(process.argv[2])); const scale = +process.argv[3];
const pol = new LinearPolicy(unflat(Float64Array.from(j.theta), j.nf, j.roles || ['G', 'R', 'M']));
const orig = Room.prototype.attack; let c = { chin: 0, chinWrong: 0, wrongNylos: 0, anyWrong: 0, dead: 0 };
Room.prototype.attack = function (p, w, n, wanted, all) {
  const wr = this.wrongs(w, n, p, all);
  if (w === 'chins') { c.chin++; if (wr.length) c.chinWrong++; }
  if (wr.length) c.anyWrong++;
  for (const o of wr) { const party = this.players.length; const after = o.nulled | (1 << p.i); if (after === (1 << party) - 1) c.dead++; }
  return orig.call(this, p, w, n, wanted, all);
};
const N = 100; for (let s = 0; s < N; s++) new Room(700000 + s, pol, { scale }).run();
for (const k in c) c[k] = (c[k] / N).toFixed(1); console.log('scale', scale, c);
