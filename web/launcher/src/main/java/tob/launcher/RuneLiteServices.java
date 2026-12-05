package tob.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Keeps our world off RuneLite's own servers. RuneLite reads its server addresses from runelite.properties inside the
 * client jar; the launcher puts a copy first on the classpath with three of them changed:
 * <ul>
 *   <li>{@code runelite.ws}: the Party plugin's socket, to our own party hub (server.json {@code runelite.party}), or to
 *       nowhere when the site names none.</li>
 *   <li>{@code runelite.api.base} and {@code runelite.session}: everything else that reports to RuneLite (Crowdsourcing,
 *       loot and XP tracking, chat lookups, the RuneLite account login), to the agent's loopback server, which
 *       answers and keeps nothing.</li>
 * </ul>
 * The Plugin Hub, static files and RuneLite's own config are left alone, so Hub plugins still install.
 */
public final class RuneLiteServices {
    static final String PROPERTIES = "net/runelite/client/runelite.properties";
    static final String STUB = "/runelite-stub";

    private RuneLiteServices() {}

    static Properties override(Properties original, int loopbackPort, String party) {
        Properties p = new Properties();
        p.putAll(original);
        String stub = "http://127.0.0.1:" + loopbackPort + STUB;
        p.setProperty("runelite.api.base", stub + "/api");
        p.setProperty("runelite.session", stub + "/session");
        p.setProperty("runelite.ws", party != null && !party.isBlank() ? party : stub + "/ws2");
        return p;
    }

    /** Writes the changed runelite.properties under [dir] (cleared first) and returns [dir], for the front of the classpath. */
    static Path write(List<Path> classpath, Path dir, int loopbackPort, String party) throws IOException {
        Properties original = null;
        for (Path jar : classpath) {
            try (JarFile file = new JarFile(jar.toFile())) {
                JarEntry entry = file.getJarEntry(PROPERTIES);
                if (entry == null) {
                    continue;
                }
                original = new Properties();
                try (InputStream in = file.getInputStream(entry)) {
                    original.load(in);
                }
                break;
            }
        }
        if (original == null) {
            throw new IOException("RuneLite's runelite.properties wasn't in the client jars");
        }
        Path file = dir.resolve(PROPERTIES);
        Files.createDirectories(file.getParent());
        try (Writer out = Files.newBufferedWriter(file)) {
            override(original, loopbackPort, party).store(out, "written by the ToB Practice launcher");
        }
        return dir;
    }
}
