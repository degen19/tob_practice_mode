# Team builder: teams, plans and bot runs

The owner's scope for building teams, planning a raid's gear and trades, and running it with bots, as agreed on
12/5-12/6. The design canvas "Team builder concepts" (board E and the click path) is the reference for how it looks.
Bot parts are raid-bot code: PC only until the owner says otherwise.

## The builder (board E)

- **Players:** one column per player, up to 5, added with "+ Add player" and removed with each column's x. Each column
  shows worn gear, inventory, a row of 4 rune pouch slots (tinted by spellbook) and the spellbook as its real icon.
- **Names:** every name is editable, 12 characters at most. Defaults are Player 1-5. A bot uses its column's name in
  game; a real player keeps their own name and the column name is only a seat label.
- **Player or bot:** a badge on each column. At least one real player per team; Player 1 starts as a real player,
  added players start as bots.
- **Quick list:** real item icons, dragged onto any player; gear goes to its own worn slot, runes only into pouch
  slots. Search filters it. The default gear it offers still needs work (owner).
- **Two-handed weapons** clear the shield slot (to the first free inventory slot), and a shield clears a two-handed
  weapon. Zorya's tome is a two-handed weapon, not an offhand.
- **Amounts:** on Entry, right-click a stack for Set amount (500, 5k, 1m) or Remove.
- **Team totals:** icons with counts, only for: phoenix necklaces, scythes, twisted bows, zaryte crossbows, elder mauls,
  Ralos, Bandos godswords, crystal halberds, blowpipes, Ascension crossbows, Zorya's tomes, Eye of Ayak, Tumeken's
  shadow, dragon claws, sulphur blades.
- **Saving:** a new team asks for a name; a saved team asks Overwrite or Save as copy (a copy asks for a new name).

## Plans through the raid

- **Tabs:** Entry, then each room. Each room has two halves: Going in and Coming out; Verzik's are Going in and Start
  of P2. Entry is what everyone brings in (packed to fit as much as possible in speed runs).
- **Recorded as events,** not copies: every room's gear is worked out from Entry plus the events before it, so a change
  on Entry carries through.
- **Trades:** drag between players; onto a filled slot swaps the two. Runes and ammo ask how many. Trading or dropping
  from the rune pouch or ammo slot needs a free inventory slot first (they come out of the pouch / ammo slot, get
  traded, then go back in), on the receiving side too.
- **Drops and pick-ups:** dropped items go on that room's floor, outside the barrier, and are picked back up after the
  room (Verzik: sharks dropped before P1, some picked up at P2). Anything left when the team moves on is lost.
- **Use and sip:** right-click to use something up (a phoenix necklace after Bloat) or sip a potion a dose at a time.
- **Supply chest** after Bloat and after Sotetseg: Stamina potion 1 point (one per chest), Prayer potion 2, Saradomin
  brew 3, Super restore 3, Mushroom potato 1, Shark 1, Sea turtle 2, Manta ray 2. Points are 6-13 per player per chest
  (the plan assumes a number until the real formula is known) and carry over from the first chest to the second.
- **The planner flags** a trade of something the giver no longer has, a full inventory, too few chest points, a second
  stamina from one chest.
- **A plan is a projection.** In a real run the game's inventories are the truth; nothing is ever given back to match
  the plan. Bots follow instructions ("give a super restore to Player 1"), take any dose they really have, and say in
  chat when they can't. Sips during a fight aren't planned item by item.
- **Later, with room procedure:** spec and action timelines per bot, tied to moments in each fight, with spec energy
  checked across the raid.

## Getting to it in game

1. Fill the party board first if playing with people (solo skips this: Mr. Mordaut makes your party).
2. Mr. Mordaut, Build team: opens the **Team library** straight away (the old Build Team menu goes: its options are
   covered by the builder and the seat screen; Switch mode stays his own option).
3. Team library: tabs Solo / Duo / Trio / 4s / 5s, a Speed / Money filter, search, favourites; New team, Import code,
   Edit team, Use this team, Duplicate, Export code, Delete. The current 3-per-scale Team setups carry over into it.
4. **Choose seats:** seats set the orb order (and so the roles); leading is separate. Put yourself and each party member
   in a seat; bots fill the rest. The leader starts rooms and the bots wait for them, from any seat. Seats can be left
   open for someone yet to join; the party board shows what the team is looking for.
5. **Use team:** bots gear up from Entry and fall in behind the leader. Party order follows seats (today the leader is
   always listed first: that changes).

## Watch mode

- **Watch** on the seat screen: every seat is a bot and you spectate your own team, reusing the existing spectating
  (unseen, can't interact, nothing can interact with you).
- Hidden in rooms; visible between rooms.
- Camera: free walking, or follow a bot.
- Bots carry straight on room to room. Only a wipe stops them: then you choose Restart room or Return to lobby.

## Bots in a real run

- **Between rooms:** pick up their planned items, walk to the next door, wait until the leader or any real player goes
  in (in watch mode they carry on by themselves).
- **Drops** happen before trades. Bots really drop items on tiles near the barrier, never on another bot's tile, and
  pick them up after the room.
- **Trades** are real trades through the trade window, with players too: runes come out of the pouch and ammo is
  unequipped, traded, then pouched and equipped again. Covered by the same duplication tests as player trades.
- **Supply chest:** bots walk to the real chest and buy through its window with their own points; one stamina per
  chest; if short of points they buy what they can in plan order and say what they skipped.
- **`::team`** (whitelist, PC): the party's real worn gear, inventories, pouches and spellbooks in board E's layout, to
  check before each room; marks where reality differs from a loaded plan.

## Server work, in order

1. `::team` viewer.
2. Export code in the builder and `::team load <code>`.
3. Bot seats, party order by seat, leader separate from seat.
4. The real Theatre supply chest (points from performance), for players and bots.
5. Bot drops and pick-ups.
6. Bot trades.
7. Watch mode.
