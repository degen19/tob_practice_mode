// migrate.js <in.json> <out.json> [name=value ...]: a weights file into the sim's current layout by feature name;
// new features start at the given value (default 0)
const S = '/home/claude/tob_practice_mode/tools/nylo-sim/';
const fs = require('fs'); const { WEAPON_NAMES } = require(S + 'sim'); const P = require(S + 'policy');
const [src, dst, ...sets] = process.argv.slice(2);
const init = Object.fromEntries(sets.map((s) => s.split('=')).map(([k, v]) => [k, +v]));
const j = JSON.parse(fs.readFileSync(src));
const F = j.features.length, oldW = (j.nfa || j.nf) - F;
const oldNames = [...j.features, ...WEAPON_NAMES.slice(0, oldW), ...(j.post || [])];
const names = [...P.FEATURES, ...WEAPON_NAMES, ...P.POST_FEATURES];
const blocks = j.theta.length / j.nf, nf = names.length, th = new Array(blocks * nf).fill(0);
for (let b = 0; b < blocks; b++) names.forEach((nm, i) => { const k = oldNames.indexOf(nm); th[b * nf + i] = k >= 0 ? j.theta[b * j.nf + k] : (init[nm] ?? 0); });
Object.assign(j, { theta: th, nf, nfa: P.FEATURES.length + WEAPON_NAMES.length, features: P.FEATURES, post: P.POST_FEATURES });
fs.writeFileSync(dst, JSON.stringify(j)); console.log(dst, blocks, 'blocks', j.nf, 'wide');
