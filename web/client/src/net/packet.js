export class Packet {
  constructor(data) {
    this.data = data instanceof Uint8Array ? data : new Uint8Array(data);
    this.pos = 0;
  }

  static alloc(size) {
    return new Packet(new Uint8Array(size));
  }

  get remaining() {
    return this.data.length - this.pos;
  }

  g1() {
    return this.data[this.pos++];
  }

  g1s() {
    return (this.data[this.pos++] << 24) >> 24;
  }

  g2() {
    const d = this.data;
    const v = (d[this.pos] << 8) | d[this.pos + 1];
    this.pos += 2;
    return v;
  }

  g4() {
    const d = this.data;
    const v = ((d[this.pos] << 24) | (d[this.pos + 1] << 16) | (d[this.pos + 2] << 8) | d[this.pos + 3]) >>> 0;
    this.pos += 4;
    return v;
  }

  g4s() {
    return this.g4() | 0;
  }

  /** The smart used by reference tables of protocol 7+: two bytes, or four with the top bit set. */
  gSmart2or4() {
    return this.data[this.pos] & 0x80 ? this.g4() & 0x7fffffff : this.g2();
  }

  gjstr() {
    const start = this.pos;
    while (this.data[this.pos] !== 0) this.pos++;
    const s = latin1(this.data.subarray(start, this.pos));
    this.pos++;
    return s;
  }

  gdata(n) {
    const out = this.data.subarray(this.pos, this.pos + n);
    this.pos += n;
    return out;
  }

  p1(v) {
    this.data[this.pos++] = v;
    return this;
  }

  p2(v) {
    this.data[this.pos++] = v >>> 8;
    this.data[this.pos++] = v;
    return this;
  }

  p4(v) {
    this.data[this.pos++] = v >>> 24;
    this.data[this.pos++] = v >>> 16;
    this.data[this.pos++] = v >>> 8;
    this.data[this.pos++] = v;
    return this;
  }

  pdata(bytes) {
    this.data.set(bytes, this.pos);
    this.pos += bytes.length;
    return this;
  }

  bytes() {
    return this.data.subarray(0, this.pos);
  }
}

function latin1(bytes) {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return s;
}
