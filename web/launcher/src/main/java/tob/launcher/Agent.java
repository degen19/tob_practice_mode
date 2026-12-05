package tob.launcher;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** Runs inside the RuneLite JVM: serves the jav_config on loopback and patches classes as they load. */
public final class Agent {
    public static final String HOST = "host";
    public static final String MODULUS = "modulus";
    public static final String REVISION = "revision";
    public static final String NAME = "name";
    public static final String JAV_CONFIG_PORT = "javConfigPort";
    public static final String WORLD = "world";

    private static final int WORLD_FLAG_MEMBERS = 1;

    private static final byte[] INVALID_HOST = "invalidhost".getBytes(StandardCharsets.UTF_8);
    private static final byte[] BIG_INTEGER = "java/math/BigInteger".getBytes(StandardCharsets.UTF_8);
    private static final byte[] OVERLAY_MISMATCH = "Mismatch in overlaid cache archive hash".getBytes(StandardCharsets.UTF_8);

    private Agent() {}

    public static void premain(String args, Instrumentation instrumentation) throws IOException {
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(Path.of(args))) {
            props.load(reader);
        }
        Patches patches = new Patches(props.getProperty(HOST), props.getProperty(MODULUS));
        NetworkShield.install();
        serveJavConfig(props);
        instrumentation.addTransformer(new Transformer(patches));
    }

    private static void serveJavConfig(Properties props) throws IOException {
        int port = Integer.parseInt(props.getProperty(JAV_CONFIG_PORT));
        String name = props.getProperty(NAME);
        String host = props.getProperty(HOST);
        int world = Integer.parseInt(props.getProperty(WORLD));
        byte[] config = javConfig(name, host, props.getProperty(REVISION), world,
            "http://127.0.0.1:" + port + "/worldlist.ws").getBytes(StandardCharsets.ISO_8859_1);
        byte[] worlds = worldList(world, host, name);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        server.createContext("/jav_config.ws", exchange -> respond(exchange, config));
        server.createContext("/worldlist.ws", exchange -> respond(exchange, worlds));
        // RuneLite's own services, sent here by RuneLiteServices: answered, nothing kept, nothing passed on
        server.createContext(RuneLiteServices.STUB, Agent::stub);
        server.setExecutor(null);
        server.start();
    }

    private static void stub(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
        if (exchange.getRequestURI().getPath().endsWith("/item/prices.js")) {
            try {
                respond(exchange, NetworkShield.prices());
                return;
            } catch (IOException | RuntimeException e) {
                System.err.println("[tob-launcher] item prices unavailable: " + e.getMessage());
            }
        }
        boolean get = "GET".equalsIgnoreCase(exchange.getRequestMethod());
        exchange.sendResponseHeaders(get ? 404 : 204, -1);
        exchange.close();
    }

    private static void respond(HttpExchange exchange, byte[] body) throws IOException {
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    public static String javConfig(String name, String host, String revision, int world, String worldList)
        throws IOException {
        try (InputStream in = Agent.class.getResourceAsStream("jav_config.ws")) {
            String template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return template.replace("${name}", name).replace("${host}", host).replace("${revision}", revision)
                .replace("${world}", Integer.toString(world)).replace("${worldList}", worldList);
        }
    }

    /** The client's world list with one world, this server: u32 length, u16 count, then the world. */
    public static byte[] worldList(int world, String host, String activity) {
        ByteArrayOutputStream entry = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(entry);
        try {
            out.writeShort(1);
            out.writeShort(world);
            out.writeInt(WORLD_FLAG_MEMBERS);
            out.write(host.getBytes(StandardCharsets.ISO_8859_1));
            out.writeByte(0);
            out.write(activity.getBytes(StandardCharsets.ISO_8859_1));
            out.writeByte(0);
            out.writeByte(0);
            out.writeShort(0);
            byte[] body = entry.toByteArray();
            ByteArrayOutputStream framed = new ByteArrayOutputStream();
            new DataOutputStream(framed).writeInt(body.length);
            framed.write(body);
            return framed.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean isCandidate(String className, byte[] bytes) {
        return Patches.CLIENT_LOADER.equals(className) || Patches.SESSION_STORE.equals(className) || Patches.DEFAULT_WORLD.equals(className) || contains(bytes, INVALID_HOST) || contains(bytes, BIG_INTEGER)
            || contains(bytes, OVERLAY_MISMATCH);
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private record Transformer(Patches patches) implements ClassFileTransformer {
        @Override
        public byte[] transform(ClassLoader loader, String className, Class<?> redefined,
                                ProtectionDomain domain, byte[] bytes) {
            if (className == null || !isCandidate(className, bytes)) {
                return null;
            }
            try {
                List<Patches.Hit> hits = new ArrayList<>();
                byte[] patched = patches.transform(bytes, hits);
                for (Patches.Hit hit : hits) {
                    System.out.println("[tob-launcher] patched " + hit.kind() + " in " + hit.owner() + "." + hit.method());
                }
                return patched;
            } catch (RuntimeException e) {
                System.err.println("[tob-launcher] could not patch " + className + ": " + e);
                return null;
            }
        }
    }
}
