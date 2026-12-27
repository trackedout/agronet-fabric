# Agronet Fabric

A Fabric mod (Kotlin/Gradle) that runs on Decked Out 2 dungeon instances on the Tracked Out server. Proxies in-game events to the dunga-dunga backend API, manages deck inventory, tracks player actions (crafting, inventory interactions, deaths), syncs scores, and handles task execution from the backend.

## Project Structure

Four Gradle modules. `core` holds what needs no Minecraft, each `mc-*` module adapts it to one Minecraft version and builds that version's mod jar. Core's classes are copied into the jar, so `core` is never deployed on its own. `mc-1_21_8` (jar `agronet-1.21.8-1.0.0.jar`) is for the worlds that are not Decked Out, such as Hungry Hermits: it has no decks or cards, and adds score blocks (see below). `mc-1_21_8-client` (jar `agronet-client-1.21.8-1.0.0.jar`) is a client-only mod for the people who edit worlds. It draws editor screens with owo-ui (owo-lib 0.12.x) and includes owo-sentinel, so a player without owo-lib is told to install it. Editors also need Fabric Language Kotlin. The server module does not depend on it. Later versions, such as 26.x for Decked Out 3, are further `mc-*` modules. 26.x needs non-remapping Loom and Java 25, so it will probably be a separate Gradle build that includes `core`. Loom 1.11.8 and Gradle 8.14.3 build both existing modules. The Gradle version-specific properties (Minecraft, Yarn, Fabric API) are in each module's `gradle.properties`.

```
core/src/main/kotlin/org/trackedout/
├── RunContext.kt               # Global run state (serverName, dungeonType, gameStarted, etc.)
├── AgronetEnvironment.kt       # The env vars the entrypoint sets (SERVER_NAME, DUNGA_API, WORLD_SLUG, ...)
├── AgronetBootstrap.kt         # Start-up shared by every version: run context, leagues, catalogs
├── ServerHeartbeat.kt          # server-online, player-seen and server-closing events
├── GameEventLog.kt             # /log-event posting and the game-started/ended/won state
├── EventsApiWithContext.kt     # Wrapper around EventsApi with server context
├── run/                        # Claim loading, score parsing and publishing
├── tasks/                      # Task polling and handling (TaskHost and RunPreparation are per version)
├── snapshot/                   # /create-snapshot (WorldSaver is per version)
├── scoreblock/                 # Score block rules, engine, cooldown and tracked objectives
├── cards/                      # Card planning and ops (no Minecraft types)
├── data/                       # Catalogs, league registry, card and scoreboard data classes
├── rewrite/                    # Block rewrite rules and engine
├── audit/                      # card-audit: compares the cards in world containers with the catalog
├── fs/                         # Datapack zip rewriting
└── client/                     # Generated API client (dunga-dunga REST API), see core/openapi-config.yaml

mc-1_20_1/src/main/kotlin/org/trackedout/
├── Agronet.kt                  # Mod entry point (ModInitializer), registers all commands/events
├── Extensions.kt               # Player/command source extension functions
├── TaskManagement.kt           # Polls and executes tasks from dunga-dunga API
├── actions/                    # Deck/inventory actions (give/take shulker, dungeon items)
├── commands/                   # Slash commands (/log-event, /card-bought, /card-played, etc.)
├── listeners/                  # Event listeners (player connect, crafting, inventory interaction)
├── scoreboard/                 # Score syncing with dunga-dunga
├── cards/CardOpExecutor.kt     # Runs card ops against the game
└── fs/                         # Server manager (console commands, reload)
```

The API client in `core/.../client` is generated: run `../generate-models.sh` from `~/tracked-out` with the dunga-dunga API on localhost:3000. It writes into `core/` and reads `core/openapi-config.yaml` and `core/.openapi-generator-ignore`.

`mc-1_21_8-client` compiles a copy of `mc-1_21_8/.../scoreblock/net/` (the payloads shared with the server, see the `copySharedPayloads` task) because the server mod is not installed on a player's computer. Keep that package free of server-only types. The client jar also bundles `ScoreRule` from `core`.

