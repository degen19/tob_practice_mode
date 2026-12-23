import { Packet } from "./packet.js";
import { rsaEncrypt } from "../crypto/rsa.js";
import { xteaEncrypt } from "../crypto/xtea.js";
import { Isaac } from "../crypto/isaac.js";

const INIT_GAME_CONNECTION = 14;
const GAMELOGIN = 16;
const POW_REPLY = 19;
const SUCCESSFUL = 0;
const OK = 2;
const PROOF_OF_WORK = 69;
const DISALLOWED_BY_SCRIPT = 29;
const DESKTOP = 1;
const OTP_NONE = 2;
const PASSWORD = 0;
const SHA256_CHALLENGE = 0;
const CRC_COUNT = 23;
const HOST_PLATFORM_STATS_VERSION = 9;
/**
 * The OK response's fields: authenticator (5), staff level, player mod, index (2), member, and the
 * account hash, user id and user hash (8 each), as rsprot's OkLoginResponseEncoder writes them. Its
 * size byte is a fixed 37 that the client ignores (rsprot's GameLoginResponseHandler), so it isn't used.
 */
const OK_PAYLOAD_BYTES = 5 + 1 + 1 + 2 + 1 + 8 + 8 + 8;

/** CRC slots of the 242 login block, in the order the desktop client writes them, with each one's byte order. */
const CRC_ORDER = [
  [2, 3], [15, 2], [8, 3], [12, 2], [22, 1], [19, 3], [1, 1], [7, 1], [17, 0], [14, 3], [5, 0], [13, 1],
  [11, 2], [20, 2], [3, 3], [6, 1], [18, 1], [21, 3], [10, 1], [4, 0], [16, 1], [0, 3], [9, 1],
];

const RESPONSES = {
  3: "Invalid username or password.",
  4: "Your account has been disabled.",
  5: "Your account is already logged in. Try again in 60 seconds.",
  6: "The game has been updated; reload the page.",
  7: "This world is full.",
  9: "Login limit exceeded: too many connections from your address.",
  13: "Could not complete login. Please try again.",
  14: "The server is being updated. Please wait a few minutes.",
};

/**
 * Logs in over an open socket the way the revision's desktop client does. Resolves to the login
 * details and the two ISAAC ciphers for the game stream that follows on the same socket.
 */
export async function login(socket, { revision, modulus, username, password, crcs, width = 765, height = 503, onProof, solve = solveSha256 }) {
  socket.write(Uint8Array.of(INIT_GAME_CONNECTION));
  const [status] = await socket.read(1);
  if (status !== SUCCESSFUL) throw new Error(RESPONSES[status] ?? `login refused (${status})`);
  const sessionId = await socket.read(8);

  const seed = Array.from(crypto.getRandomValues(new Int32Array(4)));
  socket.write(gameLogin({ revision, modulus, username, password, crcs, width, height, seed, sessionId }));

  let [response] = await socket.read(1);
  if (response === PROOF_OF_WORK) {
    const p = new Packet(await socket.read(new Packet(await socket.read(2)).g2()));
    if (p.g1() !== SHA256_CHALLENGE) throw new Error("unknown proof of work");
    const nonce = await solve(p.g1(), p.g1(), p.gjstr());
    socket.write(Packet.alloc(11).p1(POW_REPLY).p2(8).p4(Number(nonce >> 32n)).p4(Number(nonce & 0xffffffffn)).bytes());
    onProof?.();
    [response] = await socket.read(1);
  }
  if (response === DISALLOWED_BY_SCRIPT) {
    const p = new Packet(await socket.read(new Packet(await socket.read(2)).g2()));
    const lines = [p.gjstr(), p.gjstr(), p.gjstr()].filter((line) => line.length > 0);
    throw new Error(lines.join(" ") || "The server turned this login down.");
  }
  if (response !== OK) throw new Error(RESPONSES[response] ?? `login refused (${response})`);
  await socket.read(1);
  const ok = new Packet(await socket.read(OK_PAYLOAD_BYTES));
  ok.gdata(5);
  const staffModLevel = ok.g1();
  ok.g1();
  const index = ok.g2();
  const member = ok.g1() === 1;
  return {
    seed,
    staffModLevel,
    index,
    member,
    outCipher: new Isaac(seed),
    inCipher: new Isaac(seed.map((s) => s + 50)),
  };
}

