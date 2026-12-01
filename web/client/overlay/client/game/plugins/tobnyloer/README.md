# Nyloer

A port of the Plugin Hub's Nyloer (commit 9b400ec). Config group `nyloer` and its keys, names, defaults and sections
are the plugin's, so a RuneLite profile's settings carry over. Off by default, as on the Hub.

- **Labels**: over each nylocas its style's symbol (I, T, H by default) or, with symbols off, its wave, in its
  style's colour and the custom font colours (`s` before a split's), for its 52-tick life.
- **Make Darker**: dim presets (wave:offset entries, set in the panel's ⚙ editor) and the hotkey, which dims what
  spawned on the cycle you pressed it on.
- **Role swaps**: Mage / Melee / Range / Custom in the panel. Your role's swap lines (shift lines while shift is held)
  bring the matching nylocas option to the top, the latest matching line winning; a player or a spell on top stays.
  Each role can also highlight the tiles of chosen styles' nylocas (off by default).
- **Panel**: stalls this room (wave, alive / cap, total), recent times (copy as text), presets.

Wave and lane come from where a nylocas is first seen, as in RuneLite; the server shows a new nylocas on its spawn
tile before it moves. A room restarted in place (the practice potato, `::nylo`) resets the waves and stalls when its
pillars go back up.

With Nylo Death Indicators on, a nylocas it has marked dead is dead to Nyloer too (RuneLite's `NPC.isDead()`).
The server's own wave numbers (practice option "Nylo wave numbers") are off by default, since these replace them.

Tested against bot raids (`::nylo3 bots`): waves and stalls match the server's count (31 waves, 2 stalls), and every
lane spawn is recognised.
