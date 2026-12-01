# Create Railgen

NeoForge 1.21.1 addon for Create 6.0.10+ that generates a connected railway network while the world generates.

- **Stations** sit near the middle of every 1024×1024 cell, in five kinds; the big ones are rare:
  - *halts* (most common): a platform under a canopy with seats, bins, plants, lamps and name boards, and a
    station house with a ticket office: a cottage, or a two-storey house with a waiting shelter; some have a
    water tower;
  - *central stations*: three platform tracks with island platforms under a vaulted glass hall, boards naming
    the station and the tracks of each platform, a concourse with a ticket office, a café and a clock tower, and
    a signal box;
  - *terminals* (rare): five platform tracks under a great train shed of girder ribs and glass, a three-storey
    terminal with corner towers and a clock tower, a hall with ticket counters, a café, newsstands and
    chandeliers, a square with a fountain, and a goods depot;
  - *yards*: a passing loop and sidings, a goods shed, a loading dock, stacked freight and a water tower;
  - *abandoned stations*: a halt fallen into ruin beside a derelict yard of broken sidings, a wrecked wagon
    and a collapsing warehouse.
  Each station is built in a style picked from its biome and seed: brick and copper, slate, industrial
  andesite, timber, dark gothic, or sandstone in deserts and badlands. Every platform track has a named Create
  station; names are unique and say what kind of station it is.
- **Routes** connect every station to its neighbours east, west, north and south. They follow valleys and avoid
  lakes where they can (A* over the generator's terrain), climb with gentle ramps, and turn with 45° curves.
- **Engineering** around the track: ballast on embankments, cuttings, and five kinds of bridge picked per
  route: steel trestles of Create girders with andesite railings, through truss bridges with cross bracing on
  casing piers, masonry viaducts, tall viaducts of round arches, and timber trestles. Tunnels are vaulted, with
  portals, lined in the route's masonry and lit on some routes. Water and sand next to the cleared gauge are sealed off, and trees
  along the line are felled.
- **Along the line**: lineman's huts and abandoned buildings in varied materials, and derelict sidings, with
  loot.
- The track is ordinary Create track. It joins Create's train graph as chunks load, so trains can run on it right
  away, and players can extend or rebuild it. Broken sidings are not connected; repair them to use them.

Only newly generated overworld chunks get track; an existing world gets the network in the areas explored from
now on.

## Commands

- `/railgen nearest` – the closest station, its kind and a clickable teleport command.
- `/railgen selftest` (operator) – generates the station nearest to spawn with its routes, checks every track
  block, the curves, that the stations are connected on Create's graph and named, and writes route maps into
  `railgen-selftest/` in the server directory.

## Development

```
./gradlew test          # planner unit tests
./gradlew runSelftest   # dedicated server on a fresh world in run/selftest, runs the self test and exits
./gradlew runSelftest -PselftestMode=repair   # loads every chunk alone first, then checks the graph is joined
./gradlew runClient
./gradlew build         # also copies the jar into the CurseForge instance "Create Railgen Test", if it exists
./gradlew build -PtestInstance=<instance folder>   # another instance
```

`run/selftest/world` has to be deleted before `runSelftest` to test a fresh world. Close the game before building, or the
jar in the test instance stays locked and cannot be replaced.
