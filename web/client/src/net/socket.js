/* eslint-env es2020 */
// A WebSocket to the relay as a byte stream: read(n) resolves once n bytes have arrived, in order.
export class GameSocket {
  static open(url, WebSocketImpl = globalThis.WebSocket) {
    return new Promise((resolve, reject) => {
      const ws = new WebSocketImpl(url);
      ws.binaryType = "arraybuffer";
      ws.onopen = () => resolve(new GameSocket(ws));
      ws.onerror = () => reject(new Error(`cannot reach ${url}`));
    });
  }

  constructor(ws) {
    this.ws = ws;
    this.chunks = [];
    this.buffered = 0;
    this.waiting = null;
    this.closed = false;
    ws.onmessage = (e) => {
      const chunk = new Uint8Array(e.data);
      this.chunks.push(chunk);
      this.buffered += chunk.length;
      this.wake();
    };
    ws.onclose = () => {
      this.closed = true;
      this.wake();
    };
  }

  get available() {
    return this.buffered;
  }

  write(bytes) {
    if (this.closed) throw new Error("connection closed");
    this.ws.send(bytes);
  }

  async read(n) {
    while (this.buffered < n) {
      if (this.closed) throw new Error("connection closed");
      await new Promise((resolve) => (this.waiting = resolve));
    }
    const out = new Uint8Array(n);
    let filled = 0;
    while (filled < n) {
      const head = this.chunks[0];
      const take = Math.min(head.length, n - filled);
      out.set(head.subarray(0, take), filled);
      filled += take;
      if (take === head.length) this.chunks.shift();
      else this.chunks[0] = head.subarray(take);
    }
    this.buffered -= n;
    return out;
  }

  close() {
    this.closed = true;
    this.ws.close();
    this.wake();
  }

  wake() {
    const w = this.waiting;
    this.waiting = null;
    if (w) w();
  }
}
