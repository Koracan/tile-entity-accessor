# 06: AE part configuration: list, get, update

**What to build:** the methods from `docs/spec/v2.md` "AE part configuration": `ae.part.list`, `ae.part.get`,
`ae.part.update`. Blocked by 01 and 02. Work only in new files under `com.koracan.bea.ae.config` and tests under
`src/test/java/com/koracan/bea/ae/config`. Do not edit `BeaRuntime`, shared ae files, core, or other packages;
report wiring to lead.

Requirements:

- New `AePartConfigApi implements ApiModule` registering three methods; service with access seam + AE2 adapter using
  `AeNetworkIndex`/`AeResourceJson`/`AeNodeRef`. Generic capability detection over AE2 interfaces:
  - settings: `IConfigurableObject.getConfigManager()` (or host implements IConfigManagerHost? inspect actual
    classes: TileInterface/PartInterface expose config manager via DualityInterface/getConfigManager;
    PartUpgradeable implements IConfigurableObject; some hosts implement IConfigurableObject via getConfigManager)
    -> export settings {name: enum name}, settingOptions from Settings.getPossibleValues(); update via
    `putSetting`/host `updateSetting` as needed to persist/refresh.
  - priority: `IPriorityHost.getPriority/setPriority` (+ save/notify if available).
  - filter: `IIAEStackInventory.getAEInventoryByName(StorageName.CONFIG)` and/or
    `ISegmentedInventory.getInventoryByName("config")` returning IAEStackInventory / AppEngInternalAEInventory /
    AppEngInternalInventory; read/write generic item+fluid stacks with `AEStackType.toNBTGeneric`/from NBT or
    Inventory wrappers; expose filterSlots array (length live size, ResourceStack JSON or null), update requires
    same length full replacement, validate all before writes, then save/markDirty/saveAEStackInv/saveChanges.
  - oreFilter: `IOreFilterable`.
  - level emitter: `ILevelEmitter` threshold/stored; `IAdvancedLevelEmitter` slots (threshold/active/inverted/stored).
  - upgrades: read-only counts from `IUpgradeableHost.getInstalledUpgrades` for non-zero Upgrades (report what is
    available).
  - patternProvider capability = machine instanceof `IInterfaceHost`; no pattern editing here.
- `ae.part.list`: nodes with at least one capability, optional box, paging deterministic; part.get/update shape per
  spec; validate patch fully before applying; unknown node -> -32000; unsupported field/capability -> -32002; invalid
  setting/value/length/filter resource -> -32602. After update return fresh read view. Tick-thread only.
- Include adapters that work for Interface (tile+part), Storage Bus, Import/Export Bus, Level Emitter (basic;
  advanced best effort), and generic configurable parts. Unit tests: config patch validation/apply logic with fake
  access, resource stack conversion/roundtrip where testable; service tests for capabilities/JSON shape/errors.

Acceptance:
- [ ] `scripts/gradle spotlessApply && scripts/gradle build` passes.
- [ ] Unit tests pass; report module class/constructor for wiring, which concrete part APIs were verified from the
  dev jar, and e2e caveats (e.g. how settings persist/notify, filter slot counts).
