'use strict';
// tsv2json.js <sim dir> <weights.tsv> <out.json>: a shipped weights file back into the sim's theta layout, by name
const path = require('path'), fs = require('fs');
const SIM = path.resolve(process.argv[2]);
const { WEAPON_NAMES } = require(path.join(SIM, 'sim'));
const P = require(path.join(SIM, 'policy'));
const names = [...P.FEATURES, ...WEAPON_NAMES, ...P.POST_FEATURES], NF = names.length;
const blocks = ['G0', 'G1', 'G2', 'R0', 'R1', 'R2', 'M0', 'M1', 'M2'];
const theta = new Array(9 * NF).fill(0);
let set = 0, missing = new Set();
for (const line of fs.readFileSync(process.argv[3], 'utf8').split('\n')) {
  const f = line.split('\t');
  if (f[0] !== 'w') continue;
  const b = blocks.indexOf(f[1]), i = names.indexOf(f[2]);
  if (b < 0 || i < 0) { missing.add(f[2]); continue; }
  theta[b * NF + i] = +f[3]; set++;
}
fs.writeFileSync(process.argv[4], JSON.stringify({ gen: 0, val: { boss: 0 }, theta, nf: NF, nfa: P.NF, phases: 3, features: names }));
console.log('weights set', set, 'of', 9 * NF, missing.size ? 'unknown names: ' + [...missing].join(',') : '');
