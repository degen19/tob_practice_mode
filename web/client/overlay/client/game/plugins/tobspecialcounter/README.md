# Special Attack Counter

RuneLite's Special Attack Counter (config group `specialcounter`, its keys and defaults), fed by the server for the
whole raid with no party plugin: every raider's (and bot's) special attacks with a counter weapon that do damage, an
infobox per weapon (hits, or damage for the Bandos godsword and the like) with each raider's share in its tooltip, green
or red against the weapon's threshold, and a spec drop rising over whoever hit it. A spec on a new NPC, or that NPC
dying, starts the counters over. From the `tob_party_spec_*` varps (`web/runelite-plugin/SERVER_DATA.md`).

Also as RuneLite has them: the defence drain infobox (Dragon warhammer x0.7, Elder maul x0.65 a hit, in RuneLite's float
maths, shown just before the first draining weapon's counter), spec drops for misses (off by default) and threshold
notifications (off by default; a highlighted game message, and a browser notification while the tab isn't focused).

Tested in a bot Xarpus room: Elder maul, Bandos godsword and Tonalztics specs counted, the tooltip as RuneLite's,
the drops over the bots; the same in RuneLite through the launcher.
