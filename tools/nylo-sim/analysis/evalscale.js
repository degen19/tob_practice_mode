'use strict';
// evalscale.js <sim dir> <weights.json> <scale> [rooms] [seed0]: a scale's rooms with a weights file; roles the file
// doesn't have take the trio role of their style (a solo the ranger's)
const path = require('path'), fs = require('fs');
const SIM = path.resolve(process.argv[2]);
const { Room, SCALES } = require(path.join(SIM, 'sim'));
const P = require(path.join(SIM, 'policy'));
const { unflat } = require(path.join(SIM, 'es'));
const j = JSON.parse(fs.readFileSync(process.argv[3]));
const scale = +process.argv[4], N = +(process.argv[5] || 300), S0 = +(process.argv[6] || 700000);
const NF = P.NF + P.NP, from = j.roles || ['G', 'R', 'M'];
const roles = SCALES[scale].roles;
const theta = new Float64Array(roles.length * 3 * NF);
roles.forEach((r, k) => {
  let i = from.indexOf(r.key); if (i < 0) i = Math.max(0, from.indexOf(r.style === 'S' ? 'R' : r.style));
  for (let ph = 0; ph < 3; ph++) theta.set(j.theta.slice((i * 3 + ph) * NF, (i * 3 + ph + 1) * NF), (k * 3 + ph) * NF);
});
const pol = new P.LinearPolicy(unflat(theta, NF, roles.map((r) => r.key)));
const b = [], w31 = [], st = [];
for (let s = 0; s < N; s++) { const r = new Room(S0 + s, pol, { scale }).run(); b.push(r.boss); w31.push(r.w31); st.push(r.stalls); }
const med = (a) => [...a].sort((x, y) => x - y)[a.length >> 1], mean = (a) => a.reduce((x, y) => x + y, 0) / a.length;
const clock = (t) => `${Math.floor(t * 0.6 / 60)}:${(t * 0.6 % 60).toFixed(1).padStart(4, '0')}`;
console.log(`scale ${scale}: boss median ${med(b)} (${clock(med(b))}) mean ${mean(b).toFixed(1)} | wave 31 median ${med(w31)} | stalls ${mean(st).toFixed(2)} | timeouts ${b.filter((x) => x > 420).length}`);
