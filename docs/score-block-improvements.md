# Score block improvements

Proposed changes to the Agronet score block (`agronet:score_block`, 1.21.8 module).

## Status

All sections are built, except what is listed under "Not built" below. Each item names where it is in the code, `core/.../scoreblock` unless stated.

- Phase 0 (partly): the datapack's `scoreboard players operation` lines are 510 `+=`, 186 `=`, 5 `*=`, 4 `%=` and 3 `-=`, with no `/=`, `<` or `>`. So `add-from`, `copy`, `multiply`, `modulo` and `remove-from` exist and `divide`, `min-from` and `max-from` do not. Command counts in the datapack are 3,733 `function`, 1,812 `log-event`, 973 `tellraw`, 444 `advancement` and 4 `title`, which is why events, messages and advancements were built and titles were not. Which functions command blocks call is not in the datapack, so that part of Phase 0 still needs a world.
- Section 1, conditions: `rule/Condition.kt`. Checked per credited player or holder. `/score-block test` and the debug output name the failed condition. A missing score counts as 0, and `score` reads the credited player unless it has a `holder`.
- Section 2, effects: `rule/ScoreEffect.kt`. The flat fields still work and are read as one effect.
- Section 3, operations: `reset`, `min`, `max`, `copy`, `add-from`, `remove-from`, `multiply`, `modulo`.
- Section 4, targets: `nearest-player`, `selector` (`rule/PlayerSelector.kt`) and an effect's `also` holders.
- Section 5, triggers: `rising`, `falling`, `both`, `while-powered`, `minPulseTicks`, `maxFires`, `maxFiresPerPlayer`. `SignalTracker.kt` decides, the block entity schedules the checks.
- Section 6: `once`, `playerCooldownTicks`, kept in the `RunLedger` (run state), as proposed. A sandbox clears it with `/score-block reset-fired`.
- Section 7: `events` (stored like `/log-event`, so `game-started`, `game-ended` and `game-won` change the run state), `messages` (`&` color codes and `{player}`) and `advancements`. A test sends messages but stores no event and grants no advancement.
- Section 8: tracked storage stores the score each objective ended with, `track` is per effect, and `/score-block tracked` shows what made an objective tracked since the server started.
- Section 9: `/score-block list`, `copy`, `paste`, `set rule <json>` (validated), `set once|player-cooldown|trigger|min-pulse|max-fires|max-fires-per-player`, the client overview (key U), a JSON editor button, and `/score-block migrate dry-run|apply|undo` (`migrate/CommandRuleParser.kt`, `mc-1_21_8/.../ScoreBlockMigration.kt`). Migration replaces a command block with a score block, as `rewrite-blocks` does, only on builder and sandbox servers, and `undo` puts the command block back from the report in `agronet-reports/`. Converted rules do not track, so a migration stores nothing new.
- Section 10: `version`, unknown fields warn, a rule this Agronet cannot read is written back unchanged, and the rule model has tests.

Not built:

- `divide`, `min-from`, `max-from` and `title`, which the datapack does not use or barely uses.
- The migration helper handles single commands only: `scoreboard players add|remove|set|reset|operation`, `log-event`, `tellraw` with plain, colored or bold text, and `advancement grant ... only`, each with `execute if|unless score` in front. Chains, conditional blocks, `execute as|at`, minecarts and named players stay command blocks and the report says why.
- `/score-block set` commands for `if` and for adding or removing one effect. Use the JSON editor or `set rule`.
- Editing effects and conditions in the form of the editor. They are kept when it saves, and the JSON button edits them.

## Why

The score block changes one scoreboard value when it gets a redstone signal. A comparison with the Brilliance datapack (`../Brilliance/Brilliance Datapack`, 2,178 functions) shows how little of it the block can replace today:

