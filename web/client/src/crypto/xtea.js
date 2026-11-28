const GOLDEN_RATIO = 0x9e3779b9;
const ROUNDS = 32;

/** Encrypts every whole 8-byte block of `data` in place; a shorter tail is left as it is. */
export function xteaEncrypt(data, key) {
  const view = new DataView(data.buffer, data.byteOffset, data.byteLength);
  for (let off = 0; off + 8 <= data.length; off += 8) {
    let v0 = view.getInt32(off);
    let v1 = view.getInt32(off + 4);
    let sum = 0;
    for (let i = 0; i < ROUNDS; i++) {
      v0 = (v0 + ((((v1 << 4) ^ (v1 >>> 5)) + v1) ^ (sum + key[sum & 3]))) | 0;
      sum = (sum + GOLDEN_RATIO) | 0;
      v1 = (v1 + ((((v0 << 4) ^ (v0 >>> 5)) + v0) ^ (sum + key[(sum >>> 11) & 3]))) | 0;
    }
    view.setInt32(off, v0);
    view.setInt32(off + 4, v1);
  }
  return data;
}