`mc-1_21_8/src/main/kotlin/org/trackedout/` has the entry point (`Agronet.kt`), `PlayerSessions.kt` (join and leave), the commands, and `scoreblock/` (the Polymer block, its block entity and registration).

Put new code in `core` unless it touches `net.minecraft` or `net.fabricmc`. Declarations in `core` that the `mc-*` modules use must be public, and a value read from a core data class cannot be smart-cast in another module, so copy it to a local first.

## Build & Deploy

Build and deploy to the burn dungeon servers (from `~/tracked-out/davybones`, not this directory):
```bash
KUBECONTEXT=burn just dev-agronet
```

This builds both modules (`just build-agronet`), uploads `mc-1_20_1/build/libs/agronet-1.0.0.jar` and `mc-1_21_8/build/libs/agronet-1.21.8-1.0.0.jar` to `dev-jars/` in the dev backups bucket (`just upload-agronet-dev`), and restarts the dungeon pods. Dev servers install the world spec's Agronet release asset and replace it with the `dev-jars/` file of the same name when that is newer, so builders, sandboxes and Fargate dungeons take the new jar on their next start. Unlike Citadel (which hot-reloads via plugman), agronet is a Fabric mod: there is no reload command. `just build-mods` and `just sync-configs` do not deploy Agronet, since no server reads its jar from `server-resources`.

Wait for the dungeon pod to come back, then verify it started cleanly:
```bash
kubectl --context burn -n davybones logs dungeon-0 --tail=50 | grep -iE "agronet|error|Done"
```

You should see `Agronet server name: d800` and `Agronet online. Flee with extra flee!` with no errors.

After verifying, commit changes with a descriptive message. Stage only the files you changed — don't use `git add .`. Use imperative mood, sentence case, no prefix, no trailing period (e.g. "Fix shift-click crafting log showing air instead of item").

## Server Architecture

The dungeon server gets its identity from the `SERVER_NAME` env var (defaults to hostname). Names like `dungeon-0` are converted to `d800`, `dungeon-1` to `d801`, etc. The `DUNGEON_TYPE` env var holds the world slug (e.g. `do2-s2`) used for dungeon routing. The entrypoint also exports `WORLD_SLUG` and `WORLD_SNAPSHOT` (what the instance loaded at boot); Agronet adds them as `world` and `snapshot` metadata to every event and to the claim when it moves to `in-use`.

The server sends `server-online` heartbeat events every 15 seconds with the player count and `dungeon-type` in metadata. The API uses these to track available dungeons.

Player lifecycle on the dungeon:
1. API assigns player to dungeon → creates claim in `assigned` state
2. `prepare-for-player` task is sent to the dungeon server
3. Dungeon loads datapack, sets up world → notifies API preparation is complete
4. Player connects → `AgronetPlayerConnectionListener.onPlayReady` fetches claim, sets it to `in-use`, loads scoreboards/advancements, gives shulker
   - When a run player joins, both modules set the scores the run's league names in `initRunWithScores` (holder to objective to value, `applyInitRunWithScores` in `run/`), such as the `$dungeon` zone configs of the pro league. The dungeon is set up only after the player joins, so Brilliance reads them
   - On the join that loads the claim, both modules then run the league's `initRunWithCommands` as the console, once per run (`runInitRunWithCommands` in `run/`), such as a Brilliance function or `time set`. A failing command is logged and the next one runs
5. Player disconnects → `onPlayDisconnect` sends updated player count and syncs scoreboards
6. The Velocity proxy (not agronet) sends `left-network` to the API, which invalidates the claim and clears queue state

## Local Dev

Start a local Minecraft server with the mod loaded:
```bash
./gradlew :mc-1_20_1:runServer
```

The server runs on port 25565. The `mc-1_20_1/run/` directory contains server config. EULA is already accepted.

To simulate a dungeon server that the API recognizes, set `SERVER_NAME`:
```bash
SERVER_NAME=dungeon-1 ./gradlew :mc-1_20_1:runServer
```
This registers as `d801` and sends `server-online` events the API will recognize.

### Server Properties for Local Dev

