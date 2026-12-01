package org.rsmod.hotfix;

import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Swaps changed classes into the running server without a restart (deploy/uk/release.sh hotfix).
 *
 * <p>The agent's argument is its state folder. A hotfix arrives as {@code incoming/<name>.jar} plus an empty
 * {@code incoming/<name>.go}: classes the server already has are redefined in place (structural changes need the
 * JetBrains Runtime's {@code -XX:+AllowEnhancedClassRedefinition}), new ones are put on the classpath, and the
 * outcome is written to {@code incoming/<name>.result}. Applied jars move to {@code applied/} and are put back at
 * every start of the same server.jar, so a container restart keeps them; a new server.jar starts clean.
 */
public final class HotfixAgent {
    private static final Map<String, byte[]> REPLACED = new ConcurrentHashMap<>();
    private static Instrumentation inst;
    private static Path applied;
    private static Path incoming;

    private HotfixAgent() {}

    public static void premain(String args, Instrumentation instrumentation) throws IOException {
        inst = instrumentation;
        Path state = Path.of(args == null || args.isBlank() ? "hotfix" : args);
        applied = state.resolve("applied");
        incoming = state.resolve("incoming");
        Files.createDirectories(applied);
        Files.createDirectories(incoming);
        startClean(state);
        for (Path jar : appliedJars()) {
            REPLACED.putAll(classesIn(jar));
            inst.appendToSystemClassLoaderSearch(new JarFile(jar.toFile()));
        }
        if (!REPLACED.isEmpty()) log("putting back " + REPLACED.size() + " hotfixed classes");
        inst.addTransformer(new Replacer());
        Thread watcher = new Thread(HotfixAgent::watch, "hotfix-agent");
        watcher.setDaemon(true);
        watcher.start();
    }

    private static void startClean(Path state) throws IOException {
        String jar = System.getProperty("hotfix.base", "server.jar");
        Path base = Path.of(jar);
        if (!Files.exists(base)) return;
        String sum = sha256(Files.readAllBytes(base));
        Path marker = state.resolve("base.sha256");
        String last = Files.exists(marker) ? Files.readString(marker).trim() : "";
        if (sum.equals(last)) return;
        for (Path old : appliedJars()) Files.delete(old);
        Files.writeString(marker, sum + "\n");
    }

    private static void watch() {
        for (;;) {
            try {
                try (DirectoryStream<Path> gos = Files.newDirectoryStream(incoming, "*.go")) {
                    for (Path go : gos) apply(go);
                }
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                log("watch failed: " + t);
            }
        }
    }

    private static void apply(Path go) throws IOException {
        String name = go.getFileName().toString().replaceFirst("\\.go$", "");
        Path jar = incoming.resolve(name + ".jar");
        Path result = incoming.resolve(name + ".result");
        Files.delete(go);
        String outcome;
        try {
            outcome = redefine(jar);
            Files.move(jar, applied.resolve(String.format("%d-%s.jar", System.currentTimeMillis(), name)), StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable t) {
            outcome = "error: " + t;
        }
        log(name + ": " + outcome);
        Files.writeString(result, outcome + "\n", StandardCharsets.UTF_8);
    }

    private static String redefine(Path jar) throws Exception {
        Map<String, byte[]> classes = classesIn(jar);
        if (classes.isEmpty()) throw new IllegalArgumentException("no classes in " + jar.getFileName());
        ClassLoader loader = ClassLoader.getSystemClassLoader();
        List<String> added = new ArrayList<>();
        Map<String, Class<?>> existing = new LinkedHashMap<>();
        for (String name : classes.keySet()) {
            try {
                existing.put(name, Class.forName(name, false, loader));
            } catch (ClassNotFoundException | LinkageError e) {
                added.add(name);
            }
        }
        if (!added.isEmpty()) inst.appendToSystemClassLoaderSearch(new JarFile(jar.toFile()));
        List<ClassDefinition> defs = new ArrayList<>();
        for (Map.Entry<String, Class<?>> e : existing.entrySet()) defs.add(new ClassDefinition(e.getValue(), classes.get(e.getKey())));
        Map<String, byte[]> before = new LinkedHashMap<>();
        for (String name : existing.keySet()) before.put(name, REPLACED.get(name));
        REPLACED.putAll(classes);
        try {
            inst.redefineClasses(defs.toArray(new ClassDefinition[0]));
        } catch (Throwable t) {
            for (Map.Entry<String, byte[]> e : before.entrySet()) {
                if (e.getValue() == null) REPLACED.remove(e.getKey());
                else REPLACED.put(e.getKey(), e.getValue());
            }
            throw t;
        }
        return "ok: " + defs.size() + " redefined, " + added.size() + " new" + (added.isEmpty() ? "" : " " + new TreeSet<>(added));
    }

    private static List<Path> appliedJars() throws IOException {
        List<Path> jars = new ArrayList<>();
        try (DirectoryStream<Path> s = Files.newDirectoryStream(applied, "*.jar")) {
            for (Path p : s) jars.add(p);
        }
        jars.sort(null);
        return jars;
    }

    private static Map<String, byte[]> classesIn(Path jar) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            for (JarEntry entry : java.util.Collections.list(file.entries())) {
                String n = entry.getName();
                if (!n.endsWith(".class") || n.startsWith("META-INF/")) continue;
                try (InputStream in = file.getInputStream(entry)) {
                    out.put(n.substring(0, n.length() - ".class".length()).replace('/', '.'), in.readAllBytes());
                }
            }
        }
        return out;
    }

    private static String sha256(byte[] bytes) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static void log(String text) {
        System.out.println("[hotfix] " + text);
    }

    private static final class Replacer implements ClassFileTransformer {
        @Override
        public byte[] transform(ClassLoader loader, String internalName, Class<?> redefining, ProtectionDomain domain, byte[] bytes) {
            if (internalName == null || loader != ClassLoader.getSystemClassLoader()) return null;
            return REPLACED.get(internalName.replace('/', '.'));
        }
    }
}
