import { Packet } from "./packet.js";
import { SERVER_PROT } from "./serverprot.js";

export const VAR_BYTE = -1;
export const VAR_SHORT = -2;
const NO_TIMEOUT = 6;
const KEEPALIVE_MS = 1000;

/** The game connection after login: the server's packets one at a time, and ours out. */
export class GameStream {
  constructor(socket, inCipher, outCipher) {
    this.socket = socket;
    this.cipher = inCipher;
    this.outCipher = outCipher;
    this.lastSent = Date.now();
    this.keepalive = setInterval(() => {
      if (socket.closed) clearInterval(this.keepalive);
      else if (Date.now() - this.lastSent >= KEEPALIVE_MS) this.send(NO_TIMEOUT);
    }, KEEPALIVE_MS / 2);
  }

  /** A client packet: the opcode masked with ISAAC, the size if it varies (VAR_BYTE / VAR_SHORT), then the payload. */
  send(opcode, payload = new Uint8Array(0), size = payload.length) {
    const head = size === VAR_BYTE ? 2 : size === VAR_SHORT ? 3 : 1;
    const out = new Uint8Array(head + payload.length);
    out[0] = (opcode + this.outCipher.next()) & 0xff;
    if (size === VAR_BYTE) out[1] = payload.length;
    if (size === VAR_SHORT) {
      out[1] = payload.length >> 8;
      out[2] = payload.length;
    }
    out.set(payload, head);
    this.socket.write(out);
    this.lastSent = Date.now();
  }

  close() {
    clearInterval(this.keepalive);
    this.socket.close();
  }

  async next() {
    let opcode = ((await this.socket.read(1))[0] - this.cipher.next()) & 0xff;
    if (opcode >= 0x80) opcode = ((opcode & 0x7f) << 8) | (((await this.socket.read(1))[0] - this.cipher.next()) & 0xff);
    const prot = SERVER_PROT[opcode];
    if (!prot) throw new Error(`unknown server packet ${opcode}`);
    const [name, fixed] = prot;
    let size = fixed;
    if (size === VAR_BYTE) size = (await this.socket.read(1))[0];
    else if (size === VAR_SHORT) size = new Packet(await this.socket.read(2)).g2();
    return { opcode, name, payload: new Packet(size ? await this.socket.read(size) : new Uint8Array(0)) };
  }
}

export function readMessageGame(p) {
  const type = p.data[p.pos] < 128 ? p.g1() : p.g2() - 0x8000;
  const name = p.g1() === 1 ? p.gjstr() : null;
  return { type, name, text: p.gjstr() };
}
