# Working on Inflation

Rules for anyone changing this code, Claude sessions included, set by Olli. The guard tests named here enforce most of
them; a test's failure message says how to fix the code. Fix the code. Don't widen the test.

## Changes and checks
- A pure refactor gives identical output: CI's `model-identity` job (add the `sim-check` label) and `scripts/faunacmp.sh`
  on Olli's PC. A change in behaviour is a separate PR with an A/B on the settled test worlds, and Olli decides.
- Settings are keys in the config file (`t.x=v`, `Config.Key`), never new command-line or `-D` switches. A new mechanism
  that replaces an old one is simply on, with no switch back to the old way.
- No method over 8000 bytes of bytecode, the JIT's limit (`HugeMethodTest`). Split it.

## Guards and their allowances
- `StringKeysTest`, `CrowFliesTest` and `NarrowReceiversTest` list what they let stand, per file, each with its reason.
  When you remove one, lower the count. **Never raise a count or add an entry to get a change through.** CI's
  `ratchets` job (`scripts/ratchets.py`) fails on any rise unless the PR has the `ratchet-up` label, and only Olli adds
  that label. Don't add it yourself, and don't ask another session to.
- Going around a guard is the same as raising it: a stride (`a[3 * p.i + 1]`), kinds packed into one index
  (`k * N + e.ordinal`), a pattern written so the regex misses it.

## Code style
- Arrays indexed by numbers are a red flag. Name the slots with an enum over `EnumFloats` (EnumArrays.kt) or a small class
  read by name (`PatchShares`, `KindPatches` in HuntPatches.kt). Places are `Place`, hexes `Hex`, resident kinds
  `FaunaKind`, not `Int`.
- No `String`-keyed maps in the model, no matching keys by their text, no `!!`, no casts, no `Any`, no reflection (all
  counted by StringKeysTest).
- New rules take the narrowest receiver that has what they read (`Band`, `GroupWorld`, a place, plain arguments), not
  `HexGroups`.
- Units are value classes (`Kg`, `KgM2`, Units.kt).
- A KDoc sits directly above its own declaration. When you add code next to one, add it above the KDoc or below the
  declaration, never between them (StringKeysTest counts stacked KDocs).

## Time
- A week is 6 days, a month 30, a year 360 (Calendar.kt: `DAYS_PER_WEEK`, `DAYS_PER_MONTH`, `DAYS_PER_YEAR`). Never write
  365, 52, or 7 for a week. Reckon from the constants.
- Rates scale with the step's days through the shared helpers (`compound`, `clock.share` / `overTicks`). Don't write
  another linear-in-days share.

## One rule, not copies
Before writing a loop that looks like one the model already has, find it and call it. Copies drift: a fix goes into one
and the other keeps the bug. The shared kernels include:
- `forage` (Feeding.kt): plant-eaters and herds feeding
- `PatchView.meetAndKill` (HuntPatches.kt): hunters meeting and killing game patch by patch, for residents and bands
- `Hazards.crowdDisease`, `Hazards.drowning`
- `HexSmallLife.deposit`: the only way dead matter enters carrion, litter or dung
If your case differs, add a parameter to the kernel. Don't fork it.

## Saved state
- Saves go by field name (`HexSnapshot`) and save everything by default. `@Transient` is only for scratch that is
  rebuilt within the step, for ledgers, and for what is derived again on load. A value that carries from one step to the
  next (or one year to the next) must be saved, or a resumed run drifts from an unbroken one (`SavedStateTest`).
- To move saved fields into a part, use `@field:MovedInto("old", "names")`.
- The world cache key hashes the compiled `world/` classes, line numbers included, except `Hex*`, `Weather*` and the
  other classes in `WorldCaches.makesNoWorld`. Even moving a comment in a keyed class (Calendar, Climate, Terrain...)
  rebuilds every cached world, so batch cosmetic edits there with real world changes. New hex-model classes take a
  `Hex` prefix. The test is by class name, not file: a class without such a prefix in a `Hex*` file (`ShrubPart` at
  the end of HexPlants.kt) counts, so a line added above it in that file rebuilds the worlds too.
