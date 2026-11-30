// Fetches the TSPS browser client at the pinned commit into web/client/upstream (not committed),
// applies our patches (overlay/*.patch), lays our own files from web/client/overlay over it, and
// copies the revision 242 network layer (web/client/src) to client/network/osrs242/lib.
// Re-run after changing any of them.
import { execFileSync } from "node:child_process";
import { cpSync, existsSync, readFileSync, readdirSync, rmSync, statSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";

const clientDir = join(dirname(fileURLToPath(import.meta.url)), "..");
const { repo, commit } = JSON.parse(readFileSync(join(clientDir, "upstream.json"), "utf8"));
const upstream = join(clientDir, "upstream");
const overlay = join(clientDir, "overlay");
const lib = join(upstream, "client/network/osrs242/lib");

const git = (...args) => execFileSync("git", args, { cwd: upstream, stdio: "inherit" });

if (!existsSync(join(upstream, ".git"))) {
    execFileSync("git", ["init", "-q", upstream], { stdio: "inherit" });
    git("remote", "add", "origin", repo);
}
git("fetch", "-q", "--depth", "1", "origin", commit);
git("checkout", "-q", "--force", commit);
git("clean", "-q", "-fd", "client");

const patches = existsSync(overlay) ? readdirSync(overlay).filter((f) => f.endsWith(".patch")).sort() : [];
for (const patch of patches) git("apply", "--whitespace=nowarn", join(overlay, patch));

let laid = 0;
const walk = (dir) => {
    for (const name of readdirSync(dir)) {
        const from = join(dir, name);
        if (name === ".gitkeep" || (dir === overlay && name.endsWith(".patch"))) continue;
        if (statSync(from).isDirectory()) {
            walk(from);
        } else {
            cpSync(from, join(upstream, relative(overlay, from)));
            laid++;
        }
    }
};
if (existsSync(overlay)) walk(overlay);

rmSync(lib, { recursive: true, force: true });
for (const part of ["net", "crypto", "cache"]) cpSync(join(clientDir, "src", part), join(lib, part), { recursive: true });

console.log(
    `TSPS ${commit.slice(0, 10)} ready in ${relative(process.cwd(), upstream)}: ` +
        `${patches.length} patch(es), ${laid} overlay file(s), network layer in client/network/osrs242/lib`,
);
