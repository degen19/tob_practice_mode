import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Carries the browser client's WebSocket bytes to the game port unchanged: the browser speaks the
 * same JS5 and game protocol as RuneLite, so the server sees one more ordinary connection.
 *
 * <pre>java web/relay/WsRelay.java origins=https://site,... [listen=127.0.0.1:43595] [game=127.0.0.1:43594]
 *     [proxy=v1] [client-ip-header=CF-Connecting-IP]</pre>
 *
 * <ul>
 *   <li>{@code origins}: the pages allowed to connect; required.</li>
 *   <li>{@code proxy=v1}: opens each game connection with a PROXY protocol v1 line carrying the
 *       player's address, so the server's per-IP limits and logs see the player and not the relay
 *       (the server must accept it: rsprot's HAProxy mode AUTO).</li>
 *   <li>{@code client-ip-header}: behind a reverse proxy or tunnel, the header it puts the
 *       player's address in. Only set it when nothing but that proxy can reach the relay.</li>
 * </ul>
 */
public final class WsRelay {
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final String SOLO_PATH = "/solo";
    private static final int MAX_HEADER_BYTES = 8192;
    private static final int MAX_FRAME_BYTES = 1 << 20;
    private static final int MAX_CONNECTIONS = 512;
    private static final int HANDSHAKE_TIMEOUT_MS = 10_000;
    private static final int OP_CONTINUATION = 0x0;
    private static final int OP_BINARY = 0x2;
    private static final int OP_CLOSE = 0x8;
    private static final int OP_PING = 0x9;
    private static final int OP_PONG = 0xA;

    private final InetSocketAddress listen;
    private final InetSocketAddress game;
    private final Set<String> origins;
    private final boolean proxyV1;
    private final String clientIpHeader;

    /** Where sockets under [SOLO_PATH] go (host:port), or null: refused as any other. */
    private final String solo;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "relay");
        t.setDaemon(true);
        return t;
    });
    private final AtomicInteger open = new AtomicInteger();
    private final PartyHub party = new PartyHub();

    WsRelay(InetSocketAddress listen, InetSocketAddress game, Set<String> origins, boolean proxyV1, String clientIpHeader, String solo) {
        this.listen = listen;
        this.game = game;
        this.origins = origins;
        this.proxyV1 = proxyV1;
        this.clientIpHeader = clientIpHeader;
        this.solo = solo;
    }

    public static void main(String[] args) throws IOException {
        Map<String, String> opts = new HashMap<>(Map.of("listen", "127.0.0.1:43595", "game", "127.0.0.1:43594", "origins", "",
            "proxy", "off", "client-ip-header", "", "solo", ""));
        for (String arg : args) {
            int eq = arg.indexOf('=');
            if (eq > 0) {
                opts.put(arg.substring(0, eq), arg.substring(eq + 1));
            }
        }
        if (opts.get("origins").isEmpty()) {
            System.err.println("relay: origins= is required (the pages allowed to connect, e.g. origins=https://example.com)");
            System.exit(2);
        }
        String proxy = opts.get("proxy");
        if (!proxy.equals("off") && !proxy.equals("v1")) {
            System.err.println("relay: proxy= is v1 or off");
            System.exit(2);
        }
        Set<String> origins = Set.of(opts.get("origins").split(","));
        String header = opts.get("client-ip-header").toLowerCase(Locale.ROOT);
        new WsRelay(address(opts.get("listen")), address(opts.get("game")), origins, proxy.equals("v1"), header,
            opts.get("solo").isEmpty() ? null : opts.get("solo")).serve();
    }

    private static InetSocketAddress address(String hostPort) {
        int colon = hostPort.lastIndexOf(':');
        return new InetSocketAddress(hostPort.substring(0, colon), Integer.parseInt(hostPort.substring(colon + 1)));
    }

    void serve() throws IOException {
        try (ServerSocket server = new ServerSocket()) {
            server.bind(listen);
            System.out.println("relay " + listen + " -> " + game + " origins " + origins + (proxyV1 ? ", PROXY v1" : "")
                + (clientIpHeader.isEmpty() ? "" : ", player address from " + clientIpHeader));
            while (true) {
                Socket browser = server.accept();
                if (open.get() >= MAX_CONNECTIONS) {
                    browser.close();
                    continue;
                }
                pool.execute(() -> handle(browser));
            }
        }
    }

    private void handle(Socket browser) {
        open.incrementAndGet();
        try (browser) {
            browser.setTcpNoDelay(true);
            browser.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            InputStream in = browser.getInputStream();
            OutputStream out = browser.getOutputStream();
            Map<String, String> headers = readHandshake(in);
            String key = headers.get("sec-websocket-key");
            String origin = headers.get("origin");
            if (key == null || !"websocket".equalsIgnoreCase(headers.get("upgrade"))) {
                out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }
            // RuneLite's party socket, pointed here by the launcher instead of RuneLite's own server (no Origin: it isn't a page)
            if (headers.get(":path").startsWith(PartyHub.PATH)) {
                browser.setSoTimeout(0);
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept(key) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.flush();
                party.serve(headers.get(":path"), in, out);
                return;
            }
            if (solo != null && headers.get(":path").startsWith(SOLO_PATH)) {
                passOn(browser, in, out, headers);
                return;
            }
            if (origin == null || !origins.contains(origin)) {
                out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }
            InetAddress player = playerAddress(browser, headers);
            if (player == null) {
                out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }
            try (Socket server = new Socket()) {
                server.setTcpNoDelay(true);
                server.connect(game, 5000);
                if (proxyV1) {
                    server.getOutputStream().write(proxyLine(player, browser.getPort(), game).getBytes(StandardCharsets.US_ASCII));
                }
                browser.setSoTimeout(0);
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept(key) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.flush();
                Object writeLock = new Object();
                pool.execute(() -> pumpToBrowser(server, out, writeLock, browser));
                pumpToServer(in, server.getOutputStream(), out, writeLock);
            }
        } catch (IOException ignored) {
            // Either side went away; both sockets close with the try blocks.
        } finally {
            open.decrementAndGet();
        }
    }

    /** The browser-only version's party relay (web/solo) runs beside this one: its sockets go to it as they came. */
    private void passOn(Socket browser, InputStream in, OutputStream out, Map<String, String> headers) throws IOException {
        try (Socket party = new Socket()) {
            party.setTcpNoDelay(true);
            party.connect(address(solo), 5000);
            StringBuilder request = new StringBuilder("GET " + headers.get(":path") + " HTTP/1.1\r\nHost: party\r\n");
            for (String name : new String[] { "upgrade", "connection", "origin", "sec-websocket-key", "sec-websocket-version" }) {
                if (headers.containsKey(name)) request.append(name).append(": ").append(headers.get(name)).append("\r\n");
            }
            OutputStream toParty = party.getOutputStream();
            toParty.write(request.append("\r\n").toString().getBytes(StandardCharsets.UTF_8));
            browser.setSoTimeout(0);
            pool.execute(() -> {
                try (browser) {
                    party.getInputStream().transferTo(out);
                } catch (IOException ignored) {
                    // the other side went away
                }
            });
            in.transferTo(toParty);
        }
    }

    private InetAddress playerAddress(Socket browser, Map<String, String> headers) {
        if (clientIpHeader.isEmpty()) {
            return browser.getInetAddress();
        }
        String value = headers.get(clientIpHeader);
        if (value == null) {
            return null;
        }
        String first = value.split(",")[0].trim();
        return literalAddress(first);
    }

    /** An IPv4 or IPv6 literal, never a name to look up. */
    static InetAddress literalAddress(String text) {
        boolean v4 = text.matches("\\d{1,3}(\\.\\d{1,3}){3}");
        boolean v6 = text.contains(":") && text.matches("[0-9A-Fa-f:.]+");
        if (!v4 && !v6) {
            return null;
        }
        try {
            return InetAddress.getByName(text);
        } catch (IOException e) {
            return null;
        }
    }

    /** The PROXY protocol v1 header (haproxy's proxy-protocol.txt, section 2.1). */
    static String proxyLine(InetAddress player, int playerPort, InetSocketAddress game) {
        InetAddress to = game.getAddress();
        boolean v4 = player instanceof Inet4Address && to instanceof Inet4Address;
        String family = v4 ? "TCP4" : "TCP6";
        String from = v4 ? player.getHostAddress() : v6(player);
        String dest = v4 ? to.getHostAddress() : v6(to);
        return "PROXY " + family + " " + from + " " + dest + " " + playerPort + " " + game.getPort() + "\r\n";
    }

    private static String v6(InetAddress address) {
        if (address instanceof Inet6Address) {
            return address.getHostAddress().replaceAll("%.*$", "");
        }
        return "::ffff:" + address.getHostAddress();
    }

    private static Map<String, String> readHandshake(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int last4 = 0;
        while (last4 != 0x0D0A0D0A) {
            int b = in.read();
            if (b < 0) {
                throw new EOFException();
            }
            buf.write(b);
            if (buf.size() > MAX_HEADER_BYTES) {
                throw new IOException("handshake too large");
            }
            last4 = (last4 << 8) | b;
        }
        String[] lines = buf.toString(StandardCharsets.ISO_8859_1).split("\r\n");
        if (lines.length == 0 || !lines[0].startsWith("GET ")) {
            throw new IOException("not a GET");
        }
        Map<String, String> headers = new HashMap<>();
        String[] request = lines[0].split(" ");
        headers.put(":path", request.length > 1 ? request[1] : "/");
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) {
                headers.put(lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT), lines[i].substring(colon + 1).trim());
            }
        }
        return headers;
    }

    static String accept(String key) {
        try {
            byte[] sha = MessageDigest.getInstance("SHA-1").digest((key + GUID).getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(sha);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void pumpToServer(InputStream ws, OutputStream server, OutputStream browserOut, Object writeLock) throws IOException {
        while (true) {
            int b0 = readByte(ws);
            int b1 = readByte(ws);
            int opcode = b0 & 0x0F;
            if ((b1 & 0x80) == 0) {
                throw new IOException("client frames must be masked");
            }
            long len = b1 & 0x7F;
            if (len == 126) {
                len = (readByte(ws) << 8) | readByte(ws);
            } else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) {
                    len = (len << 8) | readByte(ws);
                }
            }
            if (len > MAX_FRAME_BYTES) {
                throw new IOException("frame too large");
            }
            byte[] mask = ws.readNBytes(4);
            byte[] payload = ws.readNBytes((int) len);
            if (mask.length != 4 || payload.length != len) {
                throw new EOFException();
            }
            for (int i = 0; i < payload.length; i++) {
                payload[i] ^= mask[i & 3];
            }
            switch (opcode) {
                case OP_BINARY:
                case OP_CONTINUATION:
                    server.write(payload);
                    server.flush();
                    break;
                case OP_PING:
                    synchronized (writeLock) {
                        writeFrame(browserOut, OP_PONG, payload, payload.length);
                    }
                    break;
                case OP_CLOSE:
                    synchronized (writeLock) {
                        writeFrame(browserOut, OP_CLOSE, new byte[0], 0);
                    }
                    return;
                default:
                    break;
            }
        }
    }

    private static void pumpToBrowser(Socket server, OutputStream browserOut, Object writeLock, Socket browser) {
        byte[] buf = new byte[32 * 1024];
        try (browser) {
            InputStream in = server.getInputStream();
            int n;
            while ((n = in.read(buf)) > 0) {
                synchronized (writeLock) {
                    writeFrame(browserOut, OP_BINARY, buf, n);
                }
            }
        } catch (IOException ignored) {
            // The server closed the game connection; closing the browser socket ends the other pump.
        }
    }

    static void writeFrame(OutputStream out, int opcode, byte[] data, int len) throws IOException {
        out.write(0x80 | opcode);
        if (len < 126) {
            out.write(len);
        } else if (len < 65536) {
            out.write(126);
            out.write(len >>> 8);
            out.write(len & 0xFF);
        } else {
            out.write(127);
            for (int i = 7; i >= 0; i--) {
                out.write((int) ((long) len >>> (8 * i)) & 0xFF);
            }
        }
        out.write(data, 0, len);
        out.flush();
    }

    static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) {
            throw new EOFException();
        }
        return b;
    }
}

