# Nylo Death Indicators

A port of the Plugin Hub's Nylo Death Indicators, fed by the server instead of a party plugin: when any raider throws
an attack that will kill a nylocas, every raider's client stops drawing it (hitsplats and health bar too), drops its
menu options and hides the nylocas death graphics. It comes back if the hit never lands.

It only changes what your client draws: the NPC stays in the game, so nobody turns to face it vanishing. The data is
the `tob_nylo_doom_*` varps (`web/runelite-plugin/SERVER_DATA.md`), written while the practice option "Nylo death
indicators" is on (the default). On by default, no settings.
