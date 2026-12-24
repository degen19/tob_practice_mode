# The browser-only version

The Theatre's rooms with no game server: the whole fight runs in the page, so there is no ping. `osrstob.com/nylocas/`.

It is [OpenScim](https://github.com/realkadera/OpenScim) (MIT or Apache 2.0) at the commit in `upstream.json` with
`openscim.patch` on it: the Nylocas room (`client/encounters/nylocas/`, its rules ported from `NyloSolo.kt`), parties of
up to five and this site's name. `build.mjs` fetches, patches and builds it into the site; "Web - deploy site" runs it.

- **A change to `NyloSolo.kt`'s rules goes into `NylocasEncounter.js` too.** In a checkout with the patch on:
  `npm test -- "test/test-party-relay.mjs"` and `node tools/determinism/harness.mjs --file nylocas`.
- **Working on it:** `git clone` OpenScim, check out the commit, `git apply openscim.patch`, `npm install`,
  `npm run assets`, `npm run dev`. Then write the patch again:
  `git diff --binary <commit> -- . ':!package-lock.json' > openscim.patch`.
- **Parties** go over `relay/relay.mjs`: every page runs the same fight from the same seed, the relay passes only what
  players click. A fight that comes out different on two pages is said so in the chat.
- **The game data** (43 MB) goes up in 20 MB pieces, as Cloudflare Pages takes files up to 25 MB; a room starts from
  its own small pack (`tools/assets/boot-packs/`) and the rest follows.
