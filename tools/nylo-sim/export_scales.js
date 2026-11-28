// Writes the server's tob/nylo_scales.tsv from scales.json: each party size's roles in seat order (key, style, kit)
// and each role's prefire tile per wave, in world coordinates.
//   node export_scales.js <out.tsv>
'use strict';
const fs = require('fs');
const { SCALES } = require('./sim');

const WEAPON = { scythe: 'Scythe', smash: 'Smash', thrust: 'Thrust', crossbows: 'Crossbows', ayak: 'Ayak', tbow: 'Tbow', chins: 'Chins', claws: 'Claws', barrage: 'Barrage', tome: 'Tome', dinh: 'Dinh', tomespec: 'TomeSpec' };
const X0 = 3264, Z0 = 4224;
const lines = ['# Nylocas roles by party size, from the sim\'s scales.json (Blert\'s 50 fastest rooms of each size)'];
for (const [n, sc] of Object.entries(SCALES)) {
  sc.roles.forEach((r, i) => lines.push(['role', n, i, r.key, r.style, r.kit.map((w) => WEAPON[w]).join(',')].join('\t')));
  sc.roles.forEach((r, i) => sc.prefires.forEach((row, w) => lines.push(['prefire', n, r.key, w + 1, row[i][0] + X0, row[i][1] + Z0].join('\t'))));
}
fs.writeFileSync(process.argv[2], lines.join('\n') + '\n');
console.log(lines.length, 'lines');
