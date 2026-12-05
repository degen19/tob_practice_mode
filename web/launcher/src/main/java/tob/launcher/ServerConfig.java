package tob.launcher;

import com.google.gson.Gson;

/** The site's server.json: the one place the launcher and the browser client learn where to go. */
public final class ServerConfig {
    private static final int DEFAULT_WORLD = 255;

    public String name;
    public int revision;
    public Game game;
    public RuneLite runelite;
    public LauncherRelease launcher;

    public static final class Game {
        public String host;
        public int port;
        public int world = DEFAULT_WORLD;
        public String modulus;
    }

    public static final class RuneLite {
        public String version;
        public String bootstrap;
        public String bootstrapSha256;
        /** Our party hub for RuneLite's Party plugin (https://, ending /ws2: RuneLite takes it as an HttpUrl); none keeps Party offline. */
        public String party;
    }

    public static final class LauncherRelease {
        public String version;
        public String url;
        public String sha256;
    }

    public static ServerConfig parse(String json) {
        ServerConfig config = new Gson().fromJson(json, ServerConfig.class);
        String problem = config.problem();
        if (problem != null) {
            throw new IllegalArgumentException("server.json: " + problem);
        }
        return config;
    }

    private String problem() {
        if (name == null || revision <= 0) {
            return "name and revision are required";
        }
        if (game == null || game.host == null || game.host.isBlank() || game.modulus == null) {
            return "game.host and game.modulus are required";
        }
        if (game.port != 0 && game.port != Launcher.GAME_PORT) {
            return "the client always connects to port " + Launcher.GAME_PORT;
        }
        if (runelite == null || runelite.bootstrap == null || runelite.bootstrapSha256 == null) {
            return "runelite.bootstrap and runelite.bootstrapSha256 are required";
        }
        return null;
    }
}
