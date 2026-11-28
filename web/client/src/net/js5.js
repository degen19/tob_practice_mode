import { Packet } from "./packet.js";

const INIT_JS5 = 15;
const URGENT = 1;
const LOGGED_OUT = 3;
const BLOCK = 512;
const OK = 0;
const OUT_OF_DATE = 6;

// The cache, group by group, from the game server's own JS5 service: the same files RuneLite downloads.
export class Js5 {
  constructor(socket) {
    this.socket = socket;
    this.queue = Promise.resolve();
  }

  static async connect(socket, revision) {
    socket.write(Packet.alloc(21).p1(INIT_JS5).p4(revision).p4(0).p4(0).p4(0).p4(0).bytes());
    const [status] = await socket.read(1);
    if (status === OUT_OF_DATE) throw new Error(`the server is not revision ${revision}`);
    if (status !== OK) throw new Error(`JS5 refused the connection (${status})`);
    socket.write(Packet.alloc(4).p1(LOGGED_OUT).p1(0).p2(0).bytes());
    return new Js5(socket);
  }

  /** The raw container of one group: compression byte, length, and data, as stored in the cache. */
  request(archive, group) {
    const next = this.queue.then(() => this.fetch(archive, group));
    this.queue = next.catch(() => {});
    return next;
  }

  async fetch(archive, group) {
    this.socket.write(Packet.alloc(4).p1(URGENT).p1(archive).p2(group).bytes());
    const head = new Packet(await this.socket.read(8));
    const gotArchive = head.g1();
    const gotGroup = head.g2();
    if (gotArchive !== archive || gotGroup !== group) {
      throw new Error(`JS5 answered ${gotArchive}/${gotGroup} for ${archive}/${group}`);
    }
    const compression = head.g1();
    const length = head.g4();
    const size = 5 + length + (compression === 0 ? 0 : 4);
    const container = new Uint8Array(size);
    container.set(head.data.subarray(3), 0);
    let filled = 5;
    let inBlock = 8;
    while (filled < size) {
      if (inBlock === BLOCK) {
        const [marker] = await this.socket.read(1);
        if (marker !== 0xff) throw new Error(`JS5 block marker ${marker}`);
        inBlock = 1;
      }
      const take = Math.min(BLOCK - inBlock, size - filled);
      container.set(await this.socket.read(take), filled);
      filled += take;
      inBlock += take;
    }
    return container;
  }
}
