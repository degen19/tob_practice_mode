# ToB QoL

A port of the Plugin Hub's ToB QoL (damencs/tob-qol, commit 3715d6a), the parts asked for so far. Config group
`tobqol` and its keys, names and defaults are the plugin's, so a RuneLite profile's settings carry over.

- **Instance Timer** (Nylocas, Xarpus): the instance's 4-tick cycle, 0 to 3, over your head (and over Xarpus):
  green on 0, red otherwise. As in ToB QoL it starts on the tick a raider first stands on the previous room's exit
  line (3 that tick) and only while the room hasn't started; at Nylocas it hides when the first wave spawns, at
  Xarpus when the first exhumed appears. Size and offset in **Font Settings**.
- **Display Crabs Health** (Maiden): each red crab's hitpoints or percentage, from its party-size hitpoints less the
  damage hitsplats on it; **Display Crab Proc** adds 70s / 50s / 30s, in that proc's colour. The proc is Maiden's
  phase (her NPC id) as the crab spawns.
- **Verzik Reds Health Overlay**: each red's health bar as a percentage.
- **Time Tracking** (Display Room Times: off, chat, infobox, live overlay or a mix): each room's live time and splits
  at the top left, an infobox per finished room (time, splits in the tooltip) and a total, and the splits as game
  messages. Maiden 70s / 50s / 30s, Bloat's downs (with **Track Downs**), Nylocas waves / cleanup / boss, Sotetseg
  66% / 33%, Xarpus exhumeds / screech, Verzik P1 / reds / P2. A room starts on the game's own signal for it (the
  entry line, Maiden or the pillars appearing, a boss changing form) and ends on its "Wave '...' complete!" message;
  a start known only from the room status is marked `*`, as in ToB QoL. A room that starts over (the potato's
  Restart room, or a death; the server's `tob_room_attempt`) drops that room's splits, infobox and share of the
  total. Two differences: the screech is kept without the plugin's sound-clip setting (not ported), and chat lines
  are only ever local game messages.

Tested against the server's own `Duration` in bot and autopilot rooms: Maiden 1:27.0, Bloat 0:46.2, Xarpus 2:33.6,
Sotetseg 0:36.6 and Verzik 0:54.6 all equal to the tick; Nylocas waves, cleanup and boss on the server's ticks.

Fonts: RS Regular, Bold and Small are the cache fonts; the other families draw in RS Regular (or Bold for a bold
style) at the chosen size.
