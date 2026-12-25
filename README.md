# mc-plugin-ecosystem

**Ecosystem** makes harvesting matter on a Paper server. Each region of the world has its own
fish, forest, wildlife, plants, soil and ore. Overuse has visible consequences, and players can
repair the damage.

> Except for ore, health values are **simulated estimates** in abstract units. They are not counts
> of real blocks, fish or animals.

## How it works

- Each world is divided into square regions (default 8x8 chunks = 128x128 blocks). A region is
  tracked from the first time something is harvested there.
- Every resource has a health percentage. Harvesting lowers it and time or repair raises it. The
  balance is set so one active player does not exhaust a region but several can.
- `/ecosystem` shows health, status, trend and recent history for your region, how to help whatever
  is not healthy, and how long it would take to recover if left alone. `/ecosystem map` shows the regions around you.

| Resource | Lowered by | When it runs low | How players repair it |
|---|---|---|---|
| Fish | Catching or bucketing fish | Some catches get away | Release bucketed fish |
| Forest | Cutting, burning or blowing up natural logs | Wildlife suffers | Grow trees |
| Wildlife | Players killing animals | Fewer natural animal spawns | Breed animals |
| Plants | Picking grass and flowers | Grass turns to coarse dirt; wildlife suffers | Use bone meal on grass, or plant flowers |
| Soil | Harvesting ripe crops, also by water, pistons and villagers | Crops grow more slowly; plants recover more slowly | Use bone meal on bare farmland |

All of these except forest also recover by themselves over time, more slowly after heavy
harvesting. Forest follows real trees: only trees that grow raise it.

## Features

### Changes to the world

Configured under `resources.world-effects` unless noted. These only touch loaded chunks.

- **Trees**: saplings of the right species are planted where trees were lost (2x2 for dark and pale
  oak), limited per region per day, spaced apart, and away from anything built.
- **Ground cover**: grass turns to coarse dirt where plants are strained, and exactly those blocks
  turn back as they recover. Recovering regions also regrow short grass.
- **Herds**: small groups of animals return to hunted regions once wildlife is no longer strained.
- **Healthy fishing**: a chance of an extra fish per catch in healthy water.
- **Crop replanting** (`crops.enabled`, on by default): replants bare, hydrated farmland in regions
  with worn soil, using a crop growing nearby or a random one. This includes players' farms; set it
  to `false` to leave farms alone. Only farmland open to the sky is found.
- **Ore regeneration** (`resources.ore-regeneration`, on by default): once `cooldown-minutes` have
  passed, mined ore is refilled up to `floor(original * retention^n)`, so each refill is smaller
  than the last. By default it appears as small veins in buried rock. Ore removed by world editors
  or commands is not noticed.

Other plugins can cancel `ForestRegenerateEvent`, `GroundCoverChangeEvent`, `CropRegenerateEvent`,
`OreRegenerateEvent`, and for herds `CreatureSpawnEvent` (reason `CUSTOM`).

### Simulation

- **Scarcity** (`resources.scarcity`, on by default, also per resource): the low-health effects on
  fishing, animal spawns and crop growth. They start below 30% health and get stronger as it falls.
- **Habitat** (`resources.habitat`): how much a region can hold depends on its biome and water,
  The biome is the type of the WorldCore region that covers its middle, also after `/wc region retype`.
  The water share is sampled from loaded chunks on first harvest. The biome groups are WorldCore's, so
  `cold` is now `snow` in `habitat.biomes`.
- **Dependencies** (`resources.dependencies`): a resource suffers as another declines.
- **Neighbors** (`resources.neighbors`, on by default): fish, wildlife and plants recover up to 25%
  faster when the regions around are healthy, so a reserve also helps the land next to it.
- **Alerts** (`resources.alerts`, on by default, also per resource): players are told when a
  region's resource becomes strained or depleted, and when it recovers. Harvesters are told about
  their own impact; otherwise everyone in the region is.

### Players

- **Contributions** (`players.contributions`, on by default): counts what each player harvests and
  restores. `/ecosystem me` shows your own, `/ecosystem top` who restored most. Points are restored
  minus harvested, so planting and picking the same flower gains nothing, and only repairs that were
  needed count. A tree is credited to whoever planted it, even if they are offline when it grows.
