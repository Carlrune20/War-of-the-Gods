# Buildings and units

- [Town centers](#town-centers)
- [Buildings](#buildings)
- [Towers](#towers)
- [Walls and gates](#walls-and-gates)
- [Upgrades](#upgrades)
- [Building health and damage](#building-health-and-damage)
- [Units](#units)
- [Knights, heroes and cavalry](#knights-heroes-and-cavalry)
- [Favor and magic](#favor-and-magic)
- [Bandos](#bandos)
- [Armadyl](#armadyl)
- [Silverlight](#silverlight)
- [Ruin chests and artifacts](#ruin-chests-and-artifacts)

## Town centers

Each team gets a town center when a game starts. Town centers are spread around the middle of the map, each facing it.
A town center is a camp in a fenced ring round a campfire, with a longhouse, a lodge and a granary:

- **Tier I:** log cabins with thatch.
- **Tier II:** framed houses over stone.
- **Tier III:** stone halls, quartz or graystone, behind a low wall.

A town center trains workers and takes in what they gather.

**Going up a tier.** The town center takes its team into the next tier, as Age of Mythology's ages go: Tier II costs
400 Food and takes 60 s, Tier III 800 Food and 500 Gold and takes 75 s. Every building of the team takes on the new
tier's look by itself.

**Settlements.** Town centers stand on settlements. A settlement nobody holds is an abandoned camp, laid out like a town
center: three plank huts with rotted walls and sagging roofs, one half fallen in, round a cold fireplace in a ring of
mossy stones, with a white flag at the gate.

- Once every team's first town center is up, the rest of the settlements and the gold mines are laid out.
- Workers can raise a town center (300 Wood, 200 Gold) only on a settlement nobody holds.
- A town center that is destroyed leaves an abandoned settlement again.
- Settlements and gold mines cannot be built on or broken, with one exception: once a gold mine is mined out, workers
  can dig a quarry into it (see [Buildings](#buildings)).
- Trees are cleared from a settlement and a few blocks round it, so none grows into a town center or blocks the way.

## Buildings

Workers build. Pick a building, place it on the web map or in the RTS view, and the selected workers walk to the site
and build it. A site goes up as a wooden framework in three stages, and the finished building stands once the site is
done. More workers build faster.

**Placing buildings.** A building needs a spot inside the map, two blocks clear of other buildings, on ground that is
mostly dry and not too steep. Foundations fill in dips, and anything above the building is cleared.

**Units per team.** A team can have as many units as its town center and houses hold, up to 100.

| Building | What it does | Costs (default) | Health | Build time (one worker) |
|---|---|---|---|---|
| Town center | Trains workers, takes in what they gather, houses 10 units and 5 more each tier; shoots arrows from Tier II; researches fortified walls; goes on a settlement nobody holds | 300 Wood, 200 Gold | 1500 | 60 s |
| House | Houses 5 more units | 60 Wood | 300 | 12 s |
| Farm | A worker there gathers food: 5 every 5 s, one worker per farm; needs Tier II | 75 Wood | 300 | 15 s |
| Storehouse | Takes in what workers gather; researches economic upgrades, and tunnel mining for quarries | 100 Wood | 600 | 20 s |
| Barracks | Trains warriors; needs Tier II | 150 Wood, 50 Gold | 800 | 25 s |
| Archery range | Trains archers; needs Tier II | 150 Wood | 700 | 25 s |
| Stables | Trains cavalry, and tame horses for players to ride; needs Tier II | 175 Wood, 50 Gold | 800 | 30 s |
| Chaos temple | Zamorak's teams only, Tier II: trains chaos priests, who pray there for favor, dark wizards and Zamorak mages; summons lesser demons (30 s each); researches greater and black demons | 150 Wood, 100 Gold | 900 | 30 s |
| Stone circle | Zamorak's teams only, Tier II: an old ring of grey standing stones, raised by dark wizards, not workers; four dark wizards standing in it summon a lesser demon in 20 s, and it can be raised anywhere, even by the enemy's walls | 100 Gold | 600 | at once |
| Monastery | Saradomin's teams only, Tier II: trains monks, who earn favor just by living | 150 Wood, 75 Gold | 800 | 30 s |
| Wizards' tower | Saradomin's teams only, Tier II: trains blue wizards | 100 Wood, 150 Gold | 900 | 30 s |
| Armory | Researches military upgrades; needs Tier II | 120 Wood, 60 Gold | 700 | 25 s |
| Market | Trades food and wood for gold, 100 at a time, at prices that worsen with each trade; needs Tier II | 175 Wood | 800 | 30 s |
| Tower | Watches over the land round it; with watch towers (Tier II) shoots arrows at enemies within 16 blocks, and with guard towers (Tier III) within 24; researches both | 50 Wood, 100 Gold | 900 | 25 s |
| Wall | Keeps enemies out; laid out from one point to another, a 5 by 5 piece at a time | 10 Gold a piece | 600 a segment, 800 a post | 10 s a piece |
| Gate | A wall segment your own units and allies walk through; it opens as they come near | 40 Gold | 600 | at once |
| White Knights' castle | Saradomin's teams only, Tier III: a white stone castle that trains White Knights and Sir Tradigee, and shoots a volley of 4 arrows a second at the nearest enemies within 20 blocks | 300 Wood, 400 Gold | 4000 | 90 s |
| Quarry | Tier III, after tunnel mining: dug into a mined out gold mine, where up to 3 workers get 2 gold each every 5 s for ever | 500 Wood | 500 | 20 s |
| Kinshra fortress | Zamorak's teams only, Tier III: the Black Knights' graystone keep that trains Black Knights and Sagittare, and shoots a volley of 4 arrows a second at the nearest enemies within 20 blocks | 300 Wood, 400 Gold | 4000 | 90 s |

**Quarries.** A quarry needs the storehouse to have researched tunnel mining (400 Food and 400 Wood, after runite
pickaxes), and costs 500 Wood in Tier III. Up to three workers work a quarry like a farm. They bring in 2 gold each per
harvest for ever, more with the pickaxe upgrades.

**Markets.** Every god's teams can build a market from Tier II. Select it to buy 100 food or 100 wood with gold, or sell
100 for gold (shift-click trades five lots). A lot is worth 100 gold at first; buying costs 30% over that (130 gold)
and selling gets 30% under it (70 gold). Each lot a team buys puts that price up by 8 gold for the team, and each lot
it sells brings it down by 8, between 20 and 400, so selling a lot of one thing soon stops paying. Prices are the
team's own, and drift back towards 100 by 10 gold a minute while the team leaves them alone. The computer builds a
market once its gold mines run low, or in Tier III, and sells its spare food and wood when it is short of gold. All the
numbers are in the `buildings` section of the config file (`marketLot`, `marketBasePrice`, `marketFee`,
`marketPriceStep`, `marketMinPrice`, `marketMaxPrice`, `marketRecoveryPerMinute`).

**Knights' fortresses.** Each one belongs to its god: only Saradomin's teams can build the White Knights' castle, and
only Zamorak's the Kinshra fortress.

## Towers

Each team starts with four towers, one well off each corner of its town center, so between them they cover the ground
round it. Towers can be built from Tier I.

- **Watch towers** (Tier II, researched at a tower): every tower of the team shoots, one arrow a second, flying as fast
  and hitting as hard as an archer's.
- **Guard towers** (Tier III): towers see enemies and shoot 8 blocks farther.

## Walls and gates

Walls are laid out from one point to another and built of 5 by 5 pieces. They run straight where the line runs
straight, and as a zigzag of 5 block steps where it runs on a slant.

- A segment is three blocks thick and five to seven high, with battlements, or a palisade of stakes in wood.
- A post stands at each end and each turn, a block higher than a segment.
- Towers are optional. A tower is 5 by 5 too, so a wall that starts on one lines up with it.
- Where there is not room for a full piece against a tower or wall it runs up to, a shorter segment (down to a block
  long) closes the gap. A wall between two towers always joins them.
- Every piece costs gold, and workers build the pieces one after another along the line.

**Gates.** A gate has an opening three wide and three high, and only a full segment can be made one. Select a finished
segment and click **Make gate** to turn it into a gate at once, with no worker, for gold. Gates open for the team's own
units and its allies' and stay shut to enemies, who have to break them down.

**Wall materials.** Walls start as wood.

- Stone walls, researched at the town center in Tier II, rebuild every wall of the team in cobblestone.
- Citadel walls, researched in Tier III, rebuild them in stone brick (graystone for Zamorak).
- Stone and citadel walls have two and three times the health respectively.

## Upgrades

Upgrades are researched at the building named in the table. An upgrade that needs another one first only shows up once
the team has that one.

| Upgrade | At | Does |
|---|---|---|
| Iron swords | Armory | Warriors carry iron swords and hit 2 harder |
| Runite swords | Armory, Tier III, after iron swords | Warriors carry runite swords and hit 2 harder again |
| Fletching | Armory | Archers and towers shoot 1 harder and 4 farther |
| Steady aim | Archery range, Tier II, for 50 Food, 100 Wood and 50 Gold | Archers aim truer: their arrows stray far less from what they shoot at |
| Arrow rain | Archery range, Tier III, after steady aim, for 100 Food, 200 Wood and 250 Gold | Archers can loose arrow rain on a far spot (see [Orders and combat](orders-and-combat.md#arrow-rain)) |
| Fire arrows | Armory, Tier II, after fletching | Archers' arrows set enemies they hit on fire for a few seconds; they never set the team or its allies alight |
| Padded armor | Armory | Fighting units take 15% less from blows up close and have 2 more health; warriors, archers and riders wear leather in their team's colour |
| Plate armor | Armory, Tier II, after padded armor | Fighting units take 30% less from blows and 10% less from arrows, and have 2 more health; warriors, archers and riders wear iron |
| Kiteshields | Armory | Warriors' and knights' shields take 40% off arrows from the front instead of 20%, and 40% off their knockback |
| Runite kiteshields | Armory, Tier III, after kiteshields | Shields take 60% off arrows from the front, and those arrows no longer knock warriors or knights back |
| Bigger baskets | Storehouse | Workers carry 10 more |
| Iron axes | Storehouse | Workers chop half again as fast |
| Iron pickaxes | Storehouse | Workers mine gold half again as fast |
| Iron hoes | Storehouse | Farms yield half again as much |
| Runite axes / pickaxes / hoes | Storehouse, Tier III, after the iron one | Twice as fast or as much as with stone tools |
| Masonry | Storehouse, Tier II | Buildings have a fifth more health |
| Tunnel mining | Storehouse, Tier III, after runite pickaxes, for 400 Food and 400 Wood | Workers can dig quarries into mined out gold mines |
| Fortified walls | Town center, Tier II, for 150 Wood and 150 Gold | Buildings have half again as much health |
| Watch towers | Tower, Tier II, for 100 Wood and 100 Gold | Towers shoot arrows at enemies |
| Guard towers | Tower, Tier III, after watch towers, for 150 Wood and 200 Gold | Towers see and shoot 8 farther |
| Stone walls | Town center, Tier II, for 100 Wood and 150 Gold | Walls and gates are rebuilt in stone, with twice the health |
| Citadel walls | Town center, Tier III, after stone walls, for 150 Wood and 300 Gold | Walls and gates are rebuilt in stone brick, or graystone, with three times the health |
| Armed goblins | Bandos's town center, Tier II, for 50 Food and 75 Wood (25 s) | Goblins take up axes: they hit as hard as the swords upgrades let them and hit buildings three times as hard as with their fists |
| Elite Black Knights | Kinshra fortress, for 400 Food and 600 Gold | Black Knights have 20 more health and hit 3 harder, and wear gold-trimmed black plate and a red cape with Zamorak's sign |
| Justiciars | White Knights' castle, for 400 Food and 600 Gold | White Knights become justiciars, with 20 more health and hitting 3 harder, in gold-trimmed silver plate with a crowned helm and a blue tabard |
| Greater demons | Chaos temple, Tier II, for 300 Food, 400 Gold and 20 Favor | Lesser demons become greater demons: bat-winged and a head taller, with 40 more health and hitting 3 harder |
| Black demons | Chaos temple, Tier III, after greater demons, for 500 Food, 700 Gold and 40 Favor | Greater demons become black demons: black, with bone-white horns and claws, taller still, with 100 more health than a lesser demon and hitting 6 harder |

## Building health and damage

Buildings have health. A building site starts with a tenth of it and gains the rest as it is built.

- **Looking damaged.** As a building loses health it looks it. At three quarters, half and a quarter it shows holes,
  cracks, cobwebs and rubble.
- **Enemy attacks.** Enemy warriors take 10 off with every hit, and archers 5 with every arrow (8 with fire arrows),
  shooting from their full range. An arrow rain takes 2 off for every arrow that comes down on it (3 with fire arrows). They do this when
  ordered to, or on their own when an enemy building is near where they guard.
- **Players.** Players cannot break a building's blocks. When an enemy player tries, the block stays and the building
  loses 5 health. The exception is blocks that break in a moment, such as torches, glass, beds, ladders and wool, which
  do it no harm. Mining an enemy building's block wears it down while you keep at it: 5 health a second with a
  sword, 10 with a pickaxe. An enemy player's arrow that sticks in it takes 5 off, 8 if it is burning.
- **Explosions.** Explosions, such as creepers going off, break nothing within 2 blocks of a building or building site.
  The building loses up to 120 health instead, the more the closer they go off.
- **Fire.** Below half health a building smokes, and fires break out on it. Below a quarter it is ablaze. The fire is
  only for show: it spreads nowhere, burns nothing away and does no more damage. The fires of hearths, braziers and the
  chaos temple's altar are the same.
- **Falling.** At 0 health a building falls to a ruin, and units training there are lost. A building that falls goes
  down with explosions, which hurt no one.
- Players in creative mode break blocks as usual.

**Repairing.** Right-click one of your damaged buildings with workers selected to have them repair it for free, a third
as fast as they would build it.

## Units

| Unit | Costs (default) | |
|---|---|---|
| Worker | 50 Food | Builds, farms, mines gold, chops trees and hunts; never fights |
| Warrior | 50 Food, 20 Gold | Fights up close with a sword |
| Archer | 40 Food, 40 Wood | Shoots arrows from up to 14 blocks; trained at the archery range |
| Cavalryman | 80 Food, 60 Gold | Rides a horse with a sword: half again as fast as a warrior, twice a warrior's health, hits 2 harder; trained at the stables (see below) |
| Horse | 60 Food, 20 Gold | Not a unit: a tame, saddled horse that comes out of the stables for anyone to ride, white for Saradomin and black for Zamorak; it takes no room |
| Chaos priest | 50 Food, 30 Gold | Never fights; prays at its team's chaos temple while idle there, 1 favor every 45 s, up to 5 priests a temple |
| Monk | 60 Food, 20 Gold | Never fights; earns 1 favor every 90 s wherever it is |
| Dark wizard | 60 Food, 50 Gold | Casts from bare hands, without a staff: air (4), water (5), earth (6) and fire (7, and sets alight) strikes from archer range, and now and then weakens or confuses an enemy instead; raises stone circles; trained at the chaos temple |
| Zamorak mage | 80 Food, 120 Gold | Twice a dark wizard's health, carries a Zamorak staff and casts only fire strikes, 4 harder, from 2 blocks farther; trained at the chaos temple |
| Blue wizard | 60 Food, 50 Gold | Saradomin's wizard, casting the same spells as a dark wizard; trained at the wizards' tower |
| Lesser demon | 300 Food, 300 Gold, 7 Favor | Huge, horned and tailed: ten times a warrior's health, hits 8 harder, and nothing knocks it back; between its blows it hurls a fireball (10, and burns all enemies round where it bursts) every 10 to 15 s at an enemy within 16 blocks; summoned at a chaos temple in 30 s, or at a stone circle in 20 s while four of its team's dark wizards stand in it |
| White Knight | 60 Food, 75 Gold | Saradomin's knight in white plate: twice a warrior's health, hits 3 harder; trained at the White Knights' castle |
| Black Knight | 60 Food, 75 Gold | Zamorak's knight in black plate: twice a warrior's health, hits 3 harder; trained at the Kinshra fortress |
| Sir Tradigee | 200 Food, 350 Gold | A justiciar hero who fights up close with a runite sword: eight times a warrior's health, hits 6 harder; trained at the White Knights' castle |
| Sagittare | 200 Food, 350 Gold | A ranger hero, the boss of Daemonheim: six times a warrior's health, arrows 6 harder and 14 blocks farther than an archer's (28 blocks to their 14); trained at the Kinshra fortress |
| Trebuchet | 400 Wood | A counterweight trebuchet, built at any god's stronghold once the armory has researched siege weapons; see [Siege](#siege) |

**Equipment.** Units walk as fast as a player.

- Warriors carry stone swords until the armory researches iron, and then runite ones.
- Warriors and archers wear the armor upgrades from helmet to boots: leather in the team's colour with padded armor, and iron with plate (dark iron for Zamorak).

**Armor and shields.**

- Armor takes a share off blows up close: 15% with padded armor and 30% with plate. Plate also takes 10% off arrows. Knights wear plate of their own from the start, so they get no extra health from the armor upgrades.
- Warriors and knights carry a shield on the left arm: wood, then steel with kiteshields, then runite. It takes 20%, 40% or 60% off arrows and thrown axes that hit from the front, within about 60 degrees of where the unit faces. It never stops blows up close.
- An arrow a shield stops part of also knocks the unit back that much less: 20% less with a plain shield, 40% with kiteshields, and not at all with runite kiteshields.
- The shield is down for half a second after each swing, so a warrior trading blows is easy to shoot. Arrows from the side or behind, spells and trebuchet stones always get past it.
- Workers hold the tool for their job: a hoe at a farm, a pickaxe at a gold mine, an axe for building and chopping, and a
  sword for hunting. They swing it as they work. Their tools are stone until the storehouse researches iron ones, and
  runite after that in Tier III. They hold what they carry only on the way to a store.

## Knights, heroes and cavalry

**Heroes.** A team has at most one of each hero, alive or in training. Once he falls, it can train him again. Heroes
stand a head taller than other units and go by their own names. Knights take twice as long as a warrior to train, and
heroes four times as long.

**Knights.** Knights and heroes keep their own look: the armor upgrades make them stronger but do not change what they
wear. Knights wear full plate, with a plume on the helm in their team's colour. Their stronghold's own upgrade makes
Black Knights elite and White Knights justiciars.

**Cavalry.** Cavalry ride into battle. For more on how this works in a fight, see [Orders and combat](orders-and-combat.md#cavalry).

## Siege

**Siege weapons** is an Tier III armory upgrade (300 Food, 600 Wood, 600 Gold, 90 s). After it, each god's stronghold,
the White Knights' castle, the Kinshra fortress or the Bandos bastion, builds **trebuchets** for 400 Wood each, taking
eight times as long as a warrior to train.

- A trebuchet rolls at under half a man's pace and has 50 health, two and a half times a warrior's. Armor upgrades do not
  help it, and it cannot fight up close, so it needs guarding.
- It throws from up to 36 blocks: it takes aim for a second and a half, swings its arm up over the top and lets go of
  a cobblestone, then winds the arm back down and loads again, a throw every 9 seconds or so.
- The arm swings over in about a quarter of a second, and the stone flies fast and flat from high on the arm, coming
  down a full throw away in just over a second, and bursts where it lands, without breaking the ground: craters by rivers used to fill
  with water and trap units for good. Servers can bring craters back with `trebuchetCraters` in the config; buildings,
  the blocks within 2 of one, and map features such as gold mines are never broken. An enemy building it lands on or
  beside loses up to 250 health. Enemy units within 3 blocks take up to 28 damage, enough to kill a warrior it lands on, and much less toward the edge
  of the burst, so units spread out lose far less to it than units packed together. Its own
  team and allies are never hurt.
- In the in-game command view, ctrl and right-click on the ground has the selected trebuchets throw a stone at that
  spot, rolling in range first if need be.
- It is drawn full size from the trebuchet structure, its arm swinging with each throw and a pennant in its team's
  colour over each tower.

## Favor and magic

**Favor** is the fourth resource, shown with a nether star. It is not gathered but given by the gods for worship:

- Zamorak grants it for chaos priests praying at a chaos temple: one favor every 45 seconds for each priest standing
  idle by the temple, up to five a temple.
- Saradomin grants it for monks: one favor every 90 seconds for each monk alive, wherever it is.

Favor is scarce, and a team holds at most 100. What the gods grant beyond that is lost. Favor pays for the lesser demon,
and for the upgrades that need it. More of Saradomin's favor units are still to come.

**Spells.** Wizards and mages fight from a distance with spells: bolts of air, water, earth or fire that fly straight
and trail their element's particles. Fire sets what it hits alight.

- One time in three, against an enemy not already under it, a wizard casts a curse instead:
  - **weaken** puts weakness on the enemy for 3 seconds, so its blows land softer
  - **confuse** gives it nausea for 6 seconds
- Like arrows, spells fly on past friends.
- Zamorak mages carry a Zamorak staff and know only fire.
- A player on a Zamorak team can buy a Zamorak staff at the armory in Tier III (50 Wood, 150 Gold); anyone else has to
  find one in a [ruin chest](#ruin-chests-and-artifacts). Right-click to cast a fire strike, once a second.

**Stone circles and lesser demons.** Dark wizards raise stone circles. Select dark wizards (and no workers), and the
build menu offers the stone circle. It stands the moment it is placed, and the dark wizards that raised it walk into
it.

Lesser demons can be summoned two ways. A chaos temple summons one at home in 30 seconds, with no dark wizards needed.
A stone circle summons one in 20 seconds while four dark wizards stand inside it, and since dark wizards can raise a
circle anywhere, it is the way to bring demons up fast right by the enemy's base. The wizards summon it in a swirl of
portal sparks, and it rises amid lava and smoke with a wither's roar. At a circle, summoning waits while fewer than four
stand in it. Server admins can change both times with `demonTempleSeconds` and `demonCircleSeconds`.

## Bandos

Bandos, the Big High War God, is the third god, his armies goblins and their kin. His teams build and train
differently from Saradomin's and Zamorak's:

- **No houses, barracks, archery ranges or stables.** In their place:
  - the **goblin cave** (free, slow to build, 150 health, Tier I) houses as many units as a house and trains goblins
  - the **war pit** (Tier II) trains goblin axe-throwers, hobgoblins and orks
  - the **Bandos temple** (Tier II) trains goblin priests
  - the **Bandos bastion**, his fortress (Tier III), trains ogres, the spiritual warrior, ranger and mage, and his heroes
- **Slaves** gather instead of workers. The town center trains slaves and goblins, and no workers. Slaves build too.
- **Goblins and axe-throwers build** as well as fight, but take no part in gathering.

| Unit | Health | Notes |
|---|---|---|
| Slave | as a worker | a worn-out man in rags; gathers and builds |
| Goblin | 0.6× | builds; fights bare-handed, punching for half a warrior's blow and hitting buildings a third as hard, until the town center researches armed goblins in Tier II and they take up axes |
| Goblin axe-thrower | 0.6× | throws axes, short range; builds |
| Hobgoblin | 1.5× | a spearman: double damage against cavalry and other fast units |
| Ork | 3× | heavy and slow, hits buildings hard, cannot be knocked back |
| Ogre | 5× | the heaviest and slowest, hits buildings twice as hard |
| Goblin priest | as a worker | prays at the temple for favor, and casts air, weaken and confuse |
| Spiritual warrior, ranger, mage | 2–3× | the bastion's favor units, half see-through |

**Favor from war.** Bandos grants favor for fighting:

- One favor for every 3 enemy units his team kills, or 6 wild mobs, within 16 blocks of one of its goblin priests.
- 3 favor for every enemy building it brings down.
- A slow trickle from goblin priests praying idle at a Bandos temple: one every 90 seconds each.

**Heroes.** The bastion trains Bandos's goblin generals, one of each at a time:

- **Sergeant Strongstack**, with a runite axe: goblins near him hit harder.
- **Sergeant Steelwill**, a caster: goblins near him take a quarter less from spells.
- **Sergeant Grimspike**, an archer with long range.
- **General Graardor**, a huge ork who costs 20 favor, has 1000 health and hits much harder while one of his sergeants is near.

Goblins, hobgoblins, orks and ogres have models of their own rather than a man's. Bandos's buildings are heaps of
cobblestone and mossy stone propped up with dark wood, hung with his green and brown banners.

## Armadyl

Armadyl, god of justice, law and the sky, is the fourth god. His army is the best at range, his aviansie fly, and his
towns stand on hills and cliff edges. His teams build and train differently:

- **No houses or stables.** In their place:
  - the **tower house** (Tier I) houses as many units as a house
  - the **temple of Armadyl** (Tier II) trains priests of Armadyl, who pray there for favor
  - the **observatory** (Tier II) sees twice as far as a watch tower and researches his scouting upgrades
  - the **roost** (Tier II) trains aviansie. It has to stand at least 4 blocks above the ground round it, on a hill
    or a cliff edge
  - **Armadyl's eyrie**, his fortress (Tier III), trains Guardians of Armadyl, trebuchets and his heroes
- **Followers** gather and build, as workers do for the other gods.
- **Steep building.** Armadyl's teams can build on slopes twice as steep as anyone else.
- **His archers shoot 2 farther** than other gods' archers.

| Unit | Health | Notes |
|---|---|---|
| Priest of Armadyl | as a worker | prays at the temple for favor, and casts air strikes |
| Aviansie ranger | as a warrior | flies; shoots |
| Aviansie warrior | 2× | flies; lands to fight with its sword. Tier III |
| Aviansie mage | 1.5× | flies; casts wind strikes that throw what they hit back. Tier III |
| Guardian of Armadyl | 2× | his knight, in white and gold plate; cannot be knocked back |

**Flying.** Aviansie and Armadyl's heroes keep about 5 blocks over the ground and fly straight to where they are sent,
over walls, water and cliffs. While one is up in the air, swords and spears cannot reach it, and units that fight up
close leave it be; arrows, axes, spells, fireballs and towers can. Aviansie warriors and Flight Kilisa come down to
fight, and the first blow after landing hits harder. Fliers hit buildings a quarter as hard as a warrior, and see
farther than units on the ground in the fog of war.

**High ground.** A building's height is how far its floor stands above the average of the ground on a ring 16
blocks out from it. Towers of Armadyl's teams 8 or more blocks high shoot 4 farther, and a temple that high has its
priests pray faster. His archers and aviansie rangers shoot 2 farther and 1 harder at anything 4 or more blocks
below them.

**Favor from worship and justice.**

- An idle priest by a temple of Armadyl earns a favor every 60 seconds, or 40 if the temple stands 8 or more blocks
  high, up to 5 priests a temple.
- **Justice:** a favor whenever his team kills an enemy who attacked it first in the last 30 seconds (60 with divine
  law). Hitting the team's buildings always counts as attacking first; hitting its units does unless the team's units
  hit that enemy in the 10 seconds before. Wild mobs never count.

**Upgrades.**

| Upgrade | At | Does |
|---|---|---|
| Keen sight | Observatory, Tier II | Archers, aviansie rangers and towers shoot 2 farther |
| Armadyl's eye | Observatory, Tier III | Select the observatory and right-click anywhere on the map to see round that spot for 10 seconds, for 3 favor, once every 5 minutes. The team watched gets a warning and sees a glowing eye over the spot |
| Updrafts | Roost, Tier II | Aviansie fly a quarter faster |
| Armadyl armour | Armadyl's eyrie, Tier III | Aviansie have half again as much health, and wear white and teal armour |
| Armadyl crossbows | Armory, Tier III | Archers carry Armadyl crossbows and shoot 2 harder |
| Divine law | Temple of Armadyl, Tier III | Justice counts attacks in the last 60 seconds instead of 30 |

**Heroes.** The eyrie trains Kree'arra and his three lieutenants, one of each at a time. All four fly:

- **Flight Kilisa** fights with a sword, lands to fight, and his dive hits 6 harder.
- **Flockleader Geerin** shoots from 22 blocks.
- **Wingman Skree** casts wind strikes that hit everyone within 2 blocks of where they land.
- **Kree'arra**, Armadyl's general, costs 30 favor. Every 15 seconds he beats his wings and throws every enemy within 6
  blocks back, and he shoots harder while one of his lieutenants lives.

Armadyl's buildings are white stone brick, quartz and birch, hung with his white and teal banners.

## Silverlight

Each game's map has one shrine: an open stone shrine somewhere about the middle of the map. In the chest on its altar
lies Silverlight, the sword that slew Delrith.

- It strikes like a runite sword. Against a lesser demon, or any creature of the Nether, it strikes six times as hard.
- There is only the one. Whoever takes it first has it.

## Ruin chests and artifacts

Most old ruins have a chest on their ground, against a wall where one still stands. It holds what was left behind:
ores and ingots, food, building materials (planks, cobblestone, stone bricks, logs, torches), a few weapons and
pieces of armor, and arrows. Fairly often it also holds runite gear: a helmet or boots in 6% of chests, platelegs in
4.5%, a platebody in 4%, a sword in 6% and an axe in 4%. More rarely it holds one of these, none of which ever wears
out:

- **Dark bow.** Looses two arrows at once, using up two (one if that is all you have), and each hits much harder than a
  bow's. Both land, even on the same target.
- **Godsword blade.** Useless alone. Buy the hilt of your team's god at your armory (Tier III, 300 gold) and put the two
  together in a crafting grid to make a godsword, which hits for 12, to a runite sword's 7:
  - **Zamorak godsword** sets whoever it hits alight.
  - **Saradomin godsword** heals you by 5% of the damage it deals.
  - **Bandos godsword** hits for 14.
  - **Armadyl godsword**: one blow in eight lands half again as hard. The hilt is sold at Armadyl's armories, and also
    found in ruin chests (1.5% of them).
- **Armadyl crossbow.** Shoots arrows as a bow does, but winds to full power in half a bow's time, and its arrows hit
  twice as hard as a bow's (found in 2% of chests).
- **Prayer book.** While you carry it you have 20 prayer points, shown as stars above your hunger bar. Click with the
  book to put your protection prayer up or take it down; hold the button to switch between Protect from Melee,
  Missiles and Magic, and let go on the one you want. A prayer takes three quarters off hits of its style, as a hero's
  does, and drains a point for every 6 seconds it is up. Stand by your team's chaos temple, monastery, Bandos temple or temple
  of Armadyl to fill your points up again. You come back from death with them full. While your prayer is up, its icon shows
  over your head for everyone to see, as a hero's does, and over your body while you command from the RTS view.
- **Dragon scimitar.** Hits for 9.
- **Zamorak staff.** Right-click to cast a fire strike, once a second. The only way to get one outside a Zamorak team.
- **Dragon armor**: full helm (with white horns), platebody, platelegs and boots, drawn red. A full suit has 23 points
  of armor, to runite's 20. Each piece also takes a quarter of every knockback away, so a full suit is never knocked
  back; each piece of runite armor takes a tenth.
