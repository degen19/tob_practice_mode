// Builds the browser client for the live site: TSPS with our patch and overlay, pointed at the
// server in server.json, as static files.
// node web/client/scripts/build.mjs [--cache=<cache host URL>] [--config=web/site/server.json] [--public-url=/play] [--out=<dir>]
// Output: web/client/upstream/client/build, copied to --out when given
import { execFileSync } from "node:child_process";
import { cpSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const clientDir = join(dirname(fileURLToPath(import.meta.url)), "..");
const app = join(clientDir, "upstream", "client");
const LIVE_HUB = "https://osrstob.com/play/hub/";
const args = Object.fromEntries(
    process.argv.slice(2).map((a) => {
        const m = /^--([^=]+)=(.*)$/.exec(a);
        if (!m) throw new Error(`unknown argument ${a}`);
        return [m[1], m[2]];
    }),
);
const configPath = resolve(args.config ?? join(clientDir, "..", "site", "server.json"));
const config = JSON.parse(readFileSync(configPath, "utf8"));
const websocket = config.browser?.websocket ?? "";
const modulus = config.game?.modulus ?? "";
const cache = args.cache ?? config.browser?.cache ?? "";
const missing = [
    !websocket && "browser.websocket in server.json",
    !/^[0-9a-fA-F]{64,}$/.test(modulus) && "game.modulus in server.json",
    !cache && "browser.cache in server.json (or --cache=<URL>)",
].filter(Boolean);
if (missing.length > 0) {
    console.error(`build: missing ${missing.join(", ")}`);
    process.exit(2);
}
const wsUrl = new URL(websocket);
if (wsUrl.protocol !== "wss:" && wsUrl.protocol !== "ws:") throw new Error("browser.websocket must be a ws:// or wss:// URL");

const run = (cmd, argv, cwd, env = {}) =>
    execFileSync(cmd, argv, { cwd, stdio: "inherit", env: { ...process.env, ...env }, shell: process.platform === "win32" });

run(process.execPath, [join(clientDir, "scripts", "fetch-upstream.mjs")], clientDir);
run("corepack", ["yarn", "install", "--immutable"], app);
run(process.execPath, ["../scripts/run-with-env.mjs", "production", "./node_modules/@craco/craco/dist/bin/craco.js", "build"], app, {
    NODE_ENV: "production",
    PUBLIC_URL: args["public-url"] ?? "/play",
    GENERATE_SOURCEMAP: "false",
    DISABLE_ESLINT_PLUGIN: "true",
    REACT_APP_BRAND_NAME: config.name ?? "ToB Practice",
    REACT_APP_DEFAULT_SERVER_NAME: config.name ?? "ToB Practice",
    REACT_APP_DEFAULT_WS_URL: websocket,
    REACT_APP_DEFAULT_SERVER_ADDRESS: wsUrl.host + (wsUrl.pathname === "/" ? "" : wsUrl.pathname),
    REACT_APP_DEFAULT_SERVER_SECURE: String(wsUrl.protocol === "wss:"),
    REACT_APP_GAME_MODULUS: modulus,
    REACT_APP_CACHE_BASE_URL: cache.endsWith("/") ? cache : `${cache}/`,
});
// one pinned, signed release of TSPS's plugin packages (branch packages-v1), served beside the client: the page checks
// its signature and hashes, and never fetches plugin code from anywhere else
const { plugins } = JSON.parse(readFileSync(join(clientDir, "upstream.json"), "utf8"));
const hub = join(app, "build", "hub");
rmSync(hub, { recursive: true, force: true });
try {
    run("git", ["init", "-q", hub], clientDir);
    run("git", ["fetch", "-q", "--depth", "1", plugins.repo, plugins.commit], hub, { GIT_TERMINAL_PROMPT: "0" });
    run("git", ["checkout", "-q", "FETCH_HEAD"], hub);
    rmSync(join(hub, ".git"), { recursive: true, force: true });
} catch (e) {
    // the packages' repository can't be read: the same pinned release is kept by copying it from the live site
    console.warn(`build: ${plugins.repo} can't be fetched, copying the plugin packages from ${LIVE_HUB}`);
    rmSync(hub, { recursive: true, force: true });
    for (const name of readFileSync(join(clientDir, "hub-files.txt"), "utf8").split("\n").filter(Boolean)) {
        const response = await fetch(LIVE_HUB + name.split("/").map(encodeURIComponent).join("/"));
        if (!response.ok) throw new Error(`build: ${name} is not on the live site (${response.status})`);
        mkdirSync(dirname(join(hub, name)), { recursive: true });
        writeFileSync(join(hub, name), Buffer.from(await response.arrayBuffer()));
    }
}
// the client's own server list: its login screen and World Switcher choose from it
const LOCATIONS = ["United States", "United Kingdom", "Canada", "Australia", "Netherlands", "Sweden", "Finland", "Germany"];
const worlds = (config.worlds ?? []).filter((w) => w.websocket).map((w) => {
    const url = new URL(w.websocket);
    return {
        id: `world-${w.id}`,
        number: w.id,
        name: w.activity,
        location: LOCATIONS[w.location],
        address: url.host + (url.pathname === "/" ? "" : url.pathname),
        secure: url.protocol === "wss:",
        maxPlayers: 2047,
    };
});
writeFileSync(join(app, "build", "servers.json"), `${JSON.stringify(worlds, null, 4)}\n`);
if (args.out) {
    const out = resolve(args.out);
    rmSync(out, { recursive: true, force: true });
    cpSync(join(app, "build"), out, { recursive: true });
}
console.log(`built: ${args.out ? resolve(args.out) : join(app, "build")}`);
