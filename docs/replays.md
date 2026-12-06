# Replays

Every game is recorded as it is played, so it can be watched again afterwards, in game or on the web map, and
summed up for balancing.

## Where replays are kept

Replays go in a `replays/` folder in the game's own folder, never inside a world: the server's folder (beside
`server.properties`) on a dedicated server, and the client's game folder (`.minecraft/replays/`, beside `saves`) in
singleplayer. `replayFolder` in the config changes it. There is one `.wotgreplay` file per game,
with a summary beside it as `.summary.txt` and `.summary.json`. The newest 100 are kept (`replayKeep`). A replay is
written as the game goes, so even a game cut short by a crash or a restart can be watched up to where it stopped.

To watch a replay someone sent you, drop the `.wotgreplay` file in that folder. The `replay-map` folder in the world is
only where the map being watched is rebuilt, and it is wiped each time a replay starts.

## Watching in game

`/rts replay play <name>` rebuilds the game's map in a world of its own and plays the game in it, unit for unit.
You fly over it and nothing there can hurt you. Other players join with `/rts replay watch`. A row of buttons in
chat pauses, skips and changes the speed, and the time and each team's units and resources show at the side of the
screen. `/rts replay stop` takes you back to where you were.

Press the RTS view key (V) to watch from the RTS view, with the camera free to go anywhere. At first you see as the
first team saw it, fog of war and all. These keys work the replay there:

| Key | What it does |
|---|---|
| P | Pause or play |
| [ and ] | Half or double the speed |
| , and . | Skip back or forward 30 seconds |
| F | See everything, or go back to one team's view (the same as `/rts seeall`) |
| G | See as the next team |

Nothing can be ordered in a replay: it already happened.

## Watching on the web

`/rts replay web <name>` gives a link that plays the replay on the web map, with a play bar to pause, skip and
change the speed, and a Summary button. The web map's Replays button lists them all.

A replay can also be watched without a server: open the web map's page with a `.wotgreplay` file dropped on it, or
make one page that holds both with `python3 tools/replay/viewer.py <replay> -o game.html`.

## Summaries

Each game's summary says who won and after how long, which gods played, and for each team the units it trained and
lost by type, the resources it gathered and spent, the buildings it raised and lost, and the resources that went
into its units and buildings. In a deathmatch resources are unlimited, so gathering and spending are left out.

## Simulated games

For trying out balance changes the server can play games on its own, faster than real time:

```
/rts quickgame 2 512
/rts deathmatch on
/rts ai red on
/rts ai blue on
/rts commander red spawn
/rts commander blue spawn
/rts fastforward 10
```

`/rts fastforward` runs extra game ticks in each server tick, as many as fit; `/rts fastforward` alone says how fast
it really goes. Commanders are bodies the server plays for a team: they follow its army and fight, and can be sent
somewhere with `/rts commander <team> move x z` or `attack x z`. Between fights they play as a player would:

- They start with nothing and buy better weapons and armor at their town center and armory, paid from the team's
  resources, keeping 150 of each for the army (in a deathmatch they buy freely).
- They loot ruin chests within 48 blocks, taking whatever betters their gear, and a prayer book.
- With a prayer book they keep up the prayer against what they fight, and go to their temple to recharge when low.
- Below a third of their health they walk home and heal at their town center before going back out.
- When they die they drop everything, and come back at the town center with nothing 30 seconds later.

They show in replays as players do, in what they hold and wear and with their prayer over their head.

A game can also be played by hand, one decision at a time. `/rts fastforward pause` holds the game still while you
think, `/rts fastforward step 20` lets twenty seconds of game play (as fast as the speed set, so `/rts fastforward 5`
first makes each step take a fifth of the time) and holds it again, and `/rts fastforward 0.25` runs it at
a quarter speed. `/rts as <team> <command> <json>` gives a team the same orders its players give from the web map, and
`/rts dumpstate` writes what the web map sees to `state.json`, so a script can read the field between steps.
