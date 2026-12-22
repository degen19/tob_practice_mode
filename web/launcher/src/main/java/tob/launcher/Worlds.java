package tob.launcher;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToLongFunction;
import java.util.regex.Pattern;

/** The server's worlds, as the launcher hands them to the client: its world list, RuneLite's, and the one to start on. */
public final class Worlds {
    private static final int FLAG_MEMBERS = 1;
    private static final int PING_TIMEOUT_MS = 1500;
    private static final long UNREACHABLE = Long.MAX_VALUE;
    private static final String BETWEEN_WORLDS = "\n";
    private static final String BETWEEN_FIELDS = "\t";

    private Worlds() {}

    /** One line a world for agent.properties. */
    static String write(List<ServerConfig.World> worlds) {
        List<String> lines = new ArrayList<>();
        for (ServerConfig.World w : worlds) {
            lines.add(String.join(BETWEEN_FIELDS, Integer.toString(w.id), w.host, Integer.toString(w.location), w.activity));
        }
        return String.join(BETWEEN_WORLDS, lines);
    }

    static List<ServerConfig.World> read(String written) {
        List<ServerConfig.World> worlds = new ArrayList<>();
        for (String line : written.split(BETWEEN_WORLDS)) {
            String[] fields = line.split(Pattern.quote(BETWEEN_FIELDS), 4);
            ServerConfig.World w = new ServerConfig.World();
            w.id = Integer.parseInt(fields[0]);
            w.host = fields[1];
            w.location = Integer.parseInt(fields[2]);
            w.activity = fields[3];
            worlds.add(w);
        }
        return worlds;
    }

    /** The world that answers quickest; the first when none does. */
    static ServerConfig.World nearest(List<ServerConfig.World> worlds, ToLongFunction<ServerConfig.World> ping) {
        if (worlds.size() == 1) {
            return worlds.get(0);
        }
        ServerConfig.World best = worlds.get(0);
        long bestPing = UNREACHABLE;
        for (ServerConfig.World w : worlds) {
            long took = ping.applyAsLong(w);
            if (took < bestPing) {
                best = w;
                bestPing = took;
            }
        }
        return best;
    }

    /** How long the world's game port takes to answer a connection, in nanoseconds. */
    static long ping(ServerConfig.World world) {
        InetSocketAddress address = new InetSocketAddress(world.host, Launcher.GAME_PORT);
        try (Socket socket = new Socket()) {
            long started = System.nanoTime();
            socket.connect(address, PING_TIMEOUT_MS);
            return System.nanoTime() - started;
        } catch (IOException | RuntimeException e) {
            return UNREACHABLE;
        }
    }

    /** What every world's host ends with, for the client's own host check: the host itself when there's one world. */
    static String sharedHostEnding(List<ServerConfig.World> worlds) {
        String ending = worlds.get(0).host;
        for (ServerConfig.World w : worlds) {
            while (!w.host.endsWith(ending)) {
                int dot = ending.indexOf('.', 1);
                if (dot < 0) {
                    throw new IllegalArgumentException("server.json: the worlds' hosts share no domain");
                }
                ending = ending.substring(dot);
            }
        }
        if (ending.startsWith(".") && ending.indexOf('.', 1) < 0) {
            throw new IllegalArgumentException("server.json: the worlds' hosts share no domain");
        }
        return ending;
    }

    /** The client's world list: u32 length, u16 count, then each world. */
    static byte[] clientList(List<ServerConfig.World> worlds) {
        ByteArrayOutputStream list = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(list);
        try {
            out.writeShort(worlds.size());
            for (ServerConfig.World w : worlds) {
                out.writeShort(w.id);
                out.writeInt(FLAG_MEMBERS);
                out.write(w.host.getBytes(StandardCharsets.ISO_8859_1));
                out.writeByte(0);
                out.write(w.activity.getBytes(StandardCharsets.ISO_8859_1));
                out.writeByte(0);
                out.writeByte(w.location);
                out.writeShort(0);
            }
            ByteArrayOutputStream framed = new ByteArrayOutputStream();
            new DataOutputStream(framed).writeInt(list.size());
            framed.write(list.toByteArray());
            return framed.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The list RuneLite's own plugins (World Hopper) ask its API for. */
    static String runeLiteList(List<ServerConfig.World> worlds) {
        StringBuilder json = new StringBuilder("{\"worlds\":[");
        for (int i = 0; i < worlds.size(); i++) {
            ServerConfig.World w = worlds.get(i);
            json.append(i == 0 ? "" : ",").append("{\"id\":").append(w.id).append(",\"types\":[\"MEMBERS\"],\"address\":\"").append(escape(w.host))
                .append("\",\"activity\":\"").append(escape(w.activity)).append("\",\"location\":").append(w.location).append(",\"players\":0}");
        }
        return json.append("]}").toString();
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
