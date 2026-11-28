// ISAAC, the stream cipher that masks game packet opcodes: the client sends with ISAAC(seed) and
// reads with ISAAC(seed + 50).
export class Isaac {
  constructor(seed) {
    this.mem = new Int32Array(256);
    this.rsl = new Int32Array(256);
    this.count = 0;
    this.a = 0;
    this.b = 0;
    this.c = 0;
    for (let i = 0; i < seed.length; i++) this.rsl[i] = seed[i];
    this.init();
  }

  next() {
    if (this.count-- === 0) {
      this.isaac();
      this.count = 255;
    }
    return this.rsl[this.count];
  }

  isaac() {
    const mem = this.mem;
    let a = this.a;
    let b = (this.b + ++this.c) | 0;
    for (let i = 0; i < 256; i++) {
      const x = mem[i];
      switch (i & 3) {
        case 0: a ^= a << 13; break;
        case 1: a ^= a >>> 6; break;
        case 2: a ^= a << 2; break;
        default: a ^= a >>> 16;
      }
      a = (a + mem[(i + 128) & 255]) | 0;
      const y = (mem[(x >>> 2) & 255] + a + b) | 0;
      mem[i] = y;
      b = (mem[(y >>> 10) & 255] + x) | 0;
      this.rsl[i] = b;
    }
    this.a = a;
    this.b = b;
  }

  init() {
    const g = new Int32Array(8).fill(0x9e3779b9 | 0);
    const mix = () => {
      g[0] ^= g[1] << 11; g[3] = (g[3] + g[0]) | 0; g[1] = (g[1] + g[2]) | 0;
      g[1] ^= g[2] >>> 2; g[4] = (g[4] + g[1]) | 0; g[2] = (g[2] + g[3]) | 0;
      g[2] ^= g[3] << 8; g[5] = (g[5] + g[2]) | 0; g[3] = (g[3] + g[4]) | 0;
      g[3] ^= g[4] >>> 16; g[6] = (g[6] + g[3]) | 0; g[4] = (g[4] + g[5]) | 0;
      g[4] ^= g[5] << 10; g[7] = (g[7] + g[4]) | 0; g[5] = (g[5] + g[6]) | 0;
      g[5] ^= g[6] >>> 4; g[0] = (g[0] + g[5]) | 0; g[6] = (g[6] + g[7]) | 0;
      g[6] ^= g[7] << 8; g[1] = (g[1] + g[6]) | 0; g[7] = (g[7] + g[0]) | 0;
      g[7] ^= g[0] >>> 9; g[2] = (g[2] + g[7]) | 0; g[0] = (g[0] + g[1]) | 0;
    };
    for (let i = 0; i < 4; i++) mix();
    for (const source of [this.rsl, this.mem]) {
      for (let i = 0; i < 256; i += 8) {
        for (let j = 0; j < 8; j++) g[j] = (g[j] + source[i + j]) | 0;
        mix();
        for (let j = 0; j < 8; j++) this.mem[i + j] = g[j];
      }
    }
    this.isaac();
    this.count = 256;
  }
}
