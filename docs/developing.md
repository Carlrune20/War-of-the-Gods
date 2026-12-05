# Developing

- [Building and running](#building-and-running)
- [Tests](#tests)
- [Continuous integration](#continuous-integration)
- [Versions and releases](#versions-and-releases)
- [Generated assets](#generated-assets)
- [Editing models in Blockbench](#editing-models-in-blockbench)

## Building and running

The project is built with the [GTNH ExampleMod](https://github.com/GTNewHorizons/ExampleMod1.7.10) Gradle setup
(RetroFuturaGradle). Gradle needs JDK 25 to run, and it finds or downloads the JDKs it needs.

```
./gradlew build        # jar in build/libs
./gradlew runServer    # dev dedicated server in run/server
./gradlew runClient    # dev client
./gradlew test         # unit tests, see below
```

## Tests

Unit tests live in `src/test/java` and run with JUnit 5:

```
./gradlew test
```

They cover the logic that does not need a running game:

| Test | What it checks |
|---|---|
| `BridgeLineTest` | Bridge pieces run straight along the longer axis, from the first point, and are capped in length. |
| `WallLineTest` | Walls get posts at ends and turns, close gaps beside obstacles with short segments, and skip pieces where something already stands. |
| `BuildingTypeTest` | Building ids and old names resolve, age and faction rules, workers, housing, and upgrade timing. |
| `MarketTest` | Market fees, prices moving with each lot traded within their bounds, and drifting back over time. |
| `UnitKindTest` | Which units fight, worship or are heroes, that costs are sensible, the team colour to god mapping, and upgrade prerequisites. |
| `MapAreaTest` | Inside and outside the playable square, and the distance outside it. |
| `TerrainNoiseTest` | Terrain noise is repeatable per seed, stays in range, and changes smoothly. |
| `WebSessionsTest` | Login links work once, sessions expire and log out, and unknown tokens are refused. |
| `WebJsonTest` | The JSON messages sent to browsers have the right shape. |

The end-to-end checks are in the server smoke test described under [Continuous integration](#continuous-integration).

## Continuous integration

CI runs on every push and pull request to `master` or `main`, and can be started by hand from Actions > Build and test
> Run workflow. A pull request can be merged whether or not it passes. It:

1. checks formatting with Spotless
2. builds the models from their Blockbench files
3. builds the mod
4. boots a dedicated server and runs the smoke test, `.github/scripts/server-smoke-test.sh`

The smoke test boots the server eight times. Each boot checks the previous one:

- **Boot 1** sets up a game with `/rts` and saves it.
- **Boot 2** checks the game and its map came back from the save intact, then starts a new game to check that numbering
  continues and the old map is replaced.
- **Boot 3** checks the web map, units and buildings. It covers town centers, a worker building and working a farm, a
  barracks training warriors and archers, a storehouse, building health down to 0, a house, a tower, levels and
  upgrades, mining gold, an explosion, and the chop and torch orders.
- **Boot 4** checks that units and buildings come back after a restart. It also checks that a team losing its town
  center gets a countdown, and that a team with neither a town center nor workers is defeated, leaving a winner.
- **Boot 5** has the computer play a team. It checks the knights' fortresses, the archery range and stables, the gods'
  temples, the stone circle and the lesser demon, the quarry and trading at a market.
- **Boots 6 and 7** start a game on Forinthry and check that it comes back from the save as Forinthry.
- **Boot 8** is a load test: two armies of a hundred units march on each other's bases on a 512 map and fight, and
  `/rts perf` then prints where the tick time went. It runs twice, once on an attack move, where every unit finds its
  own way, and once marching in formation (`/rts units march`), where only each army's leader does. It fails only on errors; the numbers are for reading in the log.

Along the way, the web checks log in with a one-time link, serve the map's blocks, and stream live state over the
WebSocket.

## Versions and releases

The mod is in beta. Versions follow [Semantic Versioning](https://semver.org), `MAJOR.MINOR.PATCH`, and 1.0.0 is the
first full release. Until then every version ends in `-beta`, starting at `0.9.0-beta`. Release tags are the version
with a `v` in front: version `0.9.0-beta` is tag `v0.9.0-beta`.

- **MINOR** goes up for new features, such as a new unit, building, faction or command: `0.9.0-beta` to `0.10.0-beta`.
- **PATCH** goes up for a release with only fixes: `0.9.0-beta` to `0.9.1-beta`.
- **MAJOR** goes to 1 for the full release, `1.0.0`, which drops `-beta`. After that, MAJOR goes up for changes that
  break existing worlds or configs.

The version comes from git tags; nothing in the source needs editing. The release for tag `v0.9.0-beta` has
`warofthegods-0.9.0-beta.jar`, and the mod reports `0.9.0-beta`. Other builds name themselves after the last tag, the
branch, the number of commits since the tag and the commit, such as `v0.9.0-beta-main.4+1a2b3c4`, so a test jar is
never mistaken for a release.

To make a release, tag the commit on `main` and push the tag:

```
git checkout main && git pull
git tag -a v0.10.0-beta -m "0.10.0-beta"
git push origin v0.10.0-beta
```

A tag can also be made on GitHub from Releases > Draft a new release, by typing a new tag there and clicking
**Generate release notes**; the workflow then adds the jar and shader pack to that release. Either way, pushing the
tag runs `.github/workflows/release.yml`, which checks the tag is a version, builds the mod at the tag and publishes a
GitHub Release with the jar, the shader pack and a changelog made from the pull requests merged since the previous tag.
Releases with `-beta` are marked as pre-releases. To attach the files again to a tag's release, such as after a failed
run, start the workflow from Actions > Release > Run workflow and type the tag. Pull requests labelled `feature` or `enhancement`, or `bug` or `fix`, get their own headings in
the changelog (`.github/release.yml`); the rest go under Changes.

## Generated assets

Much of the mod's art is generated by the scripts in `tools/`. Run them again after changing their inputs.

- **Structures.** `tools/structures/generate.py` draws the building schematics into
  `assets/warofthegods/structures/<faction>`, and from `tools/structures/wilderness.py` Forinthry's ruins into
  `structures/forinthry` (in a few variants each, the smaller ones with cobwebs too; the graveyards are laid out at
  random, six of each size; a bandit camp is pieces, `camp_*`, that `ForinthryRuins` sets round a fire; and the
  three old fortresses go into the world a chunk at a time as Forinthry is generated). `render.py` draws any schematic
  with Minecraft's block textures, for a look at it.
- **Textures.** `tools/textures/generate.py` makes the skins and small icons, and `tools/textures/blocks.py` the block
  textures, with Forinthry's charred ground from `tools/textures/wilderness.py`. The resource and tool icons are copied
  from the Minecraft 1.7.10 client jar.
- **Unit looks.** `tools/textures/looks.py`, also run by `tools/textures/generate.py`, draws eight looks each for
  the workers of every god (Bandos's slaves, Armadyl's followers), Saradomin's and Zamorak's warriors and archers, and
  the blue and dark wizards: the kind's skin with another face, hair, beard, hat or hood and shade of clothes, written
  as `<faction>_<kind>_1.png` to `_8.png`. A blue wizard's look also gets its pointed hat, `models/wizard_hat.json`
  with `textures/models/wizard_hat_<n>.png`, gold-trimmed or plain. A unit picks a look at random when it is trained.
  `UnitLooks` says which kinds have looks and how many; `UnitLooksTest` checks the skins are there.
- **Action icons.** `tools/textures/actions.py` draws the square icons on the build, train and upgrade buttons. Each
  building is drawn from its level 1 structure with Minecraft's block textures. Each unit's face comes from its skin,
  and each upgrade gets an item or block.
- **Box models.** `tools/models/generate.py` makes the lesser demon, Zamorak's staff and Silverlight, and from
  `tools/models/artifacts.py` the three godswords, the dark bow (at rest and drawn back to each of its three stages) and the dragon scimitar. It writes each model's parts
  as JSON into `assets/warofthegods/models`, its texture into `textures/models`, and for the staff and Silverlight an
  icon drawn from its model (the artifacts' icons are RuneScape's own pictures). `--preview DIR` draws each one as the game does.
- **Bandos's creatures.** `tools/models/creatures.py`, run by `tools/models/generate.py`, makes the goblin, hobgoblin,
  ork, ogre and General Graardor. Each is one model, with a texture and team mask for every unit kind that wears it
  (`textures/models/<kind>.png`): the goblin is worn by goblins, axe-throwers, priests, the spirits and the
  three sergeants. Edited in Blockbench, a creature's `.bbmodel` holds the look
  of the kind named like it (the goblin's, the ork's). The other kinds' textures are left as they are, so moving
  or resizing a box means repainting them too.
- **Forinthry's creatures.** `tools/models/wild.py`, also run by `tools/models/generate.py`, makes the ghost, hill
  giant, hellhound, red spider, gargoyle, dragon and bandit. Their textures are painted one texel to the model's unit,
  as vanilla's are (`RES` in `wild.py`; `Model(..., res=n)` in `boxmodel.py` would paint them finer, and the JSON
  still gives the texture's size in units, so the game draws a finer texture the same way). The dragon has one texture per colour (`dragon.png` is the red one, then
  `dragon_blue`, `dragon_green` and `dragon_black`). In game they are `EntityWildMob`s of a
  `WildKind`, drawn by `RenderWildMob`.
- **Glowing eyes.** The ghost's, hellhound's, gargoyle's and dragons' eyes are an `eyes` part of their models that
  glows. The demons', the centaur's and Sagittare's eyes are painted on their faces, so `tools/textures/eyes.py` finds
  them by their colour and writes a texture of just the eyes beside each (`lesser_demon_eyes.png`,
  `<faction>_sagittare_eyes.png`, orange). The build runs it after the Blockbench import, so a repainted face keeps
  its glowing eyes. In game, `Glow` draws the eyes again over the model at full brightness, as Minecraft draws a
  spider's eyes, and with OptiFine's shaders on through the pack's `gbuffers_spidereyes` program, which can make them
  bloom.

## Editing models in Blockbench

The lesser, greater and black demon, the centaur, the White Knight, Black Knight, Elite Black Knight and Justiciar,
Zamorak's staff and Silverlight can be edited by hand in [Blockbench](https://www.blockbench.net/). It is free, on the
desktop or in the browser. Each is in `tools/models/blockbench/` as a `.bbmodel`, with its texture (and team mask, where
it has one) inside it.

1. **Edit.** Open the `.bbmodel` in Blockbench.
   - Each group is a part, turning about its pivot. Keep the names of the parts the game moves: legs, arms, head, jaw,
     tail, the greater and black demons' `left_wing`, `right_wing` and their `_tip`s, and the knights' `head`, `body`,
     `right_arm`, `left_arm`, `right_leg`, `left_leg`, `cape`, `skirt_front` and `skirt_back`. New groups simply stand
     still.
   - Every cube must be in a group. A cube turned on its own becomes a part of its own in the game, which stays still
     while the rest moves.
   - Group cubes only with cubes from the same group. Blockbench puts a new group inside the last cube's group, so cubes
     from elsewhere take on its turn.
   - A group whose name ends in `_glow` glows in the dark.
   - A demon's or the centaur's eyes glow where they are painted: keep a demon's eyes bright red, and the centaur's
     whites white, and `tools/textures/eyes.py` finds them.
   - The second texture, `NAME_team.png`, is where the team's colour goes. A knight's texture is his unit's 64x64 skin,
     which goes to both gods' teams. His `plume` group, and everything in it, is drawn in his team's colour over white.
2. **Save.** Use File > Save Model, keeping the name, and put the file back in `tools/models/blockbench/`. For example,
   upload it in a pull request on GitHub. The build turns it into the mod's model, texture and icon, so the jar that
   the pull request builds has the change.
3. **Preview without building.** Run
   `python3 tools/models/blockbench.py import --into <resourcepacks>/wotg/assets/warofthegods`, with a `pack.mcmeta` in
   `<resourcepacks>/wotg/`. Turn that pack on, then press F3+T. Models and textures are read again from resource packs
   on every reload.

`python3 tools/models/blockbench.py import` writes the models into the mod's own assets. Once a `.bbmodel` has been
edited, `tools/models/generate.py` leaves that model alone. To make it from the generator again, delete the `.bbmodel`.
The greater and black demons are only made in Blockbench. Likewise, `tools/textures/generate.py` leaves alone a knight's
skin painted in Blockbench. After editing a demon, run `python3 tools/textures/actions.py` to draw its head icon again.
