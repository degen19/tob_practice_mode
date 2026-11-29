'use strict';
// node sim_record.js <nylo-sim dir> <policy.json> <out.json> <seed>...: replays sim rooms tick by tick for the viewer.
const path = require('path');
const fs = require('fs');
const SIM = path.resolve(process.argv[2]);
const { Room, SCALES } = require(path.join(SIM, 'sim'));
const { LinearPolicy, NF, NP } = require(path.join(SIM, 'policy'));
const { unflat } = require(path.join(SIM, 'es'));
const W = JSON.parse(fs.readFileSync(process.argv[3]));
const SCALE = +(process.env.SCALE || W.scale || 3);
const ROLE_KEYS = SCALES[SCALE].roles.map((r) => r.key);
const pol = new LinearPolicy(unflat(Float64Array.from(W.theta), NF + NP, W.roles || ['G', 'R', 'M']));
const seeds = process.argv.slice(5).map(Number);
const ROLE_NAME = { S: 'solo', G: 'mage', R: 'ranger', M: 'melee', F: 'freeze', GE: 'east mage', GW: 'west mage', ME: 'east melee', MW: 'west melee' };
const STYLE = { M: 0, R: 1, G: 2 };
const rooms = seeds.map((seed) => {
  const room = new Room(seed, pol, { scale: SCALE });
  const frames = [];
  let attacks = [];
  const attack = room.attack.bind(room);
  room.attack = (p, w, n, wanted, all) => { attacks.push([p.i, n.id, w]); return attack(p, w, n, wanted, all); };
  while ((room.bossAt < 0 || room.t <= room.bossAt) && room.t < 620) {
    const t = room.t;
    room.step();
    frames.push({
      t, w: room.wave, c: room.roomCount(), cap: room.cap(),
      n: room.nylos.filter((n) => !n.gone).map((n) => [n.id, n.x, n.z, n.size, STYLE[n.style], Math.max(0, n.hp), n.big ? 16 : 8,
        (n.aggro ? 1 : 0) | (n.hp <= 0 ? 2 : 0) | (n.exploding >= 0 ? 4 : 0) | (n.frozenUntil > t ? 8 : 0)]),
      p: room.players.map((p) => [p.x, p.z]),
      a: attacks,
      pl: room.pillars.filter((p) => p.hp > 0).map((p) => p.name),
    });
    attacks = [];
  }
  return { name: `bots ${['', 'solo', 'duo', 'trio', '4s', '5s'][SCALE]}, seed ${seed}`, source: 'sim', scale: SCALE, boss: room.bossAt, stalls: room.stalls, roles: ROLE_KEYS.map((k) => ROLE_NAME[k]), frames };
});
fs.writeFileSync(process.argv[4], JSON.stringify(rooms));
console.log(rooms.map((r) => `${r.name}: boss ${r.boss}, stalls ${r.stalls}, ${r.frames.length} frames`).join('\n'));
