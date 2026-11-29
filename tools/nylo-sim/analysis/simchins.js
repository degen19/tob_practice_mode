// simchins.js <weights> <scale>: chin throws in the sim, nylos hit (right colour) and expected kills a throw
const S = '/home/claude/tob_practice_mode/tools/nylo-sim/';
const { Room } = require(S + 'sim'); const P = require(S + 'policy'); const { unflat } = require(S + 'es');
const j = require(require('path').resolve(process.argv[2])); const scale = +process.argv[3];
const pol = new P.LinearPolicy(unflat(Float64Array.from(j.theta), j.nf, j.roles));
let throws = 0, hits = 0, kills = 0;
const orig = Room.prototype.attack;
Room.prototype.attack = function (p, w, n, wanted, all) {
  if (w === 'chins') { const vic = this.victims(w, n, p, wanted); throws++; hits += vic.length; for (const v of vic) kills += P.killP('chins', v.big, v.hp - v.pending); }
  return orig.call(this, p, w, n, wanted, all);
};
for (let s = 0; s < 100; s++) new Room(700000 + s, pol, { scale }).run();
console.log(`sim: ${throws} chin throws, ${(hits / throws).toFixed(2)} nylos hit a throw, ${(kills / throws).toFixed(2)} killed a throw`);
