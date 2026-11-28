import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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
 * <pre>java web/relay/WsRelay.java [listen=127.0.0.1:43595] [game=127.0.0.1:43594] [origins=https://site,...]</pre>
 */
public final class WsRelay {
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_HEADER_BYTES = 8192;
    private static final int MAX_FRAME_BYTES = 1 << 20;
    private static final int MAX_CONNECTIONS = 512;
    private static final int OP_CONTINUATION = 0x0;
    private static final int OP_BINARY = 0x2;
    private static final int OP_CLOSE = 0x8;
    private static final int OP_PING = 0x9;
    private static final int OP_PONG = 0xA;

    private final InetSocketAddress listen;
    private final InetSocketAddress game;
    private final Set<String> origins;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "relay");
        t.setDaemon(true);
        return t;
    });
    private final AtomicInteger open = new AtomicInteger();

    WsRelay(InetSocketAddress listen, InetSocketAddress game, Set<String> origins) {
        this.listen = listen;
        this.game = game;
        this.origins = origins;
    }

    public static void main(String[] args) throws IOException {
        Map<String, String> opts = new HashMap<>(Map.of("listen", "127.0.0.1:43595", "game", "127.0.0.1:43594", "origins", ""));
        for (String arg : args) {
            int eq = arg.indexOf('=');
            if (eq > 0) {
                opts.put(arg.substring(0, eq), arg.substring(eq + 1));
            }
        }
        Set<String> origins = opts.get("origins").isEmpty() ? Set.of() : Set.of(opts.get("origins").split(","));
        new WsRelay(address(opts.get("listen")), address(opts.get("game")), origins).serve();
    }

    private static InetSocketAddress address(String hostPort) {
        int colon = hostPort.lastIndexOf(':');
        return new InetSocketAddress(hostPort.substring(0, colon), Integer.parseInt(hostPort.substring(colon + 1)));
    }

    void serve() throws IOException {
        try (ServerSocket server = new ServerSocket()) {
            server.bind(listen);
            System.out.println("relay " + listen + " -> " + game + (origins.isEmpty() ? " (any origin)" : " origins " + origins));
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
            InputStream in = browser.getInputStream();
            OutputStream out = browser.getOutputStream();
            Map<String, String> headers = readHandshake(in);
            String key = headers.get("sec-websocket-key");
            String origin = headers.get("origin");
            if (key == null || !"websocket".equalsIgnoreCase(headers.get("upgrade"))) {
                out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }
            if (!origins.isEmpty() && (origin == null || !origins.contains(origin))) {
                out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }
            try (Socket server = new Socket()) {
                server.setTcpNoDelay(true);
                server.connect(game, 5000);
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

    private static void writeFrame(OutputStream out, int opcode, byte[] data, int len) throws IOException {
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

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) {
            throw new EOFException();
        }
        return b;
    }
}
