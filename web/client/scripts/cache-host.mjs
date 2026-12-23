// Serves the game server's own cache to the browser client, in the layout the client's loader
// reads: caches.json, <name>/main_file_cache.{dat2,idx*} and <name>/keys.json, with HTTP ranges.
// node web/client/scripts/cache-host.mjs <server .data/cache/LIVE dir> [port] [allowed origin]
import { createReadStream, existsSync, readdirSync, statSync } from "node:fs";
import http from "node:http";
import { join } from "node:path";

const [cacheDir, portArg = "8090", origin = "*"] = process.argv.slice(2);
if (!cacheDir || !existsSync(join(cacheDir, "main_file_cache.dat2"))) {
    console.error("usage: cache-host.mjs <dir with main_file_cache.dat2> [port] [allowed origin]");
    process.exit(1);
}
const REVISION = 242;
const LISTING_CACHE = "no-store";
const FILE_CACHE = "public, max-age=0, s-maxage=86400";
const SPAN_CACHE = "public, max-age=0, s-maxage=604800";
const MAX_SPAN = 16 * 1024 * 1024;
// The cache's name carries its build time: browsers keep a whole dat2 under the name they fetched it as and reuse it
// without asking again, so a new cache under the old name would be read with the new idx files ("Failed to decode
// index"). A new name per build makes them fetch it fresh and drop the old one. "spans-" tells our client that
// .../main_file_cache.dat2/<start>-<end> answers that piece alone: Cloudflare fetched all 260 MB before it answered the
// first range of a new cache (12 to 17 s), and keeps a piece with its own address by itself.
const NAME = "spans-" + statSync(join(cacheDir, "main_file_cache.dat2")).mtime.toISOString().replace(/[-:.TZ]/g, "").slice(0, 14);
const files = new Map(
    readdirSync(cacheDir).filter((f) => f.startsWith("main_file_cache.")).map((f) => [`/${NAME}/${f}`, join(cacheDir, f)]),
);

const caches = () => {
    const dat2 = statSync(join(cacheDir, "main_file_cache.dat2"));
    return JSON.stringify([{
        name: NAME, game: "oldschool", environment: "live", revision: REVISION,
        timestamp: dat2.mtime.toISOString(), size: dat2.size,
    }]);
};

http.createServer((req, res) => {
    res.setHeader("Access-Control-Allow-Origin", origin);
    res.setHeader("Access-Control-Allow-Headers", "Range");
    res.setHeader("Access-Control-Expose-Headers", "Content-Range, Content-Length, Accept-Ranges, ETag, Last-Modified, X-Dat2-Size");
    res.setHeader("Cache-Control", LISTING_CACHE);
    if (req.method === "OPTIONS") return res.writeHead(204).end();
    const path = new URL(req.url, "http://host").pathname;
    if (path === "/caches.json") return res.writeHead(200, { "Content-Type": "application/json" }).end(caches());
    if (path === `/${NAME}/keys.json`) return res.writeHead(200, { "Content-Type": "application/json" }).end("{}");
    const span = /^(.*\.dat2)\/(\d+)-(\d+)$/.exec(path);
    if (span && files.has(span[1])) {
        const total = statSync(files.get(span[1])).size;
        const [start, end] = [Number(span[2]), Number(span[3])];
        if (start >= end || end > total || end - start > MAX_SPAN) return res.writeHead(404).end();
        res.writeHead(200, {
            "Content-Type": "application/octet-stream", "Content-Length": end - start, "X-Dat2-Size": total,
            "Cache-Control": SPAN_CACHE,
        });
        return req.method === "HEAD" ? res.end() : createReadStream(files.get(span[1]), { start, end: end - 1 }).pipe(res);
    }
    const file = files.get(path);
    if (!file) return res.writeHead(404).end();
    const stat = statSync(file);
    const size = stat.size;
    res.setHeader("Cache-Control", FILE_CACHE);
    res.setHeader("Accept-Ranges", "bytes");
    res.setHeader("Last-Modified", stat.mtime.toUTCString());
    res.setHeader("ETag", `"${size}-${Math.floor(stat.mtimeMs)}"`);
    const range = /^bytes=(\d+)-(\d*)$/.exec(req.headers.range ?? "");
    if (range) {
        const start = Number(range[1]);
        const end = Math.min(range[2] ? Number(range[2]) : size - 1, size - 1);
        if (start >= size) return res.writeHead(416, { "Content-Range": `bytes */${size}` }).end();
        res.writeHead(206, { "Content-Range": `bytes ${start}-${end}/${size}`, "Content-Length": end - start + 1 });
        return req.method === "HEAD" ? res.end() : createReadStream(file, { start, end }).pipe(res);
    }
    res.writeHead(200, { "Content-Length": size });
    return req.method === "HEAD" ? res.end() : createReadStream(file).pipe(res);
}).listen(Number(portArg), () => console.log(`cache host: ${cacheDir} on :${portArg}`));
