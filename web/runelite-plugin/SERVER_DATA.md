# ToB plugins: what the server sends, and the one action it receives

Items 6-7 of the ToB Plugins brief (Nylo Death Indicators, party features) read raid data the server already has.
It reaches both clients (the browser and the launcher's bundled RuneLite plugin) through varps in our own cache,
never custom packets. This file is the spec for the server side (the room agents and the Admin); the plugins
are written against it once the ids exist.

## Ids

The Admin registers each varp below in a content `gamevals.toml` (`[gamevals.varp]`, custom ids in the high range)
and tells the ToB Plugins agent the ids: the RuneLite plugin can't read gamevals, so both clients use the numbers.

All of them are transient: 0 outside a raid, reset when a player leaves the raid. "Serial" fields make a repeated
value still change the varp (a client only sees changes); each counts 1, 2, ... and wraps to 1, never 0.

## 4. Room timers and splits (no server data)

ToB QoL's room times (in the browser, in the launcher's plugin, and the Hub plugin in RuneLite) read only what the game itself sends, so there
are no varps for them. The server sends those signals as the game does, on room tick 0 (the tick its `Duration`
counts from): Maiden's NPC appears, the Nylocas pillars' NPCs spawn, Sotetseg, Xarpus and Verzik change to their
fighting forms, Xarpus's phase 2 is a change of form (with a step, not a jump), and every room ends on "Wave '<room>'
(<mode> Mode) complete!". Checked against the server's `Duration` in every room: equal to the tick.

The one varp here is the restart signal, which the game has no equivalent of:

| Varp | Value |
| --- | --- |
| `tob_room_attempt` (7980), live (the restart itself happens under a fade to black, with a one-tick trip to the lobby that makes the Hub ToB QoL reset too; three ticks in all) | counts up (1-65535, wrapping to 1) each time a room starts over: the potato's Restart room, a bot team's restart, or a death putting the room back. Sent to the room's owner, helpers and watchers. On a change the plugins drop what they gathered on that attempt: the room's splits, its infobox and its share of the total time, the spec counts, the nylos marked dead |

## 6. Nylo Death Indicators (live)

The server knows on the tick an attack is thrown whether it will kill its nylocas. It keeps every nylocas in the NPC
info and tells the clients, which hide it on their own screens (RuneLite's Nylo Death Indicators sets the NPC dead and
stops drawing it; the browser's does the same, its menu options and death graphics too). Nobody's facing changes: the
NPC is still there for the server.

| Varp | Id | Value |
| --- | --- | --- |
| `tob_nylo_doom_0` .. `tob_nylo_doom_15` | 7900 .. 7915 | bits 0-15 the nylocas' NPC index, bits 16-29 a serial (1 .. 16383, wrapping to 1, shared by all 16), bit 30 set = revealed again (the killing hit never landed) |

Each doom or reveal is written to the next varp in turn (0, 1, ... 15, 0, ...), so up to 16 a tick (a barrage on a
full clump is 9). Every player in the Nylocas room gets them, watchers too, while the practice option "Nylo death
indicators" is on (with it off, nothing is written). A client applies the varps that changed since it last read them, oldest serial first,
and ignores what they held when it started reading. Ids sit above the cache's last varp (6270) and below the client's
varp array size (8000); defined in `content/raids/tob-bloat` (`gamevals.toml`, `pack/configs/tob_plugins.toml`,
scope Temp, transmit OnSetAlways).

## 7. Party features

Every player in the room (watchers too) gets everyone's values, their own included.

| Varp | Value |
| --- | --- |
| `tob_party_hit_0` .. `_7` (7920-7927), live | predicted hits: the damage a raider (or bot) threw on a tick, all their hits together (a scythe's three, a claw spec's four), written on that tick (late in the cycle, with their XP drop) to the next varp in turn: bits 0-10 their player index, bits 11-21 the damage (capped at 2047), bits 22-29 a serial (1-255, wrapping to 1). Applied like the doom varps: only a change counts, oldest serial first |
| `tob_party_spec_0` .. `_7` (7930-7937), live | spec icons: a special attack from one of RuneLite's Special Attack Counter weapons, a miss (damage 0) too, on the tick it's thrown (the attacker's energy dropped that cycle): bits 0-10 the attacker's player index, 11-21 the damage, 22-25 the weapon (its index in RuneLite 1.13.7's SpecialWeapon, from `enum.tob_special_counter_weapons`), 26-29 a serial (1-15) |
| `tob_party_spec_target_0` .. `_7` (7940-7947), live | written just before the spec varp of the same number: bits 0-15 the NPC it hit (its index), 16-19 the same serial |
| `tob_party_veng_0` .. `_4` (7950-7954), live | vengeance: the raiders in the room with it up (`varbit.vengeance_rebound`), each as its player index + 1, lowest first, 0 for the rest. Rewritten late in each cycle, only where it changed |
| `tob_party_ping_0` .. `_7` (7960-7967), live | tile pings: the pinged tile, bits 0-13 x, 14-27 z, 28-29 level, all absolute (instance) coordinates |
| `tob_party_ping_from_0` .. `_7` (7970-7977), live | written just after the tile of the same number: bits 0-10 the pinger's player index, 11-18 a serial (1-255, wrapping to 1). A change here is a new ping; colour it as RuneLite's Party does, `ColorUtil.fromObject(pinger's name)` |

### The ping action (client to server)

Pinging is a normal interface click, which RuneLite plugins can make (`client.menuAction` with `CC_OP`) and the
browser's menu layer sends the same way (`IF_BUTTON1`/`IF_BUTTON2`):

- An interface `tob_ping` (1135) with one component `tob_ping:ping` (component 1; 0 is its root), size 0x0 and nothing
  drawn, opened in the `toplevel_osrs_stretch:helper` slot with the ToB HUD for everyone in the raid (the server refuses
  buttons on interfaces that aren't open). Its `tob_ping_init` script gives it 256 hidden children, because RuneLite's
  client only clicks a slot that exists.
- A ping is two clicks in the same tick: op 1 with the slot set to the tile's scene x (0-255), then op 2 with its scene
  y. The server turns them into an absolute tile with that player's build area, checks the pinger and the tile are in
  the room they're in (watchers can't ping), and writes the pair above for everyone in the room.
- Rate limit: at most one ping a tick per player; others that tick are dropped.

## Chat

The server sends none of this to chat. A player who turns on a chat announcement in a plugin's settings gets it as a
local game message from their own client.
