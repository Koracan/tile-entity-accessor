# 04: AE pattern providers: list, decode, encode, add/remove

**What to build:** the pattern methods from `docs/spec/v2.md` "AE patterns": `ae.providers.list`,
`ae.patterns.list`, `ae.patterns.add`, `ae.patterns.remove`. Blocked by 01 and 02. Work only in new files under
`com.koracan.tea.ae.patterns` and tests under `src/test/java/com/koracan/tea/ae/patterns`. Do not edit
`TeaRuntime`, shared ae files, core, or other packages; report wiring to lead.

Requirements:

- New `AePatternsApi implements ApiModule` registering the four methods; service with an access seam + AE2 adapter
  using `AeNetworkIndex`/`AeResourceJson` (ticket 02) and `IInterfaceHost`/patterns inventory. Unit-test service
  with fake access where possible (validation, slot choice, transaction logic, JSON shapes).
- `ae.providers.list`: enumerate grid nodes whose machine is `IInterfaceHost`, optional box filter, paging; include
  node handle, pos/side/type/name, patternSlots {size, used}. Deterministic ordering/paging.
- `ae.patterns.list`: decode occupied pattern slots via `ICraftingPatternItem.getPatternForItem(ItemStack, World)`
  (handle PatternHelper and UltimatePatternHelper/fluid patterns); return condensed inputs/outputs generic resource
  stacks, type crafting/processing, substitute flags, valid=false if decode fails; filters provider/box/query; paging.
- Encoding: build encoded pattern ItemStack matching AE2's NBT:`in`/`out` lists of `IAEStack.toNBTGeneric()`
  compounds (supports item/fluid), `crafting:true` for crafting (use `encodedPattern` item and 9-cell row-major grid),
  processing use `encodedUltimatePattern` item (inputs 1..9, outputs 1..9), flags substitute/beSubstitute; optional
  author/encodedAt. Validate via `ICraftingPatternItem.getPatternForItem` before writing (crafting pattern must match
  a real world recipe via PatternHelper). No tunnel/input-only creation.
- `ae.patterns.add`: validate provider belongs to network and is IInterfaceHost; slot omitted = first empty; occupied
  requires replace:true; consume exactly one blank pattern from network item storage through AE monitor
  simulate/modulate; when replacing, deliver old pattern to network item storage (simulate first; fail no change if
  no room); write via patterns inventory `setInventorySlotContents` + interface save hook so AE's
  `onChangeInventory -> updateCraftingList` runs; verify recognized (e.g. interface crafting list/ICraftingGrid
  patterns); on failure roll back slot and return/reinject blank pattern best effort.
- `ae.patterns.remove`: clear slot via same AE inventory path; deliver encoded pattern to world `to` selection
  (item slots, simulate first) or default network item storage inject; if delivery fails no change; return removed
  PatternView.
- Error codes per spec; all mutations tick-thread only; obey AE rules (blank pattern consumption, storage capacity).

Acceptance:
- [ ] `scripts/gradle spotlessApply && scripts/gradle build` passes.
- [ ] Unit tests for spec validation, slot selection, pattern view JSON, transaction state with fake access pass.
- [ ] Report module class/constructor for lead wiring, exact encoding fields used, and e2e caveats (e.g. crafting
  pattern validation requirements).