Edit `mc-1_20_1/run/server.properties` to enable offline-mode players and command blocks:
```properties
online-mode=false
enable-command-block=true
```

### Fake Player Testing

Connect a fake player using the mineflayer bot:
```bash
cd ~/tracked-out/IrdidiumStresser
node gamer.js [PlayerName]    # defaults to "Nef"
```

The bot connects with offline auth to `192.168.88.114:25565`. For local dev, edit `gamer.js` and change `host` to `"localhost"`.

On spawn, the bot runs `just queue-fake-player <name>` (from davybones with `KUBECONTEXT=burn`) which sets `skip-door` and sends join events to the dunga-dunga API. This requires the API to be reachable — use `KUBECONTEXT=burn just api-port-forward` if needed.

### Full Game Test (on cluster)

Local dev has limitations (no proxy routing, no dungeon map). For a full game test, deploy to the cluster and use the fake player flow:

```bash
# 1. Deploy
cd ~/tracked-out/davybones && export KUBECONTEXT=burn
just dev-agronet

# 2. Wait for pod, then queue player (dungeon type must match the server's config)
just queue-fake-player Nef do2-s2-comp

# 3. Connect fake player (goes through proxy → dungeon)
cd ~/tracked-out/IrdidiumStresser && node gamer.js Nef
```

If the player gets stuck in `in-queue` state (e.g. from a previous failed attempt), reset first:
```bash
just reset-fake-player Nef
just queue-fake-player Nef do2-s2-comp
```

### Queue State Gotchas

- The player queue state and claim state are separate. A claim can be `invalid` while the player is still `in-queue`.
- Only `left-network` from `server: "velocity"` (the proxy) clears queue state. Sending it from `"lobby"` does nothing.
- `reset-fake-player` sends the correct `left-network` from velocity to clear the queue.
- `queue-fake-player` accepts an optional dungeon type (e.g. `do2-s2-comp`). The dungeon type must match what the target dungeon server reports in its `server-online` events, or the API won't assign the player to it.
- After a player disconnects, the dungeon stays reserved for about a minute before the API marks it available and shuts it down if empty.

### Useful davybones Commands

All run from `~/tracked-out/davybones` with `KUBECONTEXT=burn`:
```bash
just queue-fake-player <name> [dungeon-type]  # Queue player (e.g. just queue-fake-player Nef do2-s2-comp)
just reset-fake-player <name>                 # Clear stuck queue state
just prepare-for-player <player> [server]     # Prepare dungeon (default: d800)
just send-event <player> <event> [server] [count] [run-id] [run-type] [dungeon-type]
just api-port-forward                         # Port-forward to dunga-dunga API
just mongo-port-forward                       # Port-forward to MongoDB
```

## Key Dependencies

- **Fabric API** 0.91.0+1.20.1 — Mod framework for Minecraft 1.20.1
- **Fabric Language Kotlin** — Kotlin support for Fabric mods
- **Dunga Dunga API** (OkHttp/Moshi) — Generated REST client for events, inventory, scores, tasks
- **Jedis** — Redis client for cross-server messaging
- **Mixin** — Bytecode injection for hooking into Minecraft internals
- **fabric-permissions-api** — Permission checking (LuckPerms integration)

## Mixins

Mixins must be written in Java (not Kotlin) in `mc-1_20_1/src/main/java/org/trackedout/mixin/`. Loom's annotation processor only generates the refmap for Java sources. Kotlin mixins will compile but fail at runtime with "No refMap loaded".

Register mixins in `mc-1_20_1/src/main/resources/agronet.mixins.json`. The refmap is `agronet.refmap.json`, generated at build time.

Pattern: Java mixin captures the hook, delegates to a Kotlin singleton listener (e.g. `CraftingScreenHandlerMixin.java` → `CraftingListener.kt`).

## Card catalog