function gameLogin({ revision, modulus, username, password, crcs, width, height, seed, sessionId }) {
  if (crcs.length < CRC_COUNT) throw new Error(`need ${CRC_COUNT} archive crcs, have ${crcs.length}`);
  const rsa = Packet.alloc(256);
  rsa.p1(1);
  for (const s of seed) rsa.p4(s);
  rsa.pdata(sessionId);
  rsa.p1(OTP_NONE).p4(0);
  rsa.p1(PASSWORD);
  pjstr(rsa, password);
  rsa.p1(0);
  const rsaBlock = rsaEncrypt(rsa.bytes(), modulus);

  const x = Packet.alloc(1024);
  pjstr(x, username);
  x.p1(0x2);
  x.p2(width).p2(height);
  x.pdata(crypto.getRandomValues(new Uint8Array(24)));
  pjstr(x, "");
  x.p4(0);
  x.p1(0);
  hostPlatformStats(x);
  x.p1(DESKTOP);
  x.p4(0);
  for (const [slot, order] of CRC_ORDER) p4Alt(x, crcs[slot], order);
  const xtea = xteaEncrypt(x.bytes().slice(), seed);

  const body = Packet.alloc(15 + 2 + rsaBlock.length + xtea.length);
  body.p4(revision).p4(1).p4(0).p1(DESKTOP).p1(0).p1(0);
  body.p2(rsaBlock.length).pdata(rsaBlock).pdata(xtea);
  const out = Packet.alloc(3 + body.pos);
  out.p1(GAMELOGIN).p2(body.pos).pdata(body.bytes());
  return out.bytes();
}

function hostPlatformStats(x) {
  x.p1(HOST_PLATFORM_STATS_VERSION);
  x.p1(0).p1(1).p2(0);
  x.p1(0).p1(0).p1(0).p1(0);
  x.p1(0);
  x.p2(0).p1(navigator.hardwareConcurrency ?? 0).p1(0).p2(0).p2(0);
  for (let i = 0; i < 4; i++) pjstr2(x, "");
  x.p1(0).p2(0);
  pjstr2(x, "");
  pjstr2(x, "");
  x.p1(0).p1(0);
  x.p4(0).p4(0).p4(0).p4(0);
  pjstr2(x, "browser");
  pjstr2(x, "");
}

function pjstr(p, s) {
  for (let i = 0; i < s.length; i++) p.p1(s.charCodeAt(i) & 0xff);
  p.p1(0);
}

function pjstr2(p, s) {
  p.p1(0);
  pjstr(p, s);
}

function p4Alt(p, v, order) {
  const b = [v >>> 24, v >>> 16, v >>> 8, v].map((n) => n & 0xff);
  const layout = [[0, 1, 2, 3], [3, 2, 1, 0], [2, 3, 0, 1], [1, 0, 3, 2]][order];
  for (const i of layout) p.p1(b[i]);
}

async function solveSha256(version, difficulty, salt) {
  const base = version.toString(16) + difficulty.toString(16) + salt;
  const encoder = new TextEncoder();
  for (let nonce = 0n; ; nonce++) {
    const hash = new Uint8Array(await crypto.subtle.digest("SHA-256", encoder.encode(base + nonce.toString(16))));
    if (leadingZeroBits(hash) >= difficulty) return nonce;
  }
}

function leadingZeroBits(bytes) {
  let n = 0;
  for (const b of bytes) {
    if (b === 0) {
      n += 8;
      continue;
    }
    return n + Math.clz32(b) - 24;
  }
  return n;
}
