<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:start -->
## Plugin Context

### Spatial Accessibility Runtime Fast Path

For gameplay or a business goal, load the `spatial-accessibility` Skill directly.
Reject requests requiring real-time reactions before code, device queries or dispatch.
Unknown scenes fail closed. A supplied source-proven static initial state uses one goal
call without an extra setup query; cosmetic NPC movement alone does not reject the task.

For a clear single action, when project instructions already declare the CLI entry, device,
package, target and action arguments, use this fast path:
- execute exactly one declared `interact act` command, one `interact route` command for a
  Contract-declared cross-surface target, or one `interact batch` command for multiple
  ordered actions;
- do not read additional plugin context, invoke a Skill, inspect source, query first, call
  `--help`, or repeat a performed mutation;
- use `--action <string-key>` and `--arguments '<json-object>'`; never use `--args`,
  `--key`, or put JSON after `--action`;
- append `--refresh never --compact --format json` for local transform actions;
- return dispatch results separately from application goal completion; `performed` is not
  completion evidence.

Exact single-action shape:

```bash
pico-cli interact act --device <serial> --package <package> \
  --semantic-id <semantic-id> --action <string-key> \
  --arguments '<json-object>' --refresh never --compact --format json
```

Exact cross-surface shape:

```bash
pico-cli interact route --device <serial> --project <app-project> \
  --component <contract-id> --action <string-key> \
  --arguments '<json-object>' --compact --format json
```

For development, authoring, audit, unknown targets or arguments, ambiguity, or runtime failure, read `./PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md` for the full PICO Spatial plugin guidance.
<!-- pico-cli:plugin-context:pico-spatial-agentic-tools:end -->

---

## Christmas Genesis Lab (创世实验台·圣诞奇境) Project Guidance

### Project Overview
- **App Name**: 创世实验台·圣诞奇境 (`Christmas Genesis Lab`)
- **Package**: `com.genesislab.christmas`
- **Target SDK**: PICO Spatial SDK `6.3.4` (Android `compileSdk=35`, `minSdk=35`, `targetSdk=35`, Kotlin `2.1.20`, AGP `8.13.2`, `arm64-v8a`)
- **Architecture**: Full-room MR (`DefaultStage`, `StageStyle.Mixed`) with floating compact alchemy ring workbench + zero-setup 3-tier room sensing (`PlaneTrackingManager` + `MeshTrackingManager` + instant floor/livingroom fallback) + room-scale placement (table props, floor-roaming creatures, floor landmarks, wall decor, room-wide snowfall/frost/aurora/flying sleigh) + 2 on-demand SpatialUI windows (`codex`, `room_panel`).
- **Full Design**: Read `docs/DESIGN.md` before writing code.

### Hard Engineering Rules (Non-Negotiable)
1. **100% SpatialUI, Zero Material**: All 2D Compose UI MUST use SpatialUI (`com.pico.spatial.ui.design.*`, wrapped in `PicoTheme`, using `PicoTheme.colorScheme.*` and `PicoTheme.typography.*`). NEVER import `androidx.compose.material*` or add `ui-tooling` dependencies.
2. **Build on DevBox, Debug on Local Emulator**:
   - Do NOT run `./gradlew` locally on macOS (Android SDK lives on `devbox`).
   - Run builds & unit tests via `bash scripts/build-devbox.sh :app:testDebugUnitTest` or `:app:assembleDebug`.
   - Deploy via `bash scripts/deploy-emulator.sh`.
3. **ECS & Threading Discipline**:
   - All per-frame 3D animations (creatures patrolling floor, snowfall, sleigh flight, aurora shimmer, magnetic orb fly-in, gift bounce) MUST run inside ECS `System` with zero per-frame heap allocation where possible — NEVER inside Compose recomposition loops.
   - All Entity/Component/Transform/Material mutations MUST run on `@MainThread`.
   - Entity names MUST use `snake_case` only (NEVER hyphens `-`, which Spatial SDK rejects).
   - NEVER register two `detectSpatial*` recognizers in the same `.pointerInput` modifier block.
   - Never occlude the real room with opaque box walls/floors/ceilings; preserve `StageStyle.Mixed` passthrough clarity at all times.
   - Track all custom `MeshResource` / `Material` / `ShapeResource` / `PhysicsMaterialResource` in `SceneResourceRegistry` and destroy/close/cancel everything cleanly on teardown.
4. **Asset Packaging**:
   - Keep `.usdz`, `.glb`, `.gltf`, `.bundle`, `.wav`, `.ogg` in `androidResources.noCompress`.
   - All GLB models: meters, right-handed +Y up, -Z forward, embedded 4-byte aligned binary buffer, POSITION min/max, unit normals, linear vertex color `COLOR_0` + white `baseColorFactor` (or explicit PBR baseColorFactor + emissiveFactor for glowing lights/stars), bottom-center pivot for standing props/creatures/trees, center pivot for orbs, back-center pivot (+Z facing out of wall) for wall decor!
