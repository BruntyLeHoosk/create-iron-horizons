<h1 align="center">
  <img src="src/main/resources/railgen.png" width="360" alt="Create Railgen">
</h1>

<p align="center">
  <strong>A working railway for your Minecraft world, complete with stations, bridges and scheduled Create trains.</strong>
</p>

<p align="center">
  <a href="https://github.com/BruntyLeHoosk/create-railgen/releases/latest"><strong>Download for 1.21.1</strong></a> ·
  <a href="#installation">Installation</a> ·
  <a href="#your-first-ride">First ride</a> ·
  <a href="docs/guide.md">Field guide</a>
</p>

[![The copper roof of the Colossus catching the last light at Heathermoor Yard](docs/art/colossus.jpg)](docs/screenshots/colossus.jpg)

*Heathermoor Yard, just before departure. Click any scene for the original in-game screenshot behind the artwork.*

You get **15 seconds** at the platform. Hop aboard the Colossus and head for the middle carriage. The roof is glass all the way across, and the view gets especially good when you come out of a tunnel.

Create Railgen lays track as the Overworld generates. The network uses standard Create track. Take the next train out of town or run a branch line straight into your factory.

## Your first ride

1. **Find a service.** Run `/railgen trains` near spawn. The first trains can take a minute or two to appear.
2. **Pick a stop.** Press **N** to open the map. Click a moving train to follow it, or use `/railgen nearest` to find the closest platform.
3. **Plan the trip home.** Select a station, choose *Journey from here*, then click your destination. The map includes planned track and lines without passenger service, so check the stops before you set off.

[![A red and white regional train crossing a snowy viaduct at dusk](docs/art/regional.jpg)](docs/screenshots/regional.jpg)

By default, two **regional trains** each shuttle between three stations near spawn. **The Colossus** runs a five-stop express. Beyond those routes, the timetable is yours to write.

## Along the line

<p align="center">
  <a href="docs/screenshots/halt.jpg"><img src="docs/art/halt.jpg" width="400" alt="Desert halt with a striped canopy at sunrise"></a>
  <a href="docs/screenshots/tunnel.jpg"><img src="docs/art/tunnel.jpg" width="400" alt="Rails entering a sandstone tunnel"></a>
</p>

**Across the desert.** A striped awning is often the first thing you see above the dunes. Follow the track out of the station and the same sandstone turns up again in the tunnel portals. Railgen picks from fifteen building styles to suit the landscape.

<p align="center">
  <a href="docs/screenshots/yard.jpg"><img src="docs/art/yard.jpg" width="400" alt="Freight yard with a gantry crane among the spruce trees"></a>
  <a href="docs/screenshots/central.jpg"><img src="docs/art/central.jpg" width="400" alt="Sunlight through the glass roof of a central station"></a>
</p>

**From freight yard to grand terminal.** Pull a goods train under a gantry crane, change platforms beneath a vaulted glass roof or go looking for a rare five-track terminal. You’ll know it by the clock tower and the fountain out front.

<p align="center">
  <a href="docs/screenshots/bridge.jpg"><img src="docs/art/bridge.jpg" width="400" alt="A curved bridge linking the desert and the badlands"></a>
  <a href="docs/screenshots/abandoned.jpg"><img src="docs/art/abandoned.jpg" width="400" alt="Broken sidings beside a ruined warehouse in the savanna"></a>
</p>

**Past the last stop.** Cross the water and keep an eye out for tracks that end in the weeds. Search the abandoned warehouse for loot, then bring a few lengths of rail back to reconnect the siding.

[How Railgen chooses stations, routes and bridges →](docs/guide.md#how-the-railway-is-built)

## Installation

**Minecraft 1.21.1** · **NeoForge 21.1.219+** · **Create 6.0.10 or later in the 6.0 series**

1. Install NeoForge and Create for Minecraft 1.21.1.
2. Download the [latest Railgen JAR](https://github.com/BruntyLeHoosk/create-railgen/releases/latest) and put it next to Create in `mods/`. Skip the file ending in `-sources.jar`.
3. Start a world or head into unexplored terrain. **Only newly generated Overworld chunks get track.**

<details>
<summary><strong>Playing on a server?</strong></summary>

Install Railgen on the server. Players with Create alone can ride the trains and use chat commands. Install Railgen on the client too for the interactive map.

</details>

<details>
<summary><strong>Want to run your own trains?</strong></summary>

Open **Mods → Create Railgen → Config** to adjust the station stop time, change the regional fleet or switch off the express. Set `trains.enabled` to `false` to remove Railgen’s trains while keeping the tracks and stations.

[Train settings](docs/guide.md#trains) · [Map controls](docs/guide.md#railway-map)

</details>

<details>
<summary><strong>Updating an existing world?</strong></summary>

Worlds keep their original planning rules so lines meet at chunk borders. The map shows planned routes even in areas you explored before installing Railgen. Those areas won’t get track retroactively.

[World compatibility notes](docs/guide.md#installation)

</details>

---

[Commands](docs/guide.md#commands) · [Build from source](docs/guide.md#development) · [Release history](https://github.com/BruntyLeHoosk/create-railgen/releases) · [Report an issue](https://github.com/BruntyLeHoosk/create-railgen/issues)
