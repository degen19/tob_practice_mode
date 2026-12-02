# ToB Practice: the launcher's RuneLite plugin

One RuneLite plugin, **ToB Practice**, for the features that need data only this server sends (`SERVER_DATA.md`).
Everything else players get from their own RuneLite and Plugin Hub plugins.

- **Nylo Death Indicators** (on by default; the plugin's settings can turn it off): when any raider throws an attack
  that will kill a nylocas, it's marked dead (`NPC.setDead`, which the Hub's Nyloer reads) and this client stops
  drawing it, its hitsplats and health bar, its menu options and the nylocas death graphics. It comes back if the
  hit never lands. Its minimap dot stays (checked: `setDead` leaves minimap dots alone). The server writes the
  `tob_nylo_doom_*` varps (7900-7915) to everyone in the room.
- **Predicted Hits** (on by default, its own settings section): the damage each raider or bot throws on a tick shows
  over their head in Arial as their XP drop comes, and fades. Font size, height offset, colour, duration, and your
  own on or off. From the `tob_party_hit_*` varps (7920-7927).
- **Special Attack Counter** (its own settings section): every raider's specs on the boss, an infobox per weapon
  with each raider's share in the tooltip, the defence drain infobox, spec drops (misses too, if set) and threshold
  notifications, as RuneLite's Special Attack Counter has them. RuneLite's own counter only sees yours without a
  party, so while ours is on its infoboxes and drops are hidden. From the `tob_party_spec_*` varps (7930-7947).
- **Party** (its own settings section): Party's vengeance icon over every raider (and bot) who has it up, with its
  Show vengeance and Show on self settings, and its tile pings: set a Ping hotkey (none by default, as in RuneLite),
  hold it and click a tile, and everyone in the room sees it in your colour. RuneLite's Party only reaches a party
  you've made. From the `tob_party_veng_*` varps (7950-7954) and `tob_party_ping_*` (7960-7977); a ping goes out as
  two clicks on the raid's invisible `tob_ping` button.

## How it ships

The launcher carries `tob-plugins.jar` inside its own jar (`web/launcher` includes this build), writes it to
`~/.tobpractice/plugins/` and puts it on RuneLite's classpath. RuneLite loads every `@PluginDescriptor` class under
`net.runelite.client.plugins` on its classpath as a core plugin, so it shows up in the plugin list with no developer
mode or sideloading. The player's normal RuneLite never sees it.

## Building

```
cd web/runelite-plugin && ../../gradlew test jar
cd web/launcher && ../../gradlew test jar     # bundles the plugin
```

Compiled against RuneLite 1.13.7 (`repo.runelite.net`), the version `server.json` pins; move both together.

Tested: RuneLite 1.13.7 started by the launcher (under Xvfb) lists ToB Practice, enabled, with its settings; its
varp array is 65660 long on this server's cache (the highest varp id + 1), so 7900-7915 fit. In a bot Nylocas raid
watched from RuneLite (debug build): 198 dooms arrived, 196 found their nylocas and set it dead, all 196 were still
dead when they despawned, and the draw callback skipped them throughout; the other 2 came before their nylocas was in
view, which a spawn now picks up. Unit tests for the doom logic (6).
- **Room Timers** (its own settings section, off by default as in ToB QoL): ToB QoL's room times and splits (live
  overlay, infoboxes with a total, chat lines; the same settings), which start over when the server restarts the room
  (`tob_room_attempt`), unlike the Hub plugin's. While ours are on, ToB QoL's room-time overlay, room infoboxes and
  room-time chat lines are hidden, so the times show once and ours win; the rest of ToB QoL is untouched.
