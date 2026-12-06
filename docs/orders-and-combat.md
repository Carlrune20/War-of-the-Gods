# Orders and combat

- [Stances](#stances)
- [Formations and movement](#formations-and-movement)
- [Fighting](#fighting)
- [Archers](#archers)
- [Cavalry](#cavalry)
- [Torches](#torches)
- [Units and loaded chunks](#units-and-loaded-chunks)

## Stances

A unit with no orders guards the spot where it stopped. How it fights then depends on its stance. Set it from the bar
with warriors or archers selected.

| Stance | What a unit does when not ordered to fight |
|---|---|
| Aggressive | Looks for enemies half again as far and chases them up to 40 blocks from its post |
| Defensive (the default) | Fights enemies that come within 10 blocks (archers within their range), and walks back once they are dead or more than 20 blocks from its post |
| Hold | Never leaves its spot: fights only what it can reach from there |
| Passive | Never fights, not even back |

## Formations and movement

Units sent somewhere line up there in the formation picked on the bar, facing the way they went:

- **Box** (the default), **line** (wide) or **wedge**
- warriors in front, archers behind them, and workers at the back
- with **Spread** toggled on, twice as far apart, in any of the three: less bunched up, and
  they cover more ground, and a trebuchet's stone hits fewer of them at once
- big units, such as demons, ogres and trebuchets, stand as much further apart as they are wider than a man, and the
  rows around them make room, so they keep the same gap men do. Anywhere they stand, units are pushed out from inside
  a demon or a trebuchet instead of crowding into it

Units going far plan their whole way first, around lakes, cliffs, trees and buildings, and walk it a stretch at a time.
A unit with a wall between it and where it is going plans its way too, however near: round the end of the wall, through
a gap or through a gate of its own team or an ally.

The computer's fighters on an attack go round enemy walls the same way, through any gap, and leave walls they pass
alone. Only where there is no way round, or going round is more than about 64 blocks further than going through, do
they stop at the wall, knock that piece down, and then go on with what they were doing.

A unit that gets stuck, wedged in a block or making no headway for a few seconds, hops out to the nearest open ground
within 8 blocks, off any building, and carries on.

## Fighting

Units fight back when hit. Enemies are:

- units and players of teams that are not allied
- hostile mobs

Ordered to attack, a unit chases its target until one of them dies. Hits from warriors and arrows from archers and towers
all land, however recently the target was last hit, so four archers on one enemy do four times the harm of one.

## Archers

Archers draw their bow as a player does, a second for a full draw. They loose arrows as fast and deadly as a player's
fully drawn bow, trailing crit sparks: 6 damage before upgrades, and up to half again on a crit.

- Ordered to attack, they first spread out in a line facing the target, a few blocks inside their range. If there are
  more than 12, a second row fills the gaps.
- Their arrows fly on past friends.
- Archers shoot at buildings too, from as far as they shoot enemies, taking 5 off with each arrow, or 8 with fire
  arrows, which fly in flames. Warriors still do 10 a blow.
- Archers from the archery range aim a little loosely: where each arrow goes strays at random from the target, more the
  farther it is (about a third of a block either way at 16 blocks), so some arrows miss. Steady aim, at the archery
  range, cuts that to about a block in ten at 16 blocks, close to a player's bow. Heroes, aviansie, centaurs and other
  shooters aim true.
- Each draw runs a few ticks short or long at random, so archers ordered together loose round the same time but not
  all on one tick.

## Arrow rain

With the arrow rain upgrade from the archery range, archers can rain arrows on a far spot. Sagittare can always do it
by himself.

1. Select archers (and Sagittare), press **Arrow rain** on the bar or **X** in the in-game view, then click the ground.
   The spot has to be one your team can see, and within about 90 blocks of the archers over flat ground (a player's
   fully drawn bow shooting steeply up); from high ground they reach a little farther. While you pick, the arcs the
   arrows would fly are drawn from where each archer would stand to where it would aim, with a ring round about where
   they would land and their reach round the archers. Escape calls it off; shift-click keeps picking. Right-click instead of clicking for a sustained rain (below).
2. They form up round where they stand, facing the spot, in the formation picked on the bar.
3. Once 80% of them are in place (or after 3 seconds), they all draw, the rest where they stand, and hold for
   **2 seconds**. From that moment
   **every other team sees the spot flash red**, and has those seconds and the arrows' flight (2 to 4 seconds) to get
   out from under it.
4. Then each archer looses one arrow after a small random wait, so they do not all go at once; Sagittare looses 9,
   one after another. The arrows go up steeply and come down round the spot in roughly the shape the archers stood
   in, scattered more the farther it is (with steady aim, less). They hit half again as hard as the archers' normal
   arrows, without crits, and like every archer's arrow they land however recently the victim was hit, so every arrow
   that hits counts. One that comes down on an enemy building takes 2 off it, 3 with fire arrows.
5. Each archer, and Sagittare, then needs **10 seconds** before it can loose arrow rain again. The button shows how
   long is left.

**Sustained rain.** Right-click the spot instead and the archers keep it raining: after the draw, each looses again
whenever its 10 seconds are up, their arrows spread over those seconds so it falls as a steady rain rather than in
waves. They stay where they formed up and fight nothing, not even back, and other teams see the spot flash red the
whole time. It stops when you give them any other order (Stop included), or when your team no longer sees the spot:
none of your or your allies' units, players or buildings are near enough, as the fog has it.

Ordering them anything else on the way calls their part off. Arrow rain shows in replays: the archers draw, the arrows
fly, and the spot flashes red as it did in the game. Server owners can change the reach with `arrowRainRange`.

## Cavalry

Cavalry ride into battle. Once a rider has been on the move for over a second, every other arrow misses it and flies on
past, until it stops. Arrows that do hit do three quarters of their damage, and warriors' and players' blows up close
do a quarter more.

The horse is part of the rider, so hitting the horse hurts the rider.

## Torches

Workers put up torches to light the town up. Select workers, press **Torches**, and click two corners of an area, up to
64 blocks each way. They put a torch, for 1 wood, wherever the area is dark enough for mobs. They leave buildings alone.

## Units and loaded chunks

Units keep the ground around them loaded, so they keep walking and fighting with no player nearby, and they are saved
with the game. Each unit keeps the 3x3 chunks around it loaded. That is worth keeping in mind on a small server with many
units.
