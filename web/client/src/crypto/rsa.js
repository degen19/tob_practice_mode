/* eslint-env es2020 */
// Textbook RSA as the game client does it: the block as a positive big-endian integer, m^e mod n,
// written back as Java's BigInteger.toByteArray() (a leading zero byte when the top bit is set).
export function rsaEncrypt(block, modulusHex, exponent = 0x10001n) {
  let m = 0n;
  for (const b of block) m = (m << 8n) | BigInt(b);
  const c = modPow(m, exponent, BigInt("0x" + modulusHex));
  let hex = c.toString(16);
  if (hex.length % 2) hex = "0" + hex;
  if (parseInt(hex.slice(0, 2), 16) & 0x80) hex = "00" + hex;
  const out = new Uint8Array(hex.length / 2);
  for (let i = 0; i < out.length; i++) out[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  return out;
}

function modPow(base, exp, mod) {
  let result = 1n;
  base %= mod;
  while (exp > 0n) {
    if (exp & 1n) result = (result * base) % mod;
    base = (base * base) % mod;
    exp >>= 1n;
  }
  return result;
}