- About 2,980 `scoreboard` commands in the datapack. 2,063 are `set`, 914 are `add`, 708 are `operation`, 25 are `remove` and 31 are `reset`.
- About 1,408 of the `add`/`remove`/`set` lines sit behind an `execute` prefix, so they depend on game state. The block fires unconditionally.
- 708 `operation` lines copy or combine scores. The block applies only a constant.
- Most `$dungeon` and per-player counters come in pairs (a player score plus the same score on `$dungeon`). The block needs two blocks for one event.
- The rest of the datapack (summons, setblocks, data, advancements, tellraw logs) is not scoring and stays out of scope.

The goal is to let a world built from vanilla redstone plus score blocks express the conditional and multi-step scoring that the datapack does with `execute` chains, without turning the block into a general command runner.

The numbers come from grep over the datapack and a few sampled functions. Which functions command blocks call, and so how many are purely redstone-driven, has not been mapped yet (see Phase 0).

## Constraints

- The rule JSON is part of the world format. New fields must be optional, and a rule without them must behave exactly as today.
- A rule is stored in the block entity `rule` tag and travels with copies and snapshots, so a rule must be self-contained and must not refer to other blocks by position.
- Keep the block declarative. A rule is data, validated on load, not a script.
- Put logic in `core` (no Minecraft types) and keep the Minecraft adapter in `mc-1_21_8`, as the existing `scoreblock/` package does.

## 1. Conditions (gating)

Highest priority. A rule gets an optional `if` that must pass before any effect applies. Without it, behavior is unchanged.

### Condition types

| Type | Meaning | Datapack equivalent |
|---|---|---|
| `score` | Compare a score of a holder or player with a constant: `=`, `!=`, `<`, `<=`, `>`, `>=` | `if score $dungeon x matches 3..` |
| `score-vs-score` | Compare two scores | `if score a x < b y` |
| `tag` | Player has or lacks a tag | `@p[tag=do2.received_shulker]` |
| `team` | Player is on a team | `@a[team=do2.players]` |
| `game-state` | Run state: started, ended, won | `gameStarted` in `RunContext` |
| `run-type` | Run type or league slug | per-league function variants in `replacements/` |
| `fired` | This block already fired in this run, or this player already triggered it | once-per-run guards |

### Combinators

`all`, `any` and `not` wrap a list of conditions, so a rule can say "score x >= 3 and not already fired".

### Where conditions apply

- A condition on the whole rule decides whether anything happens.
- When the target is several players (`run-players`, `nearby-players`), a per-player condition (`tag`, `team`, `score`) filters who is credited. This replaces most `@a[...]` selector filters.

### Open questions

- Which score a `score` condition reads: the credited player, a named holder, or either. Proposal: an explicit `holder` field, defaulting to the credited player.
- What happens when a condition names an objective that doesn't exist yet. Proposal: treat a missing score as 0, as vanilla does for `matches` on an unset score.
- Whether a failed condition should be visible. Proposal: `/score-block test` reports which condition failed.

## 2. Multiple effects per block

Today one block changes one objective. Datapack events usually change the player and `$dungeon` together.

- Replace the single objective/operation/amount with a list of `effects`, each with its own objective, operation, amount and target. The existing flat fields stay valid and are read as a one-item list.
- One condition set and one cooldown for the whole block, so the effects stay consistent.
- Optional per-effect `if` for the case where only one effect is gated.

This halves the block count for the most common pattern (player counter plus `$dungeon` counter).

## 3. More operations

The block supports `add`, `remove` and `set`.

- `reset`: clears the score (31 datapack uses).
- `min` and `max`: keep the lower or higher of the current score and the amount.
- `copy`: set a score from another score (`from` objective and holder). Covers the common `scoreboard players operation` copy case.
- `add-from`: add another score instead of a constant.
- `multiply`, `divide`, `modulo`: only if a real use turns up in Phase 0. The datapack's 708 `operation` lines need sorting by operator before deciding.

Whether tracked storage keeps working for non-constant results needs checking (see Tracking).

## 4. Targets

- `selector` target: a restricted set of filters (`tag`, `team`, `distance`, `limit`, `sort`) instead of free selector syntax. This avoids parsing arbitrary vanilla selectors in `core`.
- `nearest-player` with a radius (the rusty-repair pattern: nearest player within 10 blocks).
- Several targets in one effect, so a player and `$dungeon` can share one effect entry (a simpler alternative to section 2 for the common pair case).

