# Create Railgen field guide

[Back to the README](../README.md) · [Trains](#trains) · [Railway map](#railway-map) · [Commands](#commands) · [Development](#development)

## How the railway is built

![A central station between two tunnels in the snow](screenshots/mountains.jpg)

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
  clear of the villages the world will have.
- **Engineering** around the track: a ballast bed with a cess beside it, on embankments with sloped sides and in
  cuttings open to the sky whose sides slope up to the ground, steeper in rock. The slopes are covered again with
  the ground they were made in (grass, sand, snow, terracotta), soil that would stand too high gets a retaining
  wall, and a cave under the bed is crossed on a small masonry bridge. The line is built as the map shows it: every
  stretch of bridge and tunnel of the plan, and nothing shorter.
  - **Bridges** are chosen for what they cross: a masonry slab over a stream, a timber trestle over a dry dip, a
    viaduct of low arches over a narrow river or a long shallow valley, round arches on tall piers over a deep one,
    a deck on girder towers over wide water and gorges, and a through truss where the track crosses wide water
    straight and level. Piers stand at equal distances between the two abutments, arches are whole where the track
    climbs over them, and a span too low for an arch over dry ground is built as a wall. Railings end in lit
    pillars, bridges with only a short stretch of ground between them are built as one, and a bridge that reaches
    the end of its line is of masonry, like the bridge of the line that runs on from there.
  - **Tunnels** are vaulted and lined, with a rib every eight blocks and lanterns at every second rib; each mouth
    has a portal with a headwall, pilasters and wing walls. Where a tunnel crosses a cave its lining stays closed
    and its ribs stand on the cave's floor.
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

## Trains

![Looking down the carpeted aisle of the Colossus](screenshots/coach.jpg)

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
Settings, also under Mods → Create Railgen → Config in game, in `config/create_railgen-common.toml`:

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

The map's settings, also under Mods → Create Railgen → Config in game, in `config/create_railgen-client.toml` of each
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
gamescope --backend headless -W 1280 -H 720 -w 1280 -h 720 -- ./gradlew runTour
```

`run/selftest/world` has to be deleted before `runSelftest` to test a fresh world. Close the game before building, or the
jar in the test instance stays locked and cannot be replaced.
