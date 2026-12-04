# Party

RuneLite's Party plugin for the raid (config group `party`, its keys and defaults), fed by the server so nobody has to
make a party:

- **Vengeance**: the player status overlay's vengeance icon (sprite 561), centred on each raider (and bot) in the room
  at half their height while they have vengeance up. Show vengeance and Show on self work as in RuneLite.
- **Tile pings**: set a Ping hotkey (none by default, as in RuneLite), hold it and click a tile. Everyone in the room
  sees it outlined in your colour (`ColorUtil.fromObject` of your name, the same on every client), fading over about a
  second, with RuneLite's ping sound. Pings and Sound on ping work as in RuneLite. Watchers can't ping.

From the `tob_party_veng_*` and `tob_party_ping_*` varps; a ping goes to the server as two clicks on the raid's
invisible `tob_ping` button (`web/runelite-plugin/SERVER_DATA.md` §7).

Not ported: the health, prayer, run energy and spec energy bars (off by default in RuneLite), the Self-color setting
(your colour comes from your name) and name recolouring.

Tested in a bot Maiden room (vengeance on three bots, each losing it on "Taste vengeance!") and solo at Maiden (a ping
on the hovered tile came back as that exact tile and was drawn); the same in RuneLite through the launcher.
