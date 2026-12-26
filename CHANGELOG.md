# Create: Iron Horizons changelog

## [0.4.4](https://github.com/BruntyLeHoosk/create-iron-horizons/compare/v0.4.3...v0.4.4)

- Works in TerraFirmaCraft `4.2.16` worlds: the planner reads TerraFirmaCraft's terrain and its seas, lakes and rivers, and the railway is built there and run by trains. Stations, bridges and earthworks still use vanilla blocks, and every station has the temperate style. Without TerraFirmaCraft nothing changes.
- TerraFirmaCraft's plants, bushes, loose rocks, twigs and boulders are cleared from the space over the track.
- The track bed no longer slides away under TerraFirmaCraft's landslide rules, and the server no longer freezes for seconds while the line loads in a TerraFirmaCraft world. With TerraFirmaCraft installed, an andesite slab holds the block beside it against a landslide, as the bed has one at each step of a climb.
- Bridge girders standing in another mod's water hold water instead of leaving a dry gap.
- A block with a block entity that a neighbouring chunk left over the track is cleared only once the chunks around it are loaded, so the server no longer waits for one of them.
- Added `-Ptfc` to the development runs.

## [0.4.3](https://github.com/BruntyLeHoosk/create-iron-horizons/compare/v0.4.2...v0.4.3)

- Supported Biomes O' Plenty `21.1.0.14`. Its biomes get the stations and line materials of their climate from the biome tags it ships; the dozen it leaves untagged, such as lavender fields, wastelands, redwood forests and the tropics, are matched by name. Without Biomes O' Plenty nothing changes.
- The bed, bridge decks and railings that a lake or a ruined portal of a neighbouring chunk carved away are put back when the chunk is first loaded, also under curves. This could happen in vanilla worlds too.
- Big dripleaf, azalea bushes, bamboo and the dirt trees lay under their trunks are swept out of the space over the track.
- Added `-Pbop` to the development runs and a list of every biome's climate to the planning survey.

## [0.4.2](https://github.com/BruntyLeHoosk/create-iron-horizons/compare/v0.4.1...v0.4.2)

- Joining a new world is faster: the chunks in view arrive after about 21 seconds instead of 61. A train line's chunks are now asked for a few at a time, and the routes a line crosses are planned ahead on the planner threads instead of on Minecraft's world generation thread. Flying off right after joining no longer stalls the server for up to half a minute.
- Spectators who generate no chunks no longer slow the trains' lines down, and a line that is no longer wanted gets no more chunks.
- Tested the mod beside C2ME for NeoForge `0.4.0-alpha.0.124+1.21.1`, which generates chunks on every processor core. The network was planned the same with it as without on the three seeds tested, and the track was built block for block the same, so C2ME can be added to a world that already has a railway.
- Added `-Pc2me` to the development runs and a fingerprint of the terrain to the planning survey, to check the mod beside C2ME or another world generation mod.

## [0.4.1](https://github.com/BruntyLeHoosk/create-railgen/compare/v0.4.0...v0.4.1)

- Renamed the mod from Create Railgen to Create: Iron Horizons. The mod id stays `create_railgen`, so worlds, configs and commands carry on as before.
- Rewrote the README with a new gallery shot on 0.4 and a promo video of the trains, bridges and tunnels.

## [0.4.0](https://github.com/BruntyLeHoosk/create-railgen/compare/v0.3.0...v0.4.0)

- Rebuilt the trains with thin walls of Create's copycat panels, which carry the colours of each livery over the whole body. The regional trains have a face in their colour between two headlights under a windscreen that leans back. The Colossus has a black nose under a line of brass. Trains already running keep their look; new and replacement trains get the new one.
- Raised each arch of a viaduct as high as the ground or water under its span allows. Arch rings, string courses and springing courses use the dressed stone of the masonry, and piers stand on bases. Girder decks that turn or climb have plated sides, and the piers of girders and trusses carry caps and bearings.
- Rebuilt tunnels as a vaulted tube with the same section on curves and diagonals, a ribbed lining with a lantern at each rib, walkways and refuge niches. Each mouth has a portal with an accent ring, a keystone, pilasters and stepped wing walls.
- Kept each portal face square to its own track round sharp bends and both faces of a short skewed tunnel whole and parallel. A higher track over a tunnel's vault keeps its gauge open, and tunnels of two paths join without a portal between them.
- Gave the cess, slopes and cutting faces the surface of the land around them, so earthworks in snow and sand match their surroundings.

## [0.3.0](https://github.com/BruntyLeHoosk/create-railgen/compare/v0.2.0...v0.3.0)

- Rebuilt the regional trains with 12 liveries, shaped cabs, sliding doors and furnished cars. The Colossus now takes three to seven coaches, including a glass-roofed observation car, according to the straight track available.
- Added six bridge designs chosen for the crossing, from short masonry slabs to through trusses. Nearby spans can share a deck, and bridges meet across the ends of routes.
- Added framed portals, vaulted tunnel linings and lanterns. Masonry, timber and ballast vary by biome. Lamp posts, mileposts, fences and signal posts mark the open line.
- Introduced planning rules v3 for new networks. Stations and approaches avoid villages and rivers where possible. Route searches weigh the cost of the track they would build through the terrain.
- Reduced station loot and made valuable Create parts rarer. Checked train designs against Create’s block limit before assembly.
- Saved the planning version before generation and recorded a second copy with the track graph data. An unreadable plan file now stops loading to protect the existing railway.

## [0.2.0](https://github.com/BruntyLeHoosk/create-railgen/compare/v0.1.0...v0.2.0)

- Gave each world a persistent planning version. Existing railways keep their layout. New networks use v2, with straighter lines, drier station sites and gentler grades across valleys and ridges.
- Expanded stations to 15 biome styles with coloured canopies, gardens, snow and more varied ruins. Graded embankments and cuttings and improved clearance where lines cross.
- Made map networking optional so players with Create alone can join. Limited planning work per player and made station links distinguish places with the same name.
- Improved recovery of missing track graphs and station names. Moved train preparation away from blocking chunk loads and added replacement of stranded trains.
- Added screenshot tours, planning surveys and more checks for train clearance and crash recovery.

## [0.1.0](https://github.com/BruntyLeHoosk/create-railgen/releases/tag/v0.1.0)

- Generated Create track, bridges and tunnels in the Overworld, linking halts, central stations, terminals, freight yards and abandoned stations.
- Added scheduled regional trains and the Colossus near spawn.
- Added the interactive railway map with train positions and the `/railgen` commands for finding stations and planning journeys.
