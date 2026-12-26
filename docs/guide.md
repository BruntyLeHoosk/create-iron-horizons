# Create: Iron Horizons field guide

[Back to the README](../README.md) · [Trains](#trains) · [Railway map](#railway-map) · [Commands](#commands) · [Development](#development)

## How the railway is built

![A tall arch viaduct with rings of dressed stone among the pines](images/arches.webp)

- **Stations** sit near the middle of 1024×1024 cells, one to a cell, in five kinds; the big ones are rare. A cell
  whose middle is sea, lake or rough ground has none:
  - *halts* (most common): a platform under a canopy with seats, bins, plants, lamps, banners and name boards,
    and a station house with a ticket office: a cottage, a two-storey house, a chalet or a cottage with a clock
    tower; some have a waiting shelter, a garden or a water tower;
  - *central stations*: three platform tracks with island platforms under a vaulted glass hall, boards naming
    the station and the tracks of each platform, a concourse with a ticket office, a café and a clock tower, and
    a signal box;
  - *terminals* (rare): five platform tracks under a great train shed of girder ribs and glass, a three-storey
    terminal with corner towers and a clock tower, a hall with ticket counters, a café, newsstands and
    chandeliers, a square with a fountain and market stalls, and a goods depot;
  - *yards*: a passing loop and sidings, a goods shed, a loading dock, containers under a gantry crane and a
    water tower;
  - *abandoned stations*: a halt fallen in from a corner beside a derelict yard of broken sidings, a wrecked
    wagon and a collapsing warehouse, overgrown where the climate allows.
  Each station is built in one of fifteen styles picked from its biome and seed, each with its masonry, wood
  and two colours that come back on awnings, banners, seats and doors: brick, slate, industrial, timber,
  alpine, gothic, sandstone, badlands, savanna, jungle, cherry, swamp, coastal, mushroom and deco. Every
  platform track has a named Create station; names say what kind of station it is and repeat only 48 cells
  apart east to west and 36 north to south.
- **Routes** connect every station to the stations of the cells east, west, north and south of it. They follow
  valleys and avoid lakes where they can (A* over the generator's terrain), go around a mountain rather than through
  it where that is the shorter work, climb with gentle ramps, and turn with 45° curves. Stations and routes keep
  clear of the villages the world will have where they can.
- **Engineering** around the track: a ballast bed with a cess beside it, on embankments with sloped sides and in
  cuttings open to the sky whose sides slope up to the ground, steeper in rock. The cess, the slopes and the faces
  of cuttings take the surface of the land around them (grass, sand, snow, clay), so a slope in the snow stays
  white; soil that would stand too high gets a retaining wall, and a cave under the bed is crossed on a small
  masonry bridge. The line is built as the map shows it: every stretch of bridge and tunnel of the plan, and nothing
  shorter.
  - **Bridges** are chosen for what they cross: a masonry slab over a stream, a timber trestle over a dry dip, a
    viaduct of arches on slender piers over a narrow river or a long shallow valley, wide arches on heavy piers over
    a deep one, a deck on girder towers over wide water and gorges, and a through truss where the track crosses wide
    water straight and level. Piers stand at equal distances between the two abutments. An arch rises as high as the
    ground or the water under the middle of its span leaves room, so it stays open from pier to pier, and a span too
    low for an arch over dry ground is built as a wall. The rings of the arches, a string course under the parapet
    and a course where the arches spring are of the masonry's dressed stone, and each pier stands on a base. A
    girder deck that turns or climbs has plated sides that climb with the track by half blocks, and the piers under
    girders and trusses carry a cap and bearings. Railings end in a pillar on each side and carry a lantern on each
    side over a pier. Bridges with only a short stretch of ground between them are built as one, and a bridge that
    reaches the end of its line is of masonry, like the bridge of the line that runs on from there.
  - **Tunnels** are a vaulted tube with upright walls, haunches and a crown under a flat roof, the same on a curve
    or a diagonal as on an axis. A rib of the accent stands every eight blocks with a lantern under the crown, a walk
    of slabs runs along each wall over the ballast, and a refuge niche opens every 40 blocks in alternate walls. Each
    mouth has a portal: a ring of the accent round the opening with a keystone, a headwall with a string course under
    its coping between two pilasters, and wing walls that step down into the cutting. Where a tunnel crosses a cave
    its lining stays closed and its ribs stand on the cave's floor.
  - **Materials** follow the land: sandstone and acacia in deserts, red sandstone in badlands, mossy stone and dark
    oak under dark forests and in swamps, deepslate and spruce in the snow, brick, andesite and oak elsewhere. A
    bridge or a tunnel is of one masonry and one timber from end to end. The track lies in gravel, and in dark tuff
    through snow and mountains, away from the stations.
  - Water and lava the works would let out are walled off, and trees along the line are felled.
- **Along the line**: lamp posts every 48 blocks, mile posts, a signal post before each station, and fences where
  the line runs level through grass; lineman's huts, signal cabins and tool sheds in the style of the biome they
  stand in, ruined houses and warehouses, and derelict sidings with wrecked wagons, with loot.
- The track is ordinary Create track. It joins Create's train graph as chunks load, so trains can run on it right
  away, and players can extend or rebuild it. Broken sidings are not connected; repair them to use them.

Only newly generated overworld chunks get track; an existing world gets the network in the areas explored from
now on.

## Installation

The mod needs Minecraft 1.21.1, NeoForge 21.1.219 or newer and Create 6.0.10 or a newer 6.0 release. Put the jar
from the [releases](https://github.com/BruntyLeHoosk/create-railgen/releases) (not the `-sources` one) into the `mods`
folder next to Create, on the server. Install it on each client that needs the railway map, too.

The network is planned from the world seed by rules that have versions, and a world keeps the version it was begun
with: after an update of the mod, newly generated chunks still get track that meets the track generated before. Better
stations and routes of newer rules appear only in worlds begun with them, or in a world the mod is added to. A world
cannot be opened with a version of the mod older than its rules; the mod stops the server then instead of cutting the
lines. The stations and earthworks a newer version builds do reach the newly generated chunks of an older world, so a
station generated partly before an update and partly after it shows both looks where they meet.

### C2ME

The mod runs beside [C2ME for NeoForge](https://modrinth.com/mod/c2me-neoforge), tested with
`0.4.0-alpha.0.124+1.21.1` on its default settings. C2ME generates chunks on every processor core, and several
chunks of a line at once. The mod plans the same network with it. On the test world's seed the terrain it reads from the generator and
the plans of all three versions of the rules have the same fingerprints with C2ME as without. On two other seeds the
terrain samples differ slightly, but the plans of all three versions are still the same. So it can be added to a
world that already has a railway, and taken out again; should a route ever come out differently, the only trace is
a seam where newly generated chunks meet old ones. The self test, its repair mode and the train test pass with
it, and the track of the test world is block for block the track built without it.

In one test at render distance 12, on a processor with 16 threads, the chunks in view of a player joining a new world
were there after 5 seconds instead of 16, and the first train of the three ran after 20 seconds instead of 53. Flying
at 120 blocks a second the game generated 195 chunks a second instead of 46 and kept its 20 ticks a second, where
without C2ME it fell to 17.

C2ME is an alpha, so keep backups of a world it runs on. Its native maths module is built for Java 25 and turns
itself off on Java 21; nothing depends on it.

### Biomes O' Plenty

The mod runs beside [Biomes O' Plenty](https://modrinth.com/mod/biomes-o-plenty), tested with `21.1.0.14` and
the TerraBlender and GlitchCore it needs. Nothing of it is required: the mod picks a biome's climate from the common
biome tags, which Biomes O' Plenty fills in, and matches the biomes it leaves untagged by name. Lavender fields,
jacaranda glades, orchards and the mystic grove get flowery stations, wastelands badlands ones, volcanic plains and
rocky shrubland mountain ones, the wintry origin valley snowy ones, redwood forests taiga ones, the tropics jungle ones
and the Mediterranean forest savanna ones.

Lakes, ruined portals and the dirt its redwoods lay under their trunks can reach into the line from a
neighbouring chunk after the line was built. What they carve out of the bed, a bridge deck or a railing is put back
and what they leave over the track is cleared when the chunk is first loaded. The self test passes on its worlds.
Adding it to a world that already has a railway changes the biomes of new chunks, and so may change the routes planned
there: start a new world for it.

### TerraFirmaCraft

The railway is planned, built and run in a world of [TerraFirmaCraft](https://modrinth.com/mod/terrafirmacraft),
tested with `4.2.16`, which needs NeoForge 21.1.234 or newer. Nothing of it is required. This is a first step: the
track, bridges, tunnels, stations and trains work, but everything is built of vanilla blocks, the cess and station
yards are vanilla dirt, gravel and grass, every station has the temperate style, and the loot in stations is not
adapted to TerraFirmaCraft's progression. Create's own recipes in a TerraFirmaCraft world are a matter for the pack.

The planner reads the height TerraFirmaCraft's generator shapes its terrain around and takes water to stand at sea
level, where its seas, lakes and rivers are. It cannot see what the generator hollows out below that height: a cave
mouth, a sinkhole, or the water its aquifers leave in one above sea level, so a line may now and then cross such a
hollow on its bed.

Plants, bushes, loose rocks, twigs and boulders that reach into the space over the track from a neighbouring chunk are
cleared when the chunk is first loaded. TerraFirmaCraft lets gravel, dirt, sand and cobblestone slide; so that the
ballast stays on the bed where the track climbs, an andesite slab holds the block beside it against a landslide in a
world with TerraFirmaCraft, anywhere in that world. Its soil at the top of a cutting can still slide onto the slope
beside the track when something stirs it.

The self test passes in its worlds on three seeds and the train test passes. Long play in such a world, with its
collapses, snow and ice, has not been tested.

## Trains

![Looking down the carpeted aisle of the Colossus](images/coach.webp)

The mod runs Create trains of its own on the network nearest to the world spawn, each on a line of its own so they
never meet:

- **Regional trains** (2 by default): three cars, 33 blocks nose to tail, each train in a livery of its own: smooth
  sides in its colour, and a band around the windows, an apron and a roof that differ from train to train. A cab car
  at each end has a face in the train's colour between two headlights, over an apron around the coupler and under a
  dark windscreen that leans back to the front of the roof; the middle car carries the pantograph. Sliding doors
  open over a step at the platforms; inside are seats in the train's colour along the middle and light rods, and
  from the first seat you look over the driver's shoulder. The machinery hangs below the floor between the bogeys.
  They run along three stations in a row and back.
- **The Colossus**: an express of black riveted plate outlined in brass, on large bogeys under a roof of copper
  shingles. A power car at each end has a black nose with the headlight in its middle over brass buffers, a line of
  brass and a short copper hood up to the windscreen, brass grilles along the engine room and fans in the roof; a
  gangway leads from its doors through the engine room and up into the cab. Between them run three to seven coaches
  with seats, a carpet and lanterns, the middle one an observation car glazed to the roof and under a roof of glass.
  With three coaches it is 67 blocks long and fits every station; it takes more where the track beyond the station
  runs straight on. It calls at five stations in a row, there and back.

Trains are three blocks wide and nearly as wide inside: their walls are Create's copycat panels, which take the look
of any block and so carry the colours, with windows of glass trapdoors flush with them. A train stops with its first
bogey at the station's marker in the middle of the platform, so its leading cars stand at the platform and the rest
beyond it. A train already running when the mod is updated keeps the look it was built with; one built later, or in
place of one taken away, has the new look.

The mod generates the track of each line before it builds the train (a minute or two the first time), then builds
the train at one of its stations and gives it a schedule. A Create station stops trains bound one way only, so every
generated station has a second one of the same name two blocks west of it for the other way; stations generated by
an older version lack it, and the mod puts no train on lines through them. Trains taken away by players are replaced.
A train that Create's server config (`maxAssemblyLength`, `maxBogeyCount`) does not allow is not built, and
`/railgen trains` says why.
Settings, also under Mods → Create: Iron Horizons → Config in game, in `config/create_railgen-common.toml`:

| Setting | Default | |
|---|---|---|
| `trains.enabled` | `true` | run trains at all; off takes the mod's trains away |
| `trains.regional` | `2` | regional trains, 0–12 |
| `trains.colossus` | `true` | run the Colossus |
| `trains.dwellSeconds` | `15` | how long trains wait at a station |

Changes apply while the game runs. `/railgen trains` lists the trains and where they are.

## Railway map

Press **N** (rebindable under Options → Controls → Key Binds) or run `/railgen map` to open the map of the planned
network around you: drag to move, scroll to zoom, click a station for its details, its lines and their lengths. Lines
show bridges in blue and tunnels dashed; lines still being planned are dotted in gold. The grid marks the cells, and a
bar in the corner shows the scale. Pick *Journey from here* on one station and click another for the shortest journey,
highlighted with every stop and leg. Search finds the stations on the map by name; its last row searches the whole
network for the station of that name nearest to you. Operators can teleport to a station's platform from its panel
(*TP*), and anyone can copy its coordinates (*XYZ*). The map shows the plan, so it covers track that is not generated
yet; the server plans what the map needs on half its planning threads, leaving the rest to world generation, up to
32 cells (about 33 km) from the player. From the Nether the map shows where you would come out.

On the map, **Space** or **Home** centres it on you, **+** and **−** zoom, **WASD** or the arrows move it, **F** or
**/** searches (**Enter** takes the first station found, or searches the network), **L** shows the legend, **T** the
land, **Delete** clears the journey, a right click cancels a journey being picked, then the journey, then the selected
station, a double click centres a station, and **N** or **Esc** closes the map.

Under the network lies a sketch of the land you have seen, coloured like a vanilla map; **T** or the *Land* button
hides it. It is kept per world in `create_railgen/terrain/` of the game folder. Trains move on the map in their colours;
hover one for where it is heading, click it to follow it.

The map's settings, also under Mods → Create: Iron Horizons → Config in game, in `config/create_railgen-client.toml` of each
player's game:

| Setting | Default | |
|---|---|---|
| `map.showLand` | `true` | show the sketch of the land; **T** on the map switches it |
| `map.recordLand` | `true` | sketch the land around you while you play; off, the map shows only what was sketched before |
| `map.zoom` | `2600` | blocks across the map when it is first opened in a game, 300–20000; then it opens as it was left |

The map needs the mod in the player's game as well as on the server; everything else needs it on the server only.
Players with Create alone can join a server that runs the mod: the track, the stations and the trains are Create's and
vanilla blocks, and they can use the commands, where a station's *Map* button tells them where the station is.

## Commands

Names of stations complete with Tab. Station names in chat show their kind on hover and open the map on click. In the
Nether the commands other than `info` look at the overworld where you would come out, x and z times 8, and give
distances in the overworld.

- `/railgen` or `/railgen help` – the commands you may use; click one to type it.
- `/railgen map [station]` – the railway map, centred on a station if one is named. For a station beyond the map's
  reach, or in a game without the mod, it says where the station is instead.
- `/railgen nearest` – the closest station.
- `/railgen stations [radius]` – the stations around you, nearest first, with buttons to show them on the map, copy
  their coordinates and (operators) teleport.
- `/railgen info` – the cell you stand in, its station, the lines from it with their lengths, bridges, tunnels and
  heights, and the nearest track.
- `/railgen locate <station>` – where a station is.
- `/railgen route "<from>" "<to>"` – the shortest journey along the network, a stop a line with the length of the leg
  to it; a long journey keeps its middle stops on hover.
- `/railgen tp <station>` (operator) – teleport to a station's platform.
- `/railgen at <x> <z> map|tp <station>` – the same for the station of that name nearest to x, z in the overworld.
  Names repeat across the world, so the links in chat and on the map use it to act on the station they show.
- `/railgen trains` – the trains the mod runs, their lines and where they are.
- `/railgen stats` (operator) – what the planner and the graph builder are doing.
- `/railgen regraph` (operator) – joins all generated track to Create's graph again, the loaded chunks at once and
  the others as they load: for a world whose Create track data was lost or reset while the track stayed. The mod does
  this by itself when the world starts with no graph at all, and gives the stations their planned names again. Track
  that players laid in chunks without generated track joins again only as they place or break it, and a portal joins
  again on its own.
- `/railgen selftest [repair]` (operator) – generates the station nearest to spawn with its routes, checks every
  track block, the curves, that the stations are connected on Create's graph and named, and how each route sits
  in the terrain: nothing in the loading gauge, no hill left hanging over open track, no raw face beside the cess,
  no girder standing dry in water; it counts railing posts left unjoined. It writes route maps and sheets of
  cross-sections into `railgen-selftest/` in the server directory.

## Development

```
./gradlew test          # unit tests: the planner, station names, train lines, chat text and the language files
./gradlew runServer     # dedicated server in run/server
./gradlew runSelftest   # dedicated server on a fresh world in run/selftest, runs the self test and exits
./gradlew runSelftest -PselftestMode=repair   # loads every chunk alone first, then checks the graph is joined
./gradlew runSelftest -PselftestAt=1412,-417   # tests the station nearest to that point instead of to spawn
./gradlew runSelftest -PselftestMode=crash    # ends like a crash: chunks saved, Create's graph not, and every second station
                                              # of a chunk left out of its records as version 0.1.0 did; run runSelftest
                                              # again on that world
./gradlew runSelftest -PselftestMode=survey   # plans 11x11 cells around spawn by every version of the planning rules
                                              # without generating them, and writes tables of what the stations and
                                              # routes are like and what planning costs, with an overview image, into
                                              # run/selftest/railgen-selftest/survey-*
                                              # the fingerprints at the end of a table are the same in
                                              # two runs that were given the same terrain and planned the
                                              # same network: run it with and without another mod to see
                                              # whether that mod changes either
./gradlew runSelftest -PselftestMode=survey -PsurveySeeds=1,2,3 -PsurveyCells=7 -PsurveyVersions=2
                                              # for other seeds, a smaller square, one version of the rules only
./gradlew runSelftest -PselftestMode=styles   # builds a station of every kind in every style near spawn, without the
                                              # routes, checks them like the self test and writes their images and a
                                              # tour of them for runTour
./gradlew runSelftest -PselftestMode=styles -PshowStyles=brick,slate -PshowKinds=halt,mega   # only these
./gradlew runSelftest -PselftestMode=styles -PshowKinds=halt -PshowNatural=true   # only stations whose own biome
                                              # chose their style, looked for further from spawn
./gradlew runTraintest  # dedicated server in run/traintest: draws the trains, waits until each carries every block
                        # of its design and has gone round its line and a crashed one is replaced, writes a tour of
                        # the trains for runTour, and exits
./gradlew runSelftest -Pport=25601                  # the dedicated servers on another port than 25565
./gradlew runSelftest -Pc2me                        # any run with C2ME beside the mod, in the version that
                                                    # gradle.properties names; C2ME is never part of the jar
./gradlew runTour       # a copy of the self test world in run/saves/railgen-tour: flies through the camera stops the
                        # self test wrote, saving run/screenshots/tour-*.png, then quits
./gradlew runTour -PtourFile=<path>                 # another tour: lines of "name x y z yaw pitch"
./gradlew runTour -PtourWorld=run/traintest/world -PtourFile=run/traintest/railgen-traintest/tour.txt
                        # the trains of the train test: each at a platform from outside and inside, and running, then
                        # every livery side by side
./gradlew runClient
./gradlew runClient -PquickPlay=<world>             # straight into a single player world in run/saves
./gradlew runClient -PquickPlay=<world> -PdevShots  # walks through the map and the commands, the commands and
                                                    # the station panel again in Czech, saving screenshots into
                                                    # run/screenshots, then quits
./gradlew build         # tests, then the jar and the sources jar in build/libs; also copies the jar into the
                        # CurseForge instance "Create Railgen Test", if it exists
./gradlew build -PtestInstance=<instance folder>   # another instance
```

Every push and pull request is built and tested on GitHub Actions; the run's artifacts hold the jars, versioned with
the commit (`0.1.0+1a2b3c4`) so that they are never taken for a release. To release a version:

1. set `mod_version` in `gradle.properties` to it, commit and push;
2. tag that commit with `v` and the version, and push the tag: `git tag v0.2.0 && git push origin v0.2.0`.

The workflow stops if the tag does not match `mod_version`. Otherwise it publishes the jars as a GitHub release, with
the subjects of the commits since the previous tag above GitHub's generated notes.

The self test writes `railgen-selftest/tour.txt`: two overviews, a platform and the entrance of every station it
generated, and the bridges, tunnels, embankments, cuttings, a straight, a curve and the huts, ruins and spurs of its
routes. The tour shows them at noon in spectator mode without the HUD and without sound. Without a display, or to keep
the window off the desktop, run it in a headless compositor:

```
ALSOFT_DRIVERS=null gamescope --backend headless -W 1280 -H 720 -w 1280 -h 720 -- ./gradlew runTour
```

`run/selftest/world` has to be deleted before `runSelftest` to test a fresh world. Close the game before building, or the
jar in the test instance stays locked and cannot be replaced.

### Screenshots and the promo video with shaders

The gallery of the README and the promo video are shot with shaders. On Linux, with Java 21, Bash, curl, sha256sum,
gamescope and ffmpeg installed, run from the repository root

```sh
bash gradle/promo.sh          # screenshots of docs/promo.txt into run/shaders/screenshots
bash gradle/promo.sh film     # films docs/film.txt into run/shaders/film and cuts the video and the teaser
bash gradle/promo.sh cut      # cuts the video and the teaser again from the shots filmed last
```

The first run makes a train test world on port 25630 with seed `-3239557746092917663`, which later runs reuse. Move
`run/traintest` aside first to keep another world there, and to shoot again after the generator or the trains change.
Each run waits for at least 9 GiB of available memory before it starts the server or the client.

`-Pshaders` gives `runTour` and `runClient` a game directory of their own, `run/shaders`, and 1920×1080 for the tour.
[The setup script](../gradle/shaders.sh) downloads Iris, Sodium and the shader pack into it and checks them against
pinned SHA-256 hashes: [Iris 1.8.12](https://modrinth.com/mod/iris/version/1.8.12%2B1.21.1-neoforge) and the
[Sodium 0.6.13](https://modrinth.com/mod/sodium/version/mc1.21.1-0.6.13-neoforge) it needs, both NeoForge builds for
1.21.1, and [Complementary Reimagined r5.7.1](https://modrinth.com/shader/complementary-reimagined/version/836bPNGo),
whose licence (Complementary License Agreement 1.6, section 1.1(b)) allows content made with it. With the pack on,
Flywheel falls back to its `off` backend and Create draws the trains without instancing. The shader mods, the pack and
the classes of `src/promo` stay out of the jars; `./gradlew build` makes the same jar with and without `-Pshaders`.

[The camera stops](promo.txt) of the screenshots, one to a line:

- `name x y z yaw pitch`: the eye and its angles in degrees.
- `name @number a h s ta th ts [moving]`: at a train, `@0` the Colossus and `@1`, `@2` the regional trains. The
  triples are the camera and the point it looks at, in blocks along the train, above the track and to the right. The
  camera waits for the train to stand at a station, or rides beside it with `moving`.
- `!parade x y z` builds every livery and the shortest and longest Colossus on a floor there.
- A stop named `map-centre` opens the railway map with its legend after its shot, and the next, `map`, shoots the
  map and closes it.

The tour sets a morning light, a 58° field of view and Sodium's Flawless Frames mode, so that no frame is taken with
holes in the scenery.

[The film](film.txt) is a list of shots, each with keys the camera runs through on a smooth spline:

- `time`, `dwell` and `rate`: the time of day, the seconds the trains stand at stations, and how many ticks a second
  the game runs while a shot rolls. The game runs slowly so that every frame is drawn in full; a frame is taken each
  thirtieth of a second of game time and piped to ffmpeg, so trains run at their real speed in the video.
- `shot name seconds [train x y z lead]`, then keys `x y z yaw pitch` or `x y z tx ty tz` (the point the camera looks
  at), spread evenly over the shot. With `train`, the shot waits until a running train would reach the point in
  `lead` seconds.
- `map name seconds`, then keys `x z pixelsPerBlock`: the railway map, panned and zoomed.

Before a shot the camera visits the places along it so that the land is there and drawn. `cut` joins the shots with
short dissolves, puts the title over the first and the release at the end, and writes
`run/shaders/film/iron-horizons-<version>-promo.mp4` at about 19 MB and `docs/images/teaser.webp`; `VERSION=<version>`
names another release. Look through the shots and the screenshots before you replace the gallery: trains, trees and
light can hide a subject even when everything has loaded.
