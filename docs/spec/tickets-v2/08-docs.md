# 08: v2 documentation update

**What to build:** update user/developer documentation to match the implemented v2 protocol and features.

Files (docs only; do not touch Java code or tools/):
- README.md: capabilities now include AE full control (scoped topology view, item/fluid storage view and extract/inject,
  pattern add/remove, crafting plan/order/status/cancel, part config view/update), world fluid inspect/transfer, updated
  "not do" boundaries and docs index (link docs/spec/v2.md).
- docs/protocol.md: rewrite for protocolVersion 2 according to docs/spec/v2.md and the actual implemented modules in
  src/main/java/com/koracan/tea/ae/** and core/ContainerApi.java. Document:
  - resource JSON (item/fluid ResourceStack, ResourceKey, ResourceSpec), Select with slot/port/role;
  - inspect fluidPorts, search kind fluid, transfer fluid mode;
  - ae.list, ae.network.get (scope box/around radius|hops/from, filter, boundary links, paging), ae.network.resolve;
  - ae.storage.list/get/extract/inject, dryRun/count/max, AE rules;
  - ae.providers.list, ae.patterns.list/add/remove with PatternSpec and blank-pattern/replacement/delivery semantics;
  - ae.craft.plan/order/list/status/cancel, CPU handles, JobView/CpuView, ae.craft.state event;
  - ae.part.list/get/update with capabilities/settings/settingOptions/priority/filterSlots/oreFilter/upgrades/levelEmitter;
  - debug RPC commands incl. /teadebug setup/addpart (all part types including fluid_storage_bus)/addfluidcell, /tea debug
    tank, item@meta syntax for chest/fill;
  - error codes and v2 boundaries.
- docs/server-setup.md: update debug command docs/safety notes for new test commands.
- docs/development.md: update e2e description (fluid/AE scenarios) and spec link.
Keep docs concise, accurate to actual method names/params/response fields (verify in code, not just spec). Do not claim
features not implemented.

Acceptance:
- [ ] README.md, docs/protocol.md, docs/server-setup.md, docs/development.md updated consistently with code/spec.
- [ ] No Java/tool files touched; report commit sha and any discrepancies found between spec and implementation.
