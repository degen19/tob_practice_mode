// Fetches the TSPS browser client at the pinned commit into web/client/upstream (not committed),
// then lays our own files from web/client/overlay over it. Re-run after changing either.
import { execFileSync } from "node:child_process";
import { cpSync, existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";

const clientDir = join(dirname(fileURLToPath(import.meta.url)), "..");
const { repo, commit } = JSON.parse(readFileSync(join(clientDir, "upstream.json"), "utf8"));
const upstream = join(clientDir, "upstream");
const overlay = join(clientDir, "overlay");

const git = (...args) => execFileSync("git", args, { cwd: upstream, stdio: "inherit" });

if (!existsSync(join(upstream, ".git"))) {
    execFileSync("git", ["init", "-q", upstream], { stdio: "inherit" });
    git("remote", "add", "origin", repo);
}
git("fetch", "-q", "--depth", "1", "origin", commit);
git("checkout", "-q", "--force", commit);
git("clean", "-q", "-fd", "client");

let laid = 0;
const walk = (dir) => {
    for (const name of readdirSync(dir)) {
        const from = join(dir, name);
        if (name === ".gitkeep") continue;
        if (statSync(from).isDirectory()) {
            walk(from);
        } else {
            cpSync(from, join(upstream, relative(overlay, from)));
            laid++;
        }
    }
};
if (existsSync(overlay)) walk(overlay);
console.log(`TSPS ${commit.slice(0, 10)} ready in ${relative(process.cwd(), upstream)}, ${laid} overlay file(s) laid over it`);
