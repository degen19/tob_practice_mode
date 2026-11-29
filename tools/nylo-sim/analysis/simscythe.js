// simscythe.js <weights> <scale>: the sim's scythe swings a room on smalls/bigs, and smalls hit alone
const S = '/home/claude/tob_practice_mode/tools/nylo-sim/';
const { Room } = require(S + 'sim'); const { LinearPolicy } = require(S + 'policy'); const { unflat } = require(S + 'es');
const j = require(require('path').resolve(process.argv[2])); const scale = +process.argv[3];
const pol = new LinearPolicy(unflat(Float64Array.from(j.theta), j.nf, j.roles || ['G', 'R', 'M']));
const orig = Room.prototype.attack; const c = { small: 0, big: 0, lone: 0 };
Room.prototype.attack = function (p, w, n, wanted, all) {
  if (w === 'scythe') {
    if (n.big) c.big++; else {
      c.small++;
      const near = all.filter((o) => o !== n && o.hp > 0 && n.x >= o.x - 1 && n.x <= o.x + o.size && n.z >= o.z - 1 && n.z <= o.z + o.size);
      if (!near.length) c.lone++;
    }
  }
  return orig.call(this, p, w, n, wanted, all);
};
const N = 100; for (let s = 0; s < N; s++) new Room(700000 + s, pol, { scale }).run();
console.log('sim scale', scale, 'scythe/room on smalls', (c.small / N).toFixed(1), 'bigs', (c.big / N).toFixed(1), 'lone smalls', Math.round(100 * c.lone / Math.max(c.small, 1)) + '%');
