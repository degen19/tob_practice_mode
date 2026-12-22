package tob.launcher;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class Launcher {
    public static final String VERSION = "1.0.8";
    public static final int GAME_PORT = 43594;
    public static final String DEFAULT_CONFIG = "https://osrstob.com/server.json";

    private static final String RUNELITE_MAIN = "net.runelite.client.RuneLite";
    private static final String CLIENT_JAR_PREFIX = "client-";
    private static final String INJECTED_JAR_PREFIX = "injected-client-";
    private static final String PLUGINS_JAR = "tob-plugins.jar";
    private static final String LOCAL_PLUGINS = "local-plugins";
    private static final Path HOME = Path.of(System.getProperty("user.home"), ".tobpractice");

    private final HttpClient http = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(20))
        .build();
    private final Status status;
    private final Options options;

    private Launcher(Options options, Status status) {
        this.options = options;
        this.status = status;
    }

    public static void main(String[] args) {
        Options options = Options.parse(args);
        Status status = options.headless ? Status.console() : Status.window();
        try {
            new Launcher(options, status).run();
        } catch (Exception e) {
            status.fail(e.getMessage() == null ? e.toString() : e.getMessage());
            System.exit(1);
        }
    }

    private void run() throws Exception {
        Files.createDirectories(HOME);
        status.step("Reading the server list");
        ServerConfig config = ServerConfig.parse(fetchText(options.config));

        if (!options.noSelfUpdate && isNewer(config.launcher)) {
            status.step("Updating the launcher to " + config.launcher.version);
            Path jar = download(config.launcher.url, config.launcher.sha256, HOME.resolve("launcher"),
                "launcher-" + config.launcher.version + ".jar");
            relaunch(jar);
            return;
        }

        status.step("Checking RuneLite " + config.runelite.version);
        JsonObject bootstrap = new Gson().fromJson(
            verified(fetchBytes(config.runelite.bootstrap), config.runelite.bootstrapSha256, "RuneLite bootstrap"),
            JsonObject.class);
        List<Path> classpath = downloadArtifacts(bootstrap);

        status.step("Pointing RuneLite at " + config.name);
        verifyPatches(classpath, config);
        if (options.verifyOnly) {
            status.done("Patch check passed for RuneLite " + config.runelite.version);
            return;
        }

        status.step("Starting RuneLite");
        List<Path> clientClasspath = new ArrayList<>(classpath);
        clientClasspath.add(bundledPlugins());
        clientClasspath.addAll(localPlugins());
        Process client = startClient(config, bootstrap, clientClasspath);
        status.done("RuneLite is starting. You can close this window.");
        if (options.headless) {
            System.exit(client.waitFor());
        }
    }

    private static boolean isNewer(ServerConfig.LauncherRelease release) {
        return release != null && release.url != null && release.sha256 != null
            && compareVersions(release.version, VERSION) > 0;
    }

    static int compareVersions(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int xi = i < x.length ? Integer.parseInt(x[i]) : 0;
            int yi = i < y.length ? Integer.parseInt(y[i]) : 0;
            if (xi != yi) {
                return Integer.compare(xi, yi);
            }
        }
        return 0;
    }

    private void relaunch(Path jar) throws IOException {
        List<String> command = new ArrayList<>(List.of(javaBinary(), "-jar", jar.toString(), "--no-self-update"));
        command.addAll(options.raw);
        new ProcessBuilder(command).inheritIO().start();
        status.close();
    }

    private List<Path> downloadArtifacts(JsonObject bootstrap) throws Exception {
        Path dir = HOME.resolve("runelite");
        List<Path> classpath = new ArrayList<>();
        JsonArray artifacts = bootstrap.getAsJsonArray("artifacts");
        int done = 0;
        for (JsonElement element : artifacts) {
            JsonObject artifact = element.getAsJsonObject();
            done++;
            if (!forThisPlatform(artifact)) {
                continue;
            }
            String name = artifact.get("name").getAsString();
            status.progress("Downloading " + name, done, artifacts.size());
            classpath.add(download(artifact.get("path").getAsString(), artifact.get("hash").getAsString(), dir, name));
        }
        return classpath;
    }

    static boolean forThisPlatform(JsonObject artifact) {
        if (!artifact.has("platform")) {
            return true;
        }
        String os = osName();
        String arch = archName();
        for (JsonElement element : artifact.getAsJsonArray("platform")) {
            JsonObject platform = element.getAsJsonObject();
            boolean osMatches = os.equals(platform.get("name").getAsString());
            boolean archMatches = !platform.has("arch") || arch.equals(platform.get("arch").getAsString());
            if (osMatches && archMatches) {
                return true;
            }
        }
        return false;
    }

    static String osName() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return "win";
        }
        if (os.contains("mac")) {
            return "macos";
        }
        return "linux";
    }

    static String archName() {
        String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        return switch (arch) {
            case "aarch64", "arm64" -> "aarch64";
            case "x86", "i386", "i686" -> "x86";
            default -> "x86_64";
        };
    }

    private void verifyPatches(List<Path> classpath, ServerConfig config) throws IOException {
        Patches patches = new Patches(Worlds.sharedHostEnding(config.worlds()), config.game.modulus);
        List<Patches.Hit> hits = new ArrayList<>();
        for (Path jar : classpath) {
            String name = jar.getFileName().toString();
            boolean client = name.startsWith(CLIENT_JAR_PREFIX);
            if (!client && !name.startsWith(INJECTED_JAR_PREFIX)) {
                continue;
            }
            try (JarFile file = new JarFile(jar.toFile())) {
                for (JarEntry entry : file.stream().toList()) {
                    String entryName = entry.getName();
                    if (!entryName.endsWith(".class") || client && !entryName.equals(Patches.CLIENT_LOADER + ".class")) {
                        continue;
                    }
                    try (InputStream in = file.getInputStream(entry)) {
                        patches.transform(in.readAllBytes(), hits);
                    }
                }
            }
        }
        String problem = Patches.check(hits);
        if (problem != null) {
            throw new IllegalStateException("RuneLite " + config.runelite.version + " can't be pointed at this server ("
                + problem + "). The launcher needs an update; please tell the server admin.");
        }
    }

    private Process startClient(ServerConfig config, JsonObject bootstrap, List<Path> classpath) throws IOException {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        Properties props = new Properties();
        props.setProperty(Agent.NAME, config.name);
        ServerConfig.World start = Worlds.nearest(config.worlds(), Worlds::ping);
        props.setProperty(Agent.HOST, start.host);
        props.setProperty(Agent.HOST_ENDING, Worlds.sharedHostEnding(config.worlds()));
        props.setProperty(Agent.WORLDS, Worlds.write(config.worlds()));
        props.setProperty(Agent.MODULUS, config.game.modulus);
        props.setProperty(Agent.REVISION, Integer.toString(config.revision));
        props.setProperty(Agent.JAV_CONFIG_PORT, Integer.toString(port));
        props.setProperty(Agent.WORLD, Integer.toString(start.id));
        Path agentProps = HOME.resolve("agent.properties");
        try (Writer writer = Files.newBufferedWriter(agentProps)) {
            props.store(writer, null);
        }

        List<String> command = new ArrayList<>();
        command.add(javaBinary());
        String jvmKey = osName().equals("macos") ? "clientJvm17MacArguments" : "clientJvm17Arguments";
        if (bootstrap.has(jvmKey)) {
            for (JsonElement arg : bootstrap.getAsJsonArray(jvmKey)) {
                command.add(arg.getAsString());
            }
        }
        command.add("-javaagent:" + ownJar() + "=" + agentProps);
        // The client reads Jagex account tokens from ~/.runelite/<runelite.credentials.path>, credentials.properties by
        // default: a name that doesn't exist there, so it never logs the player in as their real account
        command.add("-Drunelite.credentials.path=tob-practice-no-credentials.properties");
        List<Path> withOverrides = new ArrayList<>();
        try {
            withOverrides.add(RuneLiteServices.write(classpath, HOME.resolve("runelite-overrides"), port, config.runelite.party));
        } catch (IOException | RuntimeException e) {
            System.err.println("RuneLite service overrides skipped: " + e.getMessage());
        }
        withOverrides.addAll(classpath);
        command.add("-cp");
        command.add(String.join(java.io.File.pathSeparator, withOverrides.stream().map(Path::toString).toList()));
        command.add(RUNELITE_MAIN);
        command.add("--jav_config=http://127.0.0.1:" + port + "/jav_config.ws");
        command.addAll(options.passThrough);

        Path logs = Files.createDirectories(HOME.resolve("logs"));
        ProcessBuilder builder = new ProcessBuilder(command);
        if (options.headless) {
            builder.inheritIO();
        } else {
            builder.redirectErrorStream(true).redirectOutput(logs.resolve("client.log").toFile());
        }
        return builder.start();
    }

    /**
     * The server's own RuneLite plugin (web/runelite-plugin), shipped inside this jar. On RuneLite's classpath it loads
     * as a core plugin, so it needs no developer mode or Plugin Hub.
     */
    private static Path bundledPlugins() throws IOException {
        byte[] jar;
        try (InputStream in = Launcher.class.getResourceAsStream("/" + PLUGINS_JAR)) {
            if (in == null) {
                throw new IllegalStateException("this launcher was built without " + PLUGINS_JAR);
            }
            jar = in.readAllBytes();
        }
        Path target = Files.createDirectories(HOME.resolve("plugins")).resolve(PLUGINS_JAR);
        if (!Files.exists(target) || !java.util.Arrays.equals(Files.readAllBytes(target), jar)) {
            Files.write(target, jar);
        }
        return target;
    }

    /**
     * Plugin jars the player put in ~/.tobpractice/local-plugins themselves (nothing ships there): loaded like the
     * bundled one, as core plugins, so a plugin of their own (the owner's ToB recorder) runs without developer mode.
     */
    static List<Path> localPlugins() throws IOException {
        Path dir = HOME.resolve(LOCAL_PLUGINS);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (var files = Files.list(dir)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".jar")).sorted().toList();
        }
    }

    private static String ownJar() {
        try {
            return Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (Exception e) {
            throw new IllegalStateException("can't find the launcher's own jar", e);
        }
    }

    private static String javaBinary() {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        Path exe = bin.resolve(osName().equals("win") ? "java.exe" : "java");
        return exe.toString();
    }

    private Path download(String url, String sha256, Path dir, String name) throws Exception {
        Files.createDirectories(dir);
        Path target = dir.resolve(name);
        if (Files.exists(target) && sha256(Files.readAllBytes(target)).equalsIgnoreCase(sha256)) {
            return target;
        }
        byte[] bytes = verifiedBytes(fetchBytes(url), sha256, name);
        Path temp = Files.createTempFile(dir, name, ".part");
        Files.write(temp, bytes);
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return target;
    }

    private static byte[] verifiedBytes(byte[] bytes, String sha256, String what) {
        String actual = sha256(bytes);
        if (!actual.equalsIgnoreCase(sha256)) {
            throw new IllegalStateException(what + " failed its checksum (got " + actual + ")");
        }
        return bytes;
    }

    private static String verified(byte[] bytes, String sha256, String what) {
        return new String(verifiedBytes(bytes, sha256, what), StandardCharsets.UTF_8);
    }

    private String fetchText(String location) throws Exception {
        if (!location.startsWith("http://") && !location.startsWith("https://")) {
            return Files.readString(Path.of(location));
        }
        return new String(fetchBytes(location), StandardCharsets.UTF_8);
    }

    private byte[] fetchBytes(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofMinutes(5))
            .header("User-Agent", "tob-practice-launcher/" + VERSION)
            .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException(url + " answered " + response.statusCode());
        }
        return response.body();
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Options(String config, boolean headless, boolean noSelfUpdate, boolean verifyOnly,
                           List<String> passThrough, List<String> raw) {
        static Options parse(String[] args) {
            String config = System.getenv().getOrDefault("TOB_LAUNCHER_CONFIG", DEFAULT_CONFIG);
            boolean headless = false;
            boolean noSelfUpdate = false;
            boolean verifyOnly = false;
            List<String> passThrough = new ArrayList<>();
            for (String arg : args) {
                if (arg.startsWith("--config=")) {
                    config = arg.substring("--config=".length());
                } else if (arg.equals("--headless")) {
                    headless = true;
                } else if (arg.equals("--no-self-update")) {
                    noSelfUpdate = true;
                } else if (arg.equals("--verify")) {
                    verifyOnly = true;
                } else {
                    passThrough.add(arg);
                }
            }
            return new Options(config, headless, noSelfUpdate, verifyOnly, passThrough, List.of(args));
        }
    }
}
