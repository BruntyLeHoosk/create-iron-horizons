# Create: Iron Horizons

![Create: Iron Horizons](docs/images/hero.webp)

https://github.com/user-attachments/assets/3624522d-1609-4d89-acab-ff5a1471ab93

**Follow the rails home, or build a branch to your factory.** Iron Horizons lays a railway as you explore the Overworld. The tracks join Create’s train network as chunks load. Near spawn, scheduled trains shuttle between named stations.

[Download 0.4.1](https://github.com/BruntyLeHoosk/create-railgen/releases/tag/v0.4.1) · [Installation](#installation) · [Field guide](docs/guide.md) · [Changelog](CHANGELOG.md)

For a first ride, run `/railgen trains` and pick a station on an active line. Give the first trains time to arrive while Iron Horizons generates their routes. You get **15 seconds** to board at each stop by default. On the Colossus, look for the observation car with the glass roof.

## Along the line

| A regional train in the snow | Out of a tunnel, into a halt |
|---|---|
| ![The face of a red regional train between two headlights at a snowy station](docs/images/regional.webp) | ![A white and blue regional train at the platform, with a tunnel portal behind it](docs/images/regional-two.webp) |
| **Twelve liveries** | **The Colossus** |
| ![Regional trains in their liveries side by side, each with its face between two headlights](docs/images/liveries.webp) | ![The black and brass front of the Colossus at the platform of Heathermoor Yard](docs/images/colossus.webp) |
| **Inside a Colossus coach** | **Arches as high as the valley** |
| ![Lanterns above the red carpet in a Colossus coach](docs/images/coach.webp) | ![Tall round arches of a viaduct with rings of dressed stone among the pines](docs/images/arches.webp) |
| **On girders** | **Across the water** |
| ![A deck on steel girder towers crossing a river gorge](docs/images/girder.webp) | ![A steel through truss on stone piers over a river](docs/images/truss.webp) |
| **Into the hillside** | **Under the ridge** |
| ![A brick portal with a ring of stone and a keystone over the mouth of a tunnel, wing walls stepping down beside the track](docs/images/portal.webp) | ![Lanterns under the ribs of a vaulted brick tunnel](docs/images/tunnel.webp) |
| **Glenridge Halt** | **Craneridge Central** |
| ![A pink station among cherry trees](docs/images/cherry.webp) | ![Morning sun between the platforms under a glazed hall](docs/images/central.webp) |
| **A terminal** | **In the desert** |
| ![A terminal with corner towers over its square, market stalls and lamps](docs/images/terminal.webp) | ![An orange and white awning and a water tower at a halt in the desert](docs/images/desert.webp) |
| **On the grassland** | **Over a frozen river** |
| ![A small halt by a fence on the grassland, sidings beyond it](docs/images/grassland.webp) | ![A low viaduct of stone arches over a frozen river under a snowy hill](docs/images/snow.webp) |

*Captured in game with [Complementary Reimagined](https://www.complementary.dev/reimagined/). Shaders are optional.*

## Features

- **Two kinds of service.** By default, two three-car regional trains each shuttle between three stations. There are 12 regional liveries. The Colossus calls at five stations. It pulls 3–7 coaches depending on the available straight track and Create’s limits.
- **Trains built from Create’s parts.** Their walls are Create’s copycat panels in the colours of the livery, with windows flush in them. A regional train has a face in its colour between two headlights and a windscreen that leans back. The Colossus is black riveted plate outlined in brass, with a black nose under a line of brass.
- **Five kinds of station.** Find small halts, freight yards, vaulted central stations, rare five-track terminals and abandoned stations. The planner looks for sites clear of villages and rivers wherever the terrain allows.
- **Six kinds of bridge.** Short slabs span streams, timber trestles cross dry dips and masonry viaducts carry the line on low or tall arches. Look for girder towers over deep valleys and through trusses on straight, level crossings over wide water. Arches rise as high as the ground under them allows, with rings of dressed stone, and girder decks on ramps and curves have plated sides.
- **Vaulted tunnels.** Each mouth has a portal with a ring round the opening, a keystone, pilasters and wing walls that step down into the cutting. Inside, ribs every eight blocks carry a lantern each, and refuge niches open in alternate walls.
- **Local colours.** Fifteen station styles suit different landscapes. Along the line, look for sandstone and acacia in deserts, mossy masonry in swamps and dark tuff ballast in snow. The slopes of embankments and cuttings take the surface of the land around them.
- **Places to explore.** Lamp posts, mileposts, fences and decorative signals lead to trackside huts and ruined sidings. Chests can hold small supplies of food, coal and track, with the occasional rarer Create part.

## Installation

1. Install **Minecraft Java 1.21.1**, **NeoForge 21.1.219 or later for 1.21.1** and **Create 6.0.10**. Iron Horizons also accepts later 6.0.x builds.
2. Put [the Iron Horizons JAR](https://github.com/BruntyLeHoosk/create-railgen/releases/tag/v0.4.1) in `mods/` alongside Create. Skip the `-sources.jar`.
3. Start a world or head into new terrain. **Only newly generated Overworld chunks get track.** Existing worlds keep their [original planning rules](docs/guide.md#installation) across updates, and trains already running keep the look they were built with.

For multiplayer, install Iron Horizons on the server. **Players with Create alone can join**, ride trains and use chat commands. Players who want the interactive map also need Iron Horizons on their client.

## Compatibility

Iron Horizons runs beside **[C2ME for NeoForge](https://modrinth.com/mod/c2me-neoforge)**, which generates chunks on every processor core. It is tested with C2ME `0.4.0-alpha.0.124+1.21.1` on its default settings. On the three seeds tested the network was planned the same with it as without, so C2ME can be added to a world that already has a railway; keep a backup, as C2ME is an alpha. See [what was tested](docs/guide.md#c2me).

**[Biomes O' Plenty](https://modrinth.com/mod/biomes-o-plenty)** is supported, tested with `21.1.0.14`: stations and line materials follow the climate of its biomes. It is optional; the mod runs the same without it. See [Biomes O' Plenty](docs/guide.md#biomes-o-plenty).

**[TerraFirmaCraft](https://modrinth.com/mod/terrafirmacraft)** worlds get a working railway, tested with `4.2.16`: the network is planned on its terrain, built and run by trains. The buildings are still made of vanilla blocks, not of TerraFirmaCraft's rock and wood. See [TerraFirmaCraft](docs/guide.md#terrafirmacraft).

## Configuration

Open **Mods → Create: Iron Horizons → Config** or edit `config/create_railgen-common.toml` on the host. Changes apply while the game runs.

| Setting | Default | Effect |
|---|---|---|
| `trains.enabled` | `true` | Turn off to remove the mod’s trains while keeping the railway. |
| `trains.regional` | `2` | Request 0–12 regional services on separate lines. |
| `trains.colossus` | `true` | Run the express. |
| `trains.dwellSeconds` | `15` | Wait 3–600 seconds at each stop. |

Each player can configure terrain recording, terrain display and initial zoom in [the client map settings](docs/guide.md#railway-map).

## Commands

| Command | Use |
|---|---|
| `/railgen trains` | Check services, stops and train status. |
| `/railgen nearest` · `/railgen stations [radius]` | Find the closest station or list nearby stations. |
| `/railgen locate <station>` · `/railgen map [station]` | Get coordinates or open the map. |
| `/railgen route "<from>" "<to>"` | Find the shortest rail journey between named stations. |
| `/railgen info` | Inspect local routes, bridges, tunnels and the nearest track. |

Press **Tab** to complete station names. Run `/railgen help` or see the [full command list](docs/guide.md#commands) for operator tools.

## Railway map

![The railway map showing stations and the lines between them](docs/images/map.webp)

Press **N** or run `/railgen map`. Drag to pan, scroll to zoom and press **F** to search. Click a train to follow it. Click a station, choose **Journey from here**, then click a destination to highlight the route.

Blue stretches are bridges and dashes mark tunnels. **The map shows the plan**, including track in unexplored chunks and lines without a scheduled train. Check `/railgen trains` before heading to a platform.

## Development

Use Java 21 and run `./gradlew build` for tests and reproducible JARs in `build/libs/`. See the [development guide](docs/guide.md#development) for server tests, local deployment and the [screenshots and promo video with shaders](docs/guide.md#screenshots-and-the-promo-video-with-shaders).
