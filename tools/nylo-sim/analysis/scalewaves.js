'use strict';
// scalewaves.js <weights.json> <scale>: median wave spawn ticks and per-wave stall share in the sim
const P0 = '/home/claude/tob_practice_mode/tools/nylo-sim/';
const { Room, SCALES } = require(P0 + 'sim'); const P = require(P0 + 'policy'); const { unflat } = require(P0 + 'es');
const j = require(process.argv[2]); const scale = +process.argv[3];
const pol = new P.LinearPolicy(unflat(Float64Array.from(j.theta), P.NF + P.NP, j.roles || ['G', 'R', 'M']));
const s = {}, N = 150, att = {}, st = {};
for (let k = 0; k < N; k++) {
  const r = new Room(700000 + k, pol, { scale }); const o = r.attack.bind(r);
  r.attack = (p, w, ...a) => { const key = p.role + ':' + w; att[key] = (att[key] || 0) + 1; return o(p, w, ...a); };
  let w = 0, k0 = 0; while (r.bossAt < 0 && r.t < 600) { r.step(); if (r.stalls !== k0) { st[r.wave] = (st[r.wave] || 0) + r.stalls - k0; k0 = r.stalls; } if (r.wave !== w) { w = r.wave; (s[w] ||= []).push(r.t - 1); } }
}
const med = (a) => [...a].sort((x, y) => x - y)[a.length >> 1];
console.log('waves', [5, 10, 12, 14, 15, 16, 18, 20, 25, 28, 31].map((w) => w + ':' + med(s[w])).join(' '));
console.log('attacks per room', Object.entries(att).sort().map(([k, v]) => `${k} ${(v / N).toFixed(0)}`).join(' | '));
console.log('stalls per room by wave', Object.entries(st).map(([w, v]) => `${w}:${(v / N).toFixed(2)}`).join(' '));