/**
 * RuneLite's Party server, for the launcher's players: the same protobuf messages RuneLite's own ws2 endpoint speaks
 * (net.runelite.client.party.Party), so the Party plugin works unchanged while nothing about our world reaches
 * RuneLite. C2S: 1 Join{1 partyId, 2 memberId}, 2 Part{}, 3 Data{1 data, 2 type}. S2C: 1 UserJoin{1 partyId,
 * 2 memberId}, 2 UserPart{1 partyId, 2 memberId}, 3 PartyData{1 partyId, 2 memberId, 3 data, 4 type}. Every message
 * goes to the whole party, the sender included, as RuneLite's server does.
 */
final class PartyHub {
    static final String PATH = "/ws2";
    private static final int MAX_MESSAGE = 1 << 16;
    private static final int MAX_MEMBERS = 64;

    private final java.util.Map<Long, java.util.Map<Long, Member>> parties = new java.util.HashMap<>();

    static final class Member {
        final OutputStream out;
        long partyId;
        long memberId;

        Member(OutputStream out) {
            this.out = out;
        }

        void send(byte[] msg) {
            synchronized (out) {
                try {
                    WsRelay.writeFrame(out, 0x2, msg, msg.length);
                } catch (IOException ignored) {
                    // that member is going; its own loop cleans it up
                }
            }
        }
    }

