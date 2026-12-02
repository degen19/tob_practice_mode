package org.rsmod.hotfix;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.regex.Pattern;

/**
 * {@code java HotfixDiff.java <running.jar> <applied-dir> <new.jar> <out.jar>}: what a hotfix has to swap in to
 * turn the running server (its server.jar plus the hotfixes already applied) into the new build, written as a jar
 * of the changed and new classes.
 *
 * <p>Refuses (exit 3, with the reasons) what swapping classes can't do: changed resources (configs, tables read at
 * start-up), changed static initialisers (static data is set once, when a class first loads) and added or removed
 * fields on classes the server already has (live objects would get them as null or 0, not their initial value), and
 * added or removed methods or a changed class header (the standard JVM only swaps method bodies).
 * Exit 2 when nothing changed.
 */
public final class HotfixDiff {
    private static final Pattern IGNORED = Pattern.compile("META-INF/(MANIFEST\\.MF|.*\\.kotlin_module|maven/.*|versions/.*)");
    private static final Pattern CP_REF = Pattern.compile("#\\d+(, *#?\\d+)?");

    private HotfixDiff() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            System.err.println("usage: HotfixDiff <running.jar> <applied-dir> <new.jar> <out.jar>");
            System.exit(1);
        }
        Map<String, byte[]> running = entries(Path.of(args[0]));
        Path appliedDir = Path.of(args[1]);
        if (Files.isDirectory(appliedDir)) {
            List<Path> jars = new ArrayList<>();
            try (DirectoryStream<Path> s = Files.newDirectoryStream(appliedDir, "*.jar")) {
                for (Path p : s) jars.add(p);
            }
            Collections.sort(jars);
            for (Path jar : jars) running.putAll(entries(jar));
        }
        Map<String, byte[]> next = entries(Path.of(args[2]));

        Map<String, byte[]> changed = new TreeMap<>();
        List<String> refusals = new ArrayList<>();
        for (Map.Entry<String, byte[]> e : next.entrySet()) {
            String name = e.getKey();
            byte[] old = running.get(name);
            if (old != null && Arrays.equals(old, e.getValue())) continue;
            if (IGNORED.matcher(name).matches()) continue;
            if (!name.endsWith(".class")) {
                refusals.add((old == null ? "new resource " : "changed resource ") + name);
                continue;
            }
            changed.put(name, e.getValue());
        }
        for (String name : running.keySet()) {
            if (!next.containsKey(name) && !name.endsWith(".class") && !IGNORED.matcher(name).matches()) refusals.add("removed resource " + name);
        }

        Path work = Files.createTempDirectory("hotfix-diff");
        for (Map.Entry<String, byte[]> e : changed.entrySet()) {
            byte[] old = running.get(e.getKey());
            if (old == null) continue;
            String cls = e.getKey().substring(0, e.getKey().length() - ".class".length()).replace('/', '.');
            Shape before = shape(work, "old", e.getKey(), old);
            Shape after = shape(work, "new", e.getKey(), e.getValue());
            if (!before.clinit.equals(after.clinit)) refusals.add("static data changed in " + cls);
            if (!before.fields.equals(after.fields)) {
                TreeSet<String> added = new TreeSet<>(after.fields);
                added.removeAll(before.fields);
                TreeSet<String> removed = new TreeSet<>(before.fields);
                removed.removeAll(after.fields);
                refusals.add("fields changed in " + cls + (added.isEmpty() ? "" : " +" + added) + (removed.isEmpty() ? "" : " -" + removed));
            }
            if (!before.methods.equals(after.methods)) {
                TreeSet<String> added = new TreeSet<>(after.methods);
                added.removeAll(before.methods);
                TreeSet<String> removed = new TreeSet<>(before.methods);
                removed.removeAll(after.methods);
                refusals.add("methods changed in " + cls + (added.isEmpty() ? "" : " +" + added) + (removed.isEmpty() ? "" : " -" + removed));
            }
            if (!before.header.equals(after.header)) refusals.add("class header changed in " + cls);
        }

        if (!refusals.isEmpty()) {
            System.out.println("Not hotfixable, release instead:");
            for (String r : refusals) System.out.println("  " + r);
            System.exit(3);
        }
        if (changed.isEmpty()) {
            System.out.println("No code changed.");
            System.exit(2);
        }
        try (OutputStream out = Files.newOutputStream(Path.of(args[3])); JarOutputStream jar = new JarOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : changed.entrySet()) {
                jar.putNextEntry(new JarEntry(e.getKey()));
                jar.write(e.getValue());
                jar.closeEntry();
            }
        }
        System.out.println(changed.size() + " classes:");
        for (String name : changed.keySet()) System.out.println("  " + name + (running.containsKey(name) ? "" : " (new)"));
    }

    private record Shape(String header, String clinit, TreeSet<String> fields, TreeSet<String> methods) {}

    /** The class's header, static initialiser (constant-pool numbers dropped), fields and method signatures, read with javap. */
    private static Shape shape(Path work, String side, String entry, byte[] bytes) throws IOException, InterruptedException {
        Path file = work.resolve(side).resolve(entry);
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
        Process p = new ProcessBuilder("javap", "-c", "-p", file.toString()).redirectErrorStream(true).start();
        List<String> lines;
        try (InputStream in = p.getInputStream()) {
            lines = new String(in.readAllBytes()).lines().toList();
        }
        if (p.waitFor() != 0) throw new IOException("javap failed on " + entry + ": " + String.join("\n", lines));
        StringBuilder clinit = new StringBuilder();
        TreeSet<String> fields = new TreeSet<>();
        TreeSet<String> methods = new TreeSet<>();
        String header = "";
        boolean inClinit = false;
        for (String raw : lines) {
            String line = raw.strip();
            if (!raw.startsWith(" ") && line.endsWith("{")) header = line;
            if (raw.startsWith("  ") && !raw.startsWith("   ")) {
                inClinit = line.equals("static {};");
                if (line.endsWith(";") && !line.contains("(") && !inClinit) fields.add(line);
                if (line.endsWith(";") && line.contains("(") && !inClinit) methods.add(line);
                continue;
            }
            if (inClinit) clinit.append(CP_REF.matcher(line.replaceFirst("^\\d+: ", "")).replaceAll("#")).append('\n');
        }
        return new Shape(header, clinit.toString(), fields, methods);
    }

    private static Map<String, byte[]> entries(Path jar) throws IOException {
        Map<String, byte[]> out = new TreeMap<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            for (JarEntry entry : Collections.list(file.entries())) {
                if (entry.isDirectory()) continue;
                try (InputStream in = file.getInputStream(entry)) {
                    out.put(entry.getName(), in.readAllBytes());
                }
            }
        }
        return out;
    }
}