## 5. Triggers other than the redstone rising edge

- Falling edge, or both edges.
- Fire on every tick while powered, with the cooldown acting as the rate limit.
- Fire count limits: `max-fires` per run, or per player.
- Pulse length filter, to ignore flicker from a clock.

## 6. Cooldown and once-per-run

- Per-player cooldown, not only per-block.
- `once-per-run` and `once-per-player` flags, backed by the run state, so a reset of the run clears them. These are the "already fired" guards the datapack builds with extra scores.
- Decide where the fired state lives: the block entity (travels with the world, so a snapshot would carry a stale "already fired") or run state (cleared by a new run). Proposal: run state.

## 7. Side effects beyond scores

Keep these small and declarative.

- `message`: chat text to the credited players, replacing the `tellraw` lines that accompany most datapack score changes. Needs a text format decision (plain text with color, or Minecraft JSON text).
- `event`: post a named Agronet event to dunga-dunga when the block fires, replacing the `log-event` calls (112 in the datapack).
- `advancement`: grant an advancement (93 `advancement` commands). Lower priority.

Arbitrary command execution is explicitly not proposed. It would remove the reason for the block being data.

## 8. Tracking

Tracked objectives are stored in dunga-dunga each time a block fires and again when a player leaves.

- Decide how tracking works with `copy`, `min`, `max` and conditions. Proposal: store the resulting score value after the effect, not the delta.
- Per-effect `track`, so a block can track one objective and not another.
- Make the tracked objectives list (`data/agronet-tracked-objectives.json`) show which block or rule added each entry, to debug unexpected tracking.

## 9. Authoring and migration tooling

Writing JSON per block by hand does not scale to hundreds of blocks.

- `/score-block set` support for the new fields (`if`, `effect add|remove`, `once`).
- `/score-block copy` and `paste`, or a named preset, so repeating a rule is one command.
- A `/score-block list` that reports every block in an area with its rule, and flags blocks with no objective or an invalid rule.
- Highlight mode: show where blocks are and whether they are powered.
- A migration helper in the style of `rewrite-blocks dry-run|apply|undo`. It would read a command block that does one of the supported score patterns and propose the equivalent score block rule, writing a report to `agronet-reports/`. Needs a decision on whether it replaces the command block or sits beside it.
- A rule validator shared by the commands and world load, so a bad `/data merge` rule gives an error in chat instead of failing silently when the block fires.

## 10. Format and compatibility

- Add a `version` field to the rule JSON before the first incompatible change, so old worlds migrate on load.
- Unknown fields: ignore with a warning, so a newer world still loads on an older jar.
- Keep field names stable and document each in one place. The names are part of the world format.
- Cover the new rule shapes with tests in `core` (engine, conditions, serialization round trip), as `scoreblock/` is already independent of Minecraft.

## Suggested order

0. **Map the datapack.** Find which functions are called from command blocks and which score changes are plain. Sort the 708 `operation` lines by operator. This tells us which of sections 3 to 5 earn their cost. No code.
1. **Conditions** (section 1) with `score`, `tag`, `team`, `game-state` and `all`/`any`/`not`. Includes validation and `/score-block test` explaining a failure.
2. **Multiple effects** (section 2) and `reset` plus `copy` (section 3).
3. **Once-per-run and per-player cooldown** (section 6).
4. **Authoring tooling** (section 9): list, copy and paste, and set support for the new fields.
5. **Messages and events** (section 7), then selector targets (section 4) and extra triggers (section 5) if Phase 0 shows demand.
6. **Migration helper** (section 9), once the rule format is stable enough to generate.

## Out of scope

- Replacing non-score datapack logic: entity spawning, `setblock`, `data`, dungeon reset states, advancements, the entity controller.
- Running arbitrary commands from a block.
- Per-tick or game-event triggers that do not come from redstone (item pickup, advancements). These belong in Agronet listeners.
