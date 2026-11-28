import { Packet } from "../net/packet.js";

const NONE = 0;
const BZIP2 = 1;
const GZIP = 2;

export async function decompress(container) {
  const p = new Packet(container);
  const compression = p.g1();
  const length = p.g4();
  if (compression === NONE) return p.gdata(length);
  const expected = p.g4();
  const body = p.gdata(length);
  let out;
  if (compression === GZIP) {
    out = await inflate(body, "gzip");
  } else if (compression === BZIP2) {
    throw new Error("bzip2 groups are not supported; the server cache is built without them");
  } else {
    throw new Error(`unknown compression ${compression}`);
  }
  if (out.length !== expected) throw new Error(`decompressed ${out.length} bytes, expected ${expected}`);
  return out;
}

async function inflate(bytes, format) {
  const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream(format));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}