- **Entry notices** (`players.entry-notices`, on by default): one line in WorldCore's entry message
  when you enter a region where something is strained or depleted. Turn WorldCore's entry messages
  off for yourself with `/worldcore notices off`.

### Conservation

- **Objectives**: `/ecosystem objective <resource> <0-100|clear>` sets a health goal for a region.
  While all of its goals are met, the region's resources (except forest) recover faster. Players
  who helped to reach a goal get experience, and optionally console commands run for them, once
  they are online. Each goal pays at most once per `cooldown-hours`. Set `reward-to: present` to
  reward everyone standing there instead. Configured under `resources.objectives`.
- **Automatic objectives** (`resources.objectives.automatic`, off by default): a resource that
  becomes depleted gets a restoration goal by itself, announced to players there and shown in
  `/ecosystem`. It ends once reached.
- **Reserves**: `/ecosystem reserve <on|off>` blocks harvesting in a region, but not explosions. The
  region still regrows. Players can still take down logs and ore that players placed.
- **Spawn protection**: regions overlapping the server's `spawn-protection` radius
  (`server.properties`) around each tracked world's spawn are reserved automatically, updated on
  startup and `/ecosystem reload`, and when a world loads or its spawn moves. Nothing is physically
  regrown there unless the region is also made a reserve by command, because spawns are usually
  built up.

`global.region.size-chunks` cannot change once data exists, because stored data is per region. If
the config differs, Ecosystem keeps the stored size and logs an error. To start over with another
size, stop the server and delete `plugins/Ecosystem/data`.

## WorldCore (required)

Ecosystem needs WorldCore. The server refuses to load Ecosystem without it, and if WorldCore fails
to start, Ecosystem disables itself. With WorldCore, Ecosystem also:

- shows the WorldCore region and settlement you are in with `/ecosystem` and `/ecosystem map`
  (a settlement appears as `settlement in region`);
- puts its entry line in WorldCore's entry message, one line per WorldCore region rather than per
  Ecosystem cell. WorldCore's own `/worldcore notices` setting decides whether a player sees it.
  Soil messages use WorldCore's action bar, so they do not overwrite other plugins' text;
- publishes per WorldCore region: `ecosystem:health` (mean health from 0 to 1 over its cells and
  enabled resources), `ecosystem:reserve` (for example `3/64 cells`), `ecosystem:objective` (for
  example `forest 60%, fish 40%`), and a history entry when a resource becomes depleted or recovers.
  Values refresh every five minutes, after a reload, and when a reserve or objective changes.

The region name, settlement, entry line and history use the WorldCore region covering each cell's
middle column. If WorldCore refuses the `ecosystem` namespace or has an incompatible API version,
Ecosystem logs the reason and disables itself.

## Install

1. Build or download `Ecosystem-<version>-<paper target>.jar`.
2. Put it in `plugins/`, next to WorldCore, and start the server.
3. Edit `plugins/Ecosystem/config.yml`; every option is documented there. Values of the wrong type
   and invalid YAML are errors: the plugin does not start, or a reload keeps the previous
   configuration. Unknown keys are only warned about.

## Commands and permissions

| Command | Permission | Default | Description |
|---|---|---|---|
| `/ecosystem [status]` (`/eco`) | `ecosystem.status` | everyone | Dashboard for your current region |
| `/ecosystem map [resource]` | `ecosystem.map` | everyone | The 9x9 regions around you, colored by one resource or the least healthy one; hover for details |
| `/ecosystem me` | `ecosystem.contributions` | everyone | What you harvested and restored |
| `/ecosystem top [resource]` | `ecosystem.contributions` | everyone | The 10 players who restored most |
| `/ecosystem notices` | `ecosystem.status` | everyone | Points you to `/worldcore notices <on\|off>`, which controls entry messages |
| `/ecosystem list [resource]` | `ecosystem.admin` | op | The 10 least healthy region/resource pairs and where they are |
| `/ecosystem set <resource> <0-100>` | `ecosystem.admin` | op | Set a resource's health in your current region (for tuning) |
| `/ecosystem reserve <on\|off>` | `ecosystem.admin` | op | Protect or unprotect your current region |
| `/ecosystem objective <resource> <0-100\|clear>` | `ecosystem.admin` | op | Set or clear a conservation objective for your current region |
| `/ecosystem reload` | `ecosystem.admin` | op | Reload `config.yml` |

