# Party

RuneLite's Party plugin for the raid (config group `party`, its keys and defaults), fed by the server so nobody has to
make a party: the player status overlay's vengeance icon (sprite 561), centred on each raider (and bot) in the room at
half their height while they have vengeance up. Show vengeance and Show on self work as in RuneLite. From the
`tob_party_veng_*` varps (`web/runelite-plugin/SERVER_DATA.md`).

Tile pings come here next. Not ported: the health, prayer, run energy and spec energy bars (off by default in RuneLite).

Tested in a bot Maiden room: three bots with vengeance up showed the icon, and each lost it as "Taste vengeance!" went
off; the same in RuneLite through the launcher.