    void serve(String path, InputStream in, OutputStream out) throws IOException {
        Member me = new Member(out);
        long qParty = query(path, "partyId");
        long qMember = query(path, "memberId");
        try {
            if (qParty != 0 && qMember != 0) {
                join(me, qParty, qMember);
            }
            while (true) {
                int b0 = WsRelay.readByte(in);
                int b1 = WsRelay.readByte(in);
                int opcode = b0 & 0x0F;
                long len = b1 & 0x7F;
                if (len == 126) {
                    len = (WsRelay.readByte(in) << 8) | WsRelay.readByte(in);
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) {
                        len = (len << 8) | WsRelay.readByte(in);
                    }
                }
                if (len > MAX_MESSAGE || (b1 & 0x80) == 0) {
                    return;
                }
                byte[] mask = in.readNBytes(4);
                byte[] payload = in.readNBytes((int) len);
                if (mask.length != 4 || payload.length != len) {
                    return;
                }
                for (int i = 0; i < payload.length; i++) {
                    payload[i] ^= mask[i & 3];
                }
                if (opcode == 0x8) {
                    synchronized (out) {
                        WsRelay.writeFrame(out, 0x8, new byte[0], 0);
                    }
                    return;
                }
                if (opcode == 0x9) {
                    synchronized (out) {
                        WsRelay.writeFrame(out, 0xA, payload, payload.length);
                    }
                    continue;
                }
                if (opcode == 0x2) {
                    try {
                        handle(me, payload);
                    } catch (RuntimeException e) {
                        return;
                    }
                }
            }
        } finally {
            leave(me);
        }
    }

    private void handle(Member me, byte[] msg) {
        Proto.Reader r = new Proto.Reader(msg);
        while (r.more()) {
            int tag = r.tag();
            int field = tag >>> 3;
            if (field == 1 && (tag & 7) == 2) {
                Proto.Reader join = new Proto.Reader(r.bytes());
                long partyId = 0, memberId = 0;
                while (join.more()) {
                    int t = join.tag();
                    if (t >>> 3 == 1) partyId = join.varint();
                    else if (t >>> 3 == 2) memberId = join.varint();
                    else join.skip(t);
                }
                join(me, partyId, memberId);
            } else if (field == 2 && (tag & 7) == 2) {
                r.bytes();
                leave(me);
            } else if (field == 3 && (tag & 7) == 2) {
                Proto.Reader data = new Proto.Reader(r.bytes());
                byte[] body = new byte[0];
                byte[] type = new byte[0];
                while (data.more()) {
                    int t = data.tag();
                    if (t >>> 3 == 1) body = data.bytes();
                    else if (t >>> 3 == 2) type = data.bytes();
                    else data.skip(t);
                }
                if (me.partyId != 0) {
                    byte[] inner = new Proto.Writer().varint(1, me.partyId).varint(2, me.memberId).bytes(3, body).bytes(4, type).done();
                    broadcast(me.partyId, new Proto.Writer().bytes(3, inner).done());
                }
            } else {
                r.skip(tag);
            }
        }
    }

    private void join(Member me, long partyId, long memberId) {
        leave(me);
        if (partyId == 0 || memberId == 0) {
            return;
        }
        java.util.List<Long> others;
        synchronized (parties) {
            java.util.Map<Long, Member> party = parties.computeIfAbsent(partyId, k -> new java.util.LinkedHashMap<>());
            if (party.size() >= MAX_MEMBERS) {
                return;
            }
            others = new java.util.ArrayList<>(party.keySet());
            me.partyId = partyId;
            me.memberId = memberId;
            party.put(memberId, me);
        }
        for (long other : others) {
            me.send(userEvent(1, partyId, other));
        }
        broadcast(partyId, userEvent(1, partyId, memberId));
    }

    private void leave(Member me) {
        long partyId = me.partyId;
        long memberId = me.memberId;
        if (partyId == 0) {
            return;
        }
        synchronized (parties) {
            java.util.Map<Long, Member> party = parties.get(partyId);
            if (party == null || party.get(memberId) != me) {
                me.partyId = 0;
                return;
            }
            party.remove(memberId);
            if (party.isEmpty()) {
                parties.remove(partyId);
            }
            me.partyId = 0;
        }
        broadcast(partyId, userEvent(2, partyId, memberId));
    }

    private static byte[] userEvent(int field, long partyId, long memberId) {
        return new Proto.Writer().bytes(field, new Proto.Writer().varint(1, partyId).varint(2, memberId).done()).done();
    }

    private void broadcast(long partyId, byte[] msg) {
        java.util.List<Member> members;
        synchronized (parties) {
            java.util.Map<Long, Member> party = parties.get(partyId);
            if (party == null) {
                return;
            }
            members = new java.util.ArrayList<>(party.values());
        }
        for (Member m : members) {
            m.send(msg);
        }
    }

    static long query(String path, String name) {
        int q = path.indexOf('?');
        if (q < 0) {
            return 0;
        }
        for (String part : path.substring(q + 1).split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(name)) {
                try {
                    return Long.parseLong(part.substring(eq + 1));
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 0;
    }
}

/** Just enough protobuf for the party messages: varints and length-delimited fields. */
final class Proto {
    static final class Reader {
        private final byte[] b;
        private int i;

        Reader(byte[] b) {
            this.b = b;
        }

        boolean more() {
            return i < b.length;
        }

        long varint() {
            long v = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (i >= b.length) throw new IllegalArgumentException("truncated");
                int x = b[i++] & 0xFF;
                v |= (long) (x & 0x7F) << shift;
                if ((x & 0x80) == 0) return v;
            }
            throw new IllegalArgumentException("varint too long");
        }

        int tag() {
            return (int) varint();
        }

        byte[] bytes() {
            int len = (int) varint();
            if (len < 0 || i + len > b.length) throw new IllegalArgumentException("truncated");
            byte[] out = java.util.Arrays.copyOfRange(b, i, i + len);
            i += len;
            return out;
        }

        void skip(int tag) {
            switch (tag & 7) {
                case 0 -> varint();
                case 1 -> i += 8;
                case 2 -> bytes();
                case 5 -> i += 4;
                default -> throw new IllegalArgumentException("wire type " + (tag & 7));
            }
        }
    }

    static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        private void raw(long v) {
            while ((v & ~0x7FL) != 0) {
                out.write((int) ((v & 0x7F) | 0x80));
                v >>>= 7;
            }
            out.write((int) v);
        }

        Writer varint(int field, long v) {
            if (v != 0) {
                raw((long) field << 3);
                raw(v);
            }
            return this;
        }

        Writer bytes(int field, byte[] v) {
            raw(((long) field << 3) | 2);
            raw(v.length);
            out.write(v, 0, v.length);
            return this;
        }

        byte[] done() {
            return out.toByteArray();
        }
    }
}