`ecosystem.reserve.bypass` (default: op) lets a player harvest inside a protected reserve.
Animals there are also protected from a player's arrows, pets and TNT.

`global.simulation.tick-interval-seconds` and `global.storage.flush-interval-seconds` need a
restart; everything else applies on reload.

## Data and backups

Data lives in `plugins/Ecosystem/data/ecosystem.mv.db`. `/worldcore backup`
includes it while the server runs, and WorldCore's README says how to restore. Stop the server
before copying the file yourself. Do not let two server processes open the same file.

## Known limitations

- Logs placed before this version count as natural when broken.
- A WorldCore region has one biome for about 512x512 blocks, so a small desert inside plains has the
  capacities of plains. Returning animals still suit the biome of the exact spot.
- Daily limits for trees, grass and herds survive a restart, but after a crash the changes since
  the last background save are not counted.
- Animals that die without a player killing them do not lower wildlife health, unless they were
  bred: then the health, and the breeder's points, that breeding gave are taken back. Animals bred
  before this version do not count.
- Trees from saplings planted before contributions existed are credited to nobody.
- "Built" is judged by nearby blocks, so a large lawn or a build made only of natural blocks can
  still get a sapling or bare patch. Raise `world-effects.build-distance` or cancel the events.
- Simulated time follows wall-clock time, including while the server is off
  (capped by `global.simulation.max-catchup-days`).

## Upgrading

Your `config.yml` is not rewritten, so values already in it stay. To get the new behaviour, copy
these from the bundled file: `resources.scarcity.enabled: true`, forest `regen-rate-per-day: 0`,
the `capacity`, `regen-rate-per-day`, `harvest-cost` and `disturbance-sensitivity` of the other
resources, and `resources.dependencies`. Regions read low for a few days after a capacity
increase, until they grow into it. Any missing key uses the bundled value (except inside
`habitat.biomes` and `ore-regeneration.ores`, which replace the bundled lists), so a config without
`resources.ore-regeneration.enabled` now has ore regeneration on, and older configs get neighbor
recovery, contributions, entry notices, and objective rewards for helpers instead of everyone
present.

A database made by a version with other tables is refused, and the plugin does not start. Use the
version that made it, or move the file away to start without data.

## Building

```
make test        # run the test suite
make build       # test and build a jar for the default Paper target
make build-all   # test and build a jar for every supported Paper target into dist/<target>/
make clean       # remove all build output
```

`make build-all` builds the targets in parallel; limit how many run at once with
`make build-all JOBS=2`. The supported Paper targets and their Java releases are
listed in the `PAPER_TARGETS` variable in the `Makefile`.

The build downloads `worldcore-api` and `worldcore-testing` 1.0.0 for each Paper
version from the Forgejo package registry set in `gradle.properties`. Reading it
needs no token.

`.forgejo/workflows/ci.yml` builds and tests every Paper version on each push to
`master`, pull request and `v*` tag. Pushes to `master` and pull requests that
change no source or Gradle files are skipped; the `paths` lists in the workflow
say which files count. When all of them pass, a push to `master` publishes
snapshots of the installable jar as `dev.example:ecosystem`, with versions
ending in `-26.1-SNAPSHOT` and so on. A tag such as `v1.0.0` publishes
`1.0.0-26.1` and so on, then creates a release without attached files.
Publishing needs the Actions secret `PACKAGES_TOKEN`: an access token with the
`write:package` scope.

A tag also uploads each jar to Modrinth as a release. This needs the Actions variable
`MODRINTH_PROJECT_ID` and the Actions secret `MODRINTH_TOKEN`: a Modrinth token
with the `CREATE_VERSION` scope. The Minecraft versions listed for each jar are
`game` in the workflow's `modrinth` job; update them when a new patch version is
supported. Without `MODRINTH_PROJECT_ID` the upload is skipped.
