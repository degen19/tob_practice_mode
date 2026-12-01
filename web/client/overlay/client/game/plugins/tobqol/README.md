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

Fonts: RS Regular, Bold and Small are the cache fonts; the other families draw in RS Regular (or Bold for a bold
style) at the chosen size.
