# ToB plugins: what the server sends, and the one action it receives

Items 4-7 of the ToB Plugins brief (room splits, Nylo Death Indicators, party features) read raid data the server
already has. It reaches both clients (the browser and the launcher's bundled RuneLite plugin) through varps in our own
cache, never custom packets. This file is the spec for the server side (the room agents and the Admin); the plugins
are written against it once the ids exist.

## Ids

The Admin registers each varp below in a content `gamevals.toml` (`[gamevals.varp]`, custom ids in the high range)
and tells the ToB Plugins agent the ids: the RuneLite plugin can't read gamevals, so both clients use the numbers.

All of them are transient: 0 outside a raid, reset when a player leaves the raid. "Serial" fields make a repeated
value still change the varp (a client only sees changes); each counts 1, 2, ... and wraps to 1, never 0.

## 4. Room timer and splits

| Varp | Value |
| --- | --- |
| `tob_timer_room` | bits 0-3 the room (1 Maiden, 2 Bloat, 3 Nylocas, 4 Sotetseg, 5 Xarpus, 6 Verzik), bits 4-5 its state (1 running, 2 ended). Set to running on the tick the party passes the room's barrier: that tick is room tick 0. |
| `tob_timer_end` | the room tick the room ended (0 while running), set on the same tick as the state goes to ended |
| `tob_timer_split_1` .. `tob_timer_split_8` | the splits below; 0 = not reached yet |

The clients count game ticks from the room's start for the live timer, and show each split as written.

| Room | split 1 | split 2 | split 3 | split 4-8 | end |
| --- | --- | --- | --- | --- | --- |
| Maiden | 70s proc tick | 50s proc tick | 30s proc tick | | Maiden's death |
| Bloat | walk 1's length in ticks | walk 2's length | walk 3's | walks 4-8 | Bloat's death |
| Nylocas | last wave out | cleanup (last nylocas dead) | boss spawn | | boss death |
| Sotetseg | 66% proc tick | 33% proc tick | | | death |
| Xarpus | exhumeds end tick | hitpoints Xarpus healed from exhumeds (an amount, not a tick) | screech tick | | death |
| Verzik | P1 end (the tick her death animation ends) | reds proc tick | P2 death tick | | end of P3 |

Bloat's walk lengths leave out the downs (they're all the same length): a walk runs from the tick he starts walking
(room tick 0 for walk 1, the end of the previous down after) to the tick he goes down.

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

Party slot `s` is 0-4, the HUD's order (`tob_client_p0` .. `p4`, your own is `tob_client_partyslot` - 1). Every member
of the raid party gets every member's values, their own included.

| Varp | Value |
| --- | --- |
| `tob_party_hit_0` .. `_4` | the damage of member `s`'s attack, on the tick it's thrown: bits 0-11 the damage (all its hits together: a scythe's three, a claw spec's four), bits 12-13 the style (0 melee, 1 ranged, 2 magic), bit 14 set = a special attack, bits 16-29 a serial |
| `tob_party_spec_0` .. `_4` | a defence-reducing special attack of member `s` that landed (hit, not splashed): bits 0-15 the weapon's obj id, bits 16-29 a serial. Written on the tick it lands. |
| `tob_party_veng` | bit `s` set while member `s` has vengeance active |
| `tob_party_ping_0` .. `_4` | member `s`'s last tile ping: bits 0-13 x, bits 14-27 z, bits 28-29 level, all absolute (instance) coordinates |
| `tob_party_ping_serial` | bits `6s` .. `6s+5`: member `s`'s ping counter (1-63, wrapping to 1), bumped on each ping so a ping on the same tile shows again |

### The ping action (client to server)

Pinging is a normal interface click, which RuneLite plugins can make (`client.menuAction` with `CC_OP`) and the
browser's outbound layer already sends (`IF_BUTTON`):

- An interface `tob_ping` with one component `tob_ping:ping`, size 0x0 and nothing drawn, opened as an overlay for
  every raider while they're in a raid (the server refuses buttons on interfaces that aren't open).
- The ping is op 1 on `tob_ping:ping` with the slot (sub) set to the tile in the player's own scene:
  `sceneX << 7 | sceneY` (both 0-103). The server turns it into an absolute tile with that player's build area,
  checks it's in the room they're in, and writes `tob_party_ping_s` and bumps the serial for the whole party.
- Rate limit: at most one ping a tick per player; others that tick are dropped.

## Chat

The server sends none of this to chat. A player who turns on a chat announcement in a plugin's settings gets it as a
local game message from their own client.