Cards come from the dunga-dunga catalog API (`GET /v1/catalog/<league>`), never from bundled JSON. `CatalogStore` (`data/CatalogStore.kt`, held in `RunContext.catalogStore`) caches one `LeagueCatalog` per league slug and retries failed fetches (`Retry.kt`). It preloads this world's leagues at startup (`LEAGUE_SLUG` on sandboxes, otherwise the leagues of `WORLD_SLUG` from `LeagueRegistry`) and refetches the run's league when a run starts. `RunContext.catalog()` is the run's league during a run, otherwise the world's leagues, and throws `CatalogUnavailableException` when they disagree on their cards. When a catalog cannot be loaded the run does not start and card commands refuse; there is no fallback. A league that has no catalog at all (the API answers 404, as for a world that is not Decked Out) is not an error: the run starts without a deck, `prepare-for-player` reports ready when the server has no `do2:version` function, and card commands still refuse. `rewrite-blocks` takes `league=<slug>` to name a league explicitly. Only `scoreboards.json` is still bundled (from Brilliance, for the `totals` objectives).

Tests build cards from `src/test/resources/catalog/do2-s2-comp.json` (cards of the real `do2-s2-comp` document, in the authored key order).

## Brilliance migration commands

- `do2-card play|buy|available <slug>` replaces the generated `do2:cards/<family>/<slug>` functions: same chat log, scoreboard changes and `unique_card_counting` call, then the Agronet card event (via `CardInteractionCommand.process`). Plans live in `cards/CardPlans.kt`; `CardDispatch.kt` ports the dispatch tables from `Brilliance/generators/card_dispatch.py`.
- `CardParityTest` parses the committed `.mcfunction` files and compares them to the plans. It reads the cards from the catalog fixture, the datapack from `brilliance_functions` and the command block inventory from `brilliance_command_blocks` (gradle.properties, override with `ORG_GRADLE_PROJECT_<name>`). After changing card data or the generators, rerun `./gradlew test`.
- `rewrite-blocks dry-run|apply [options]`, `undo <report>`, `dump-rules [file]` rewrite command block calls to the commands above. `apply` and `undo` only run on builders and sandbox servers. Reports are written to `agronet-reports/` in the server directory. Options: `box=x1,y1,z1,x2,y2,z2 minecarts inventory=<path> rules=<json>`. Rules come from a `RewriteRuleSource` (`rewrite/RewriteRules.kt`).
- `card-audit` (permission `trackedout.serveradmin.card-audit`, read only, any server) shows its help. `card-audit hoppers [box=x1,y1,z1,x2,y2,z2] [league=<slug>]` checks that every card of the league's catalog is in a hopper or hopper minecart of the box (default the dungeon box) exactly as the catalog has it, because those hoppers filter the cards in the game. `card-audit all [options]` checks every container. Both skip the hermits' cubbies (`audit/Cubbies.kt`, the areas of Brilliance's `clear_entities_inside_cubbies`), where players keep their own cards. It reports cards without a stack, stacks whose tag differs (with the field, expected and actual value), stacks named like a card with other `CustomModelData`, and writes `agronet-reports/card-audit-<timestamp>.json`. Over rcon a result longer than about 4 KB goes to the server log instead. `card-audit fix` (players only, builders, sandboxes, dungeons and `ENV_NAME=dev` servers) gives every card stack in the container the player looks at, both halves of a double chest, the catalog's tag, and writes the old tags to `agronet-reports/card-audit-fix-<timestamp>.json`. `card-audit fix all [box=...] [league=<slug>]` does that for every container and hopper minecart of the box (default the dungeon box), skipping the cubbies, and also runs from the console, with a per-card count in chat and the old tags and locations in `card-audit-fix-<timestamp>.json`. It compares against the catalog the server loaded at startup, so restart a server after a catalog sync before trusting it

## Conventions

- Dungeon-only features go inside the `if (!serverName.startsWith("builders"))` block in `Agronet.kt`
- Player tags: `player.commandTags.contains("do2.staff")`, `player.commandTags.contains("do2.spectating")`
- Async work: `Agronet.runAsyncTask { }` (coroutine on Dispatchers.IO)
- Events: `eventsApi.eventsPost(Event(name=..., player=..., x=..., y=..., z=..., count=..., metadata=...))`
- Player messages: `player.sendMessage(message, Formatting.RED)` (extension from Extensions.kt)
- Block names: `block.translationKey.removePrefix("block.minecraft.")`

## Score blocks (1.21.8)

A score block (`agronet:score_block`) changes a scoreboard value when it receives a redstone signal, so a world built only from vanilla redstone can keep scores without a datapack. It fires once on the rising edge of the signal, and not again while the signal stays on. It is a Polymer block, so a vanilla client sees a lodestone, and it needs the Polymer mod in the world spec.

Its rule (`core/.../scoreblock/rule/ScoreRule.kt`; the rule model lives in the `rule` package because the client jar copies exactly that package) is stored as JSON in the block entity's `rule` tag, so it travels with the world, copies and snapshots. The JSON field names are part of the world format. A rule has an objective, an operation (`add`, `remove`, `set`), an amount, a cooldown in ticks, whether it is tracked, and who it credits:
- `claim-owner` (default): the player who queued the run
- `run-players`: the owner and their party
- `nearby-players`: players within `radius` blocks
- `holder`: a named holder such as `$game`, stored in the scores collection under that name

A rule can do more than the one change above. All of it is optional and a rule without it behaves as before:
- `effects`: a list of changes, each with `objective`, `operation`, `amount`, `from`, `target`, `radius`, `holder`, `track` and its own `if`. What an effect leaves out it takes from the rule. Without `effects` the rule's own `objective`, `operation` and `amount` are the single effect.
- Operations: `add`, `remove`, `set`, `reset` (the database stores 0), `min`, `max`, `copy` and `add-from` (both read `from`: `{"objective":..,"holder":..}`, a missing holder means the credited player).
- `if`: a condition checked for each player or holder that would be credited, before any effect runs, so it filters who is credited. Types: `score`, `score-vs-score`, `tag`, `team`, `game-state`, `run-type`, `fired`, and `all`, `any`, `not` to combine them. A score that is not set counts as 0. `tag` only works for online players. An effect's own `if` is checked when the effect comes up and sees the effects before it.
- `events`: `{"name":"hh-served","count":1,"perPlayer":true,"metadata":{}}` stores an event in dunga-dunga when the block credits someone, the same way `/log-event` does (so `game-started`, `game-ended` and `game-won` also change the run state). One event per credited player, or with `perPlayer` false one for the block with the player `@`. A block that credits only a named holder also uses `@`. The event gets the block position and the metadata `source=score-block` and `block`. A rule with events and no `objective` changes no score: its rule-level `target` says who is credited.
- `messages`: chat lines for the credited players, with `&` color codes and `{player}`. `advancements`: `{"id":"ns:path","criterion":null}` grants an advancement (all its remaining criteria without `criterion`).
- `/score-block test` sends the messages but does not store events or grant advancements, and the report says which it left out.
- More operations: `remove-from`, `multiply` and `modulo` (vanilla's floor modulo, dividing by 0 changes nothing), all reading `from`.
- Targets besides the ones above: `nearest-player` (the nearest player within `radius`, which has no cap other than 128) and `selector`, which takes the rule's or the effect's `selector`: `{"tag":..,"notTag":..,"team":..,"notTeam":..,"radius":..,"limit":..,"sort":"nearest|furthest|random"}`. All filters are optional, and a selector without a radius picks among every online player. An effect's `also` lists named holders, such as `$dungeon`, that get the same change for each holder the effect credits (a `copy` or `add-from` without a `from` holder reads the score of the holder it changes).
- `trigger` (`rising` by default, `falling`, `both`, `while-powered`), `minPulseTicks` (a signal shorter than this does not fire the block, a falling trigger also needs the pulse to have lasted that long) and `maxFires` / `maxFiresPerPlayer` (0 for no limit, counted in the `RunLedger`). With `while-powered` the block fires every tick the signal is on, so give it a `cooldownTicks`. `SignalTracker` decides this and the block entity schedules the checks.
- `once` (`never`, `per-run`, `per-player`) and `playerCooldownTicks`. Their state is in the `RunLedger`, not in the block, and a new run (a new `runId`) clears it. A sandbox has no new run: use `/score-block reset-fired`. `/score-block test` ignores and does not use up `once` and the cooldowns.
- `version` is the format version (1). A rule with a newer version does not work and is kept as it is. A rule this Agronet cannot parse is also written back unchanged.

Tools for many blocks: `/score-block list [radius]` lists the blocks in loaded chunks around you with their rule or what is wrong with it, `copy` and `paste` move the rule of the block you look at to another one, `tracked` shows which blocks made each objective tracked since the server started. The client mod has an overview (key U by default, `ScoreBlockOverviewMode`) that boxes every score block within 48 blocks: blue powered, grey idle, yellow no rule, red invalid rule. The editor has a JSON button for everything the form does not show. The list screen (key O by default, `ScoreBlockListScreen`) lists every score block in the loaded chunks within 1024 blocks (at most 2000, nearest first), filters them by objective text and by operation, and has an Edit button per row that works at any distance. Editors opened from the list return to it on save, cancel or Escape, with filters and scrolling kept. The server only checks that the block's chunk is loaded, not the player's distance. The form editor changes several objectives alike. With one objective, the usual case, the objective is a text box to edit in place that takes a name or a brace pattern (`hh.{total,run}.points`, `{a,b}.{x,y}`, `day.{1..3}`, `BraceExpansion` in core), and with several they are a list with a remove button each. The Add button next to the Objective header opens `ObjectivePickerScreen`, which filters the objectives of other score blocks (on at first), of the scoreboard and of the tracked file, selects all that match, and has an Add as new button that adds what is typed in its box as a name or a pattern. A block can have a name (`name` in the rule JSON, `/score-block set name "<text>"`), which the list shows and filters on together with the objectives. Without one the list shows the first objective (`ScoreRule.displayName()`). Several objectives are stored as one effect each with the rule's operation and amount (`ScoreRule.sharedObjectives()` and `withObjectives()`), so different amounts need a second block. The form editor has an Undo button (Ctrl+Z too) that steps back through the changes since it opened (`EditHistory`): typing in one field is one step, and it reopens the editor with the earlier rule. `/score-block set objective "<pattern>"` expands the same way (quote it). `/score-block migrate dry-run|apply [radius]` and `migrate undo <report>` replace the plain command blocks near you that only change scores, log an event, tell something or grant an advancement with score blocks (`CommandRuleParser` in core does the conversion). `apply` and `undo` only run on builder and sandbox servers, reports go to `agronet-reports/`, and converted rules have `track` off.

`/score-block set rule <json>` stores a whole rule and refuses one with a problem. `/score-block set once|player-cooldown` and `reset-fired` cover the rest. The editor form shows only the single-effect fields and keeps the rest when it saves.

The block creates its objective when it first fires. A tracked objective (the default) is stored in dunga-dunga under the run's league each time the block fires, and again for every player who leaves. The tracked objectives are listed in `<world>/data/agronet-tracked-objectives.json`. A sandbox has no run, so there the scoreboard changes but nothing is stored.

Editors configure blocks with `/score-block` while looking at one: `give`, `show`, `test` (fires it, ignoring the cooldown), and `set objective|amount|operation|target|radius|holder|cooldown|track <value>`. Anyone on a sandbox slot (s4xx, where the allowlist already limits who joins) can use it, elsewhere it needs the permission node `agronet.scoreblock.edit` (LuckPerms) or permission level 2. `/score-block debug on|off` (or the "Toggle score block debug" key of the client mod, J by default) makes the server report every signal and every fire of a score block to that player. The Agronet client shows each report as a chat line and draws a fading box around the block (green when it fired, orange when it did not, blue for a signal); a player without the client mod gets the chat line only. The client asks for its debug state again on every join. `/score-block debug log on|off` writes the same lines to the server log. The editor opens with `/score-block edit`, with the "Edit the score block you are looking at" key (K by default, changeable in the controls) or by right-clicking the block (sneak to interact normally), on a client that has the Agronet client mod. Whichever way it opens, the editor is an owo-ui screen. The client sends the rule JSON back, and `ScoreBlockEditorServer` checks permission, distance and `ScoreRule.problem()` before it stores it. A rule can also be set with `/data merge block <pos> {rule:'<json>'}`.

