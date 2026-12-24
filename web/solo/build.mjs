#!/usr/bin/env node
// Builds the browser-only version (no game server: the fight runs in the page) into the site: OpenScim at the commit of
// upstream.json with openscim.patch (the Theatre's rooms, parties) on it. Its pages go in as /<room>/, its files beside
// the site's own.
//
//   node web/solo/build.mjs --out=web/site [--relay=wss://...] [--from=<checkout with node_modules and assets>]
import { execFileSync } from "node:child_process";
import { cpSync, existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, statSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import path from "node:path";

const here = import.meta.dirname;
const args = Object.fromEntries(process.argv.slice(2).map((arg) => arg.replace(/^--/, "").split(/=(.*)/s).slice(0, 2)));
const out = path.resolve(args.out ?? "web/site");
const relay = args.relay ?? "";
const rooms = ["nylocas"];
// Cloudflare Pages takes files up to 25 MiB
const partBytes = 20 * 1024 * 1024;

const run = (cwd, command, ...rest) => execFileSync(command, rest, { cwd, stdio: "inherit", shell: process.platform === "win32" });
let source = args.from && path.resolve(args.from);
if (!source) {
  const { repo, commit } = JSON.parse(readFileSync(path.join(here, "upstream.json"), "utf8"));
  source = mkdtempSync(path.join(tmpdir(), "solo-"));
  run(source, "git", "init", "-q");
  run(source, "git", "fetch", "-q", "--depth", "1", repo, commit);
  run(source, "git", "checkout", "-q", "FETCH_HEAD");
  run(source, "git", "apply", "--whitespace=nowarn", path.join(here, "openscim.patch"));
  run(source, "npm", "install", "--no-audit", "--no-fund");
  run(source, "npm", "run", "assets", "--", "--force");
}
run(source, "npm", "run", "build");

const dist = path.join(source, "dist");
const icons = readdirSync(path.join(dist, "assets", "items")).map((file) => Number.parseInt(file, 10)).filter(Number.isInteger);
const page = (room) => {
  let html = readFileSync(path.join(dist, room, "index.html"), "utf8");
  html = html.replace(/<link rel="canonical"[^>]*>\s*/, "").replaceAll("https://openscim.dev/", "/");
  const metas = `<meta name="site-encounters" content="${rooms.join(",")}" />` + (relay ? `\n    <meta name="party-relay" content="${relay}" />` : "") + `\n    <script>window.__servedItemIcons = [${icons.sort((a, b) => a - b)}];</script>`;
  return html.replace("<head>", `<head>\n    ${metas}`);
};
// What the site has of its own, and OpenScim's pages of its other fights, stay out.
const isPageOnly = (name) => {
  const at = path.join(dist, name);
  return statSync(at).isDirectory() && readdirSync(at).every((file) => file === "index.html");
};
const skipped = new Set(["index.html", "favicon.ico", "favicon.png", "favicon.svg", "robots.txt", "sitemap.xml", "osrs-cache"]);
for (const name of readdirSync(dist)) if (!skipped.has(name) && !isPageOnly(name)) cpSync(path.join(dist, name), path.join(out, name), { recursive: true });
for (const room of rooms) {
  mkdirSync(path.join(out, room), { recursive: true });
  writeFileSync(path.join(out, room, "index.html"), page(room));
}
cpSync(path.join(source, "LICENSE-MIT"), path.join(out, "assets", "LICENSE-OpenScim.txt"));

const cache = path.join(out, "osrs-cache");
rmSync(cache, { recursive: true, force: true });
cpSync(path.join(dist, "osrs-cache"), cache, { recursive: true });
const zip = readFileSync(path.join(cache, "disk.zip"));
const parts = Math.ceil(zip.length / partBytes);
for (let part = 0; part < parts; part++) writeFileSync(path.join(cache, `disk.zip.${part}`), zip.subarray(part * partBytes, (part + 1) * partBytes));
rmSync(path.join(cache, "disk.zip"));
const manifest = JSON.parse(readFileSync(path.join(cache, "manifest.json"), "utf8"));
writeFileSync(path.join(cache, "manifest.json"), JSON.stringify({ ...manifest, diskZipParts: parts }));

const tooBig = readdirSync(out, { recursive: true }).filter((file) => statSync(path.join(out, file)).size > 25 * 1024 * 1024);
if (tooBig.length > 0) throw new Error("over 25 MiB: " + tooBig.join(", "));
if (!existsSync(path.join(cache, "boot", rooms[0] + ".zip"))) throw new Error("no boot pack for " + rooms[0]);
console.log(`browser-only version: ${rooms.map((room) => `/${room}/`).join(" ")}, game data in ${parts} pieces`);
