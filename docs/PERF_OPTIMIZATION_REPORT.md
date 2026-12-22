# Performance Optimization Report — Christmas Genesis Lab (`com.genesislab.christmas`)

> **Date**: 2026-12-20  
> **Target SDK**: PICO Spatial SDK `6.3.4` (PICO OS 6, `arm64-v8a`, `compileSdk=35`, Kotlin `2.1.20`)  
> **Baseline Commit**: `6892e6c` (`baseline_6892e6c.apk`, `44.8 MiB`, `DEBUGGABLE`)  
> **Optimized Build**: `dist/app-debug.apk` (`43.4 MiB`, `DEBUGGABLE`)  
> **Verification Harness**: Solo `Pico_Emulator_6_3` (`emulator-5554`, `livingroom_night`, quiet host, zero competing emulators/Blender/Unity/FFmpeg)  
> **Session Artifacts**: `session-output-ab-clean-20261220-053620/` (gitignored local capture bundle)

---

## 1. Executive Summary

Following a full trace-driven profiling and optimization campaign across **3D/texture assets**, **ECS & spatial VFX rendering**, and **SpatialUI / Store / Room Tracking / Persistence / Audio**, clean quiet-host back-to-back A/B Perfetto + FastPerf verification confirms that **all P0 and P1 performance bottlenecks identified in baseline `6892e6c` have been eliminated** with **zero visual regression** and **zero crashes or warnings**.

### Key Headline Gains (Clean Solo Quiet-Host A vs B)

| Domain | Metric | Run A: Baseline (`6892e6c`) | Run B: Optimized | Improvement |
|---|---|---:|---:|---:|
| **3D Geometry** | `3D Mesh Vertex Count` (full avg / max) | `632,346` / `4,188,315` | **`169,596` / `988,552`** | **-73.2% avg / -76.4% max** |
| **3D Geometry** | `3D Mesh Triangle Count` (full avg / max) | `128,703` / `712,662` | **`57,569` / `377,562`** | **-55.3% avg / -47.0% max** |
| **Draw Calls** | `Draw Call Count` (full avg / peak `25-30s` avg / max) | `435.0` / `701.9` / `2,270` | **`265.1` / `440.4` / `1,481`** | **-39.1% / -37.3% / -34.8%** |
| **Vulkan Submit** | `vkCmdDrawIndexed` calls (30s) | `687,311` (`233.4 ms`) | **`352,103` (`120.8 ms`)** | **-48.8% calls / -48.2% ms** |
| **Vulkan Pipelines** | `vkCreateGraphicsPipelines` count / total ms | `109` / `702.98 ms` | **`41` / `319.25 ms`** | **-62.4% count / -54.6% ms** |
| **SPR Backpressure** | `Choreographer#endSpatialFrame` total / avg / peak max | `6,678.7 ms` / `4.11 ms` / `151.24 ms` | **`3,493.3 ms` / `2.05 ms` / `28.73 ms`** | **-47.7% / -50.1% / -81.0%** |
| **App Main Thread** | `doFrame` avg / p50 / p90 / p95 (dedup `0-30s`) | `6.83` / `3.10` / `15.50` / `21.51 ms` | **`4.13` / `1.75` / `8.46` / `13.59 ms`** | **-39.5% / -43.5% / -45.4% / -36.8%** |
| **App Frame Budget** | `doFrame` `>11.11 ms` / `>16.67 ms` / peak max (`25-30s`) | `277` / `111` / `156.29 ms` | **`113` / `50` / `64.21 ms`** | **-59.2% / -55.0% / -58.9%** |
| **ECS Tick** | `System_Update: ChristmasEcsSystem` avg / peak avg | `1.22 ms` / `1.62 ms` | **`0.74 ms` / `0.95 ms`** | **-39.3% / -41.4%** |
| **SPR Frame Engine** | `OpenXRClientSpatialCPUTime` `>16 ms` frames / peak max | `295` (`15.4%`) / `161.49 ms` | **`175` (`8.6%`) / `35.70 ms`** | **-40.7% / -77.9%** |
| **Steady-State CPU** | 15s Full-Room FastPerf App CPU% avg (max) | `24.92%` (`28.0%`) | **`11.66%` (`20.0%`)** | **-53.2% avg (-28.6% max)** |
| **Memory & GC** | ART GC cycles / GC time / freed heap | `29` / `741.9 ms` / `376.9 MiB` | **`21` / `456.2 ms` / `213.6 MiB`** | **-27.6% / -38.5% / -43.3%** |
| **VRAM / Assets** | `Texture2D Memory` max / `Mesh Memory` max | `25.13 MiB` / `9.46 MiB` | **`20.84 MiB` / `6.71 MiB`** | **-17.0% (-4.28 MiB) / -29.0%** |

---

## 2. Measurement Environment & Emulator Caveats

> [!IMPORTANT]
> **Emulator Reference-Only Caveat**: All captures were collected on `Pico_Emulator_6_3` (`pico_spaceos_emulator_arm64`, `DEBUGGABLE` APK) rather than physical PICO Space Pro (`swan`) 90 Hz hardware. Emulator measurements are **strictly for controlled A/B relative verification and reference only**, and are **not equivalent to real-device performance**:
> - **60 FPS Frame-Rate Cap**: Emulator frame rate is capped at ~60 FPS (`persist.emulator.vsync_adjust.enable = true`). Readings at or above 60 FPS reflect the emulator ceiling / dynamic vsync pacing, **not** 90 Hz headroom.
> - **GPU Telemetry Unavailable**: `gpuUsage`, `gpuFreq`, and GPU memory counters report `0` on the emulator and are never used as GPU usage proof.
> - **Fixed CLI/ADB Overhead**: Measured prior to Run A via `pico-cli shell --device emulator-5554 -- true` (3 samples: `[209.75, 202.50, 205.98] ms`, **median `205.98 ms`**).
> - **Debuggable APK**: Both APKs are `DEBUGGABLE` (`check_debuggable.py = DEBUGGABLE`) without R8 shrinking or Baseline Profiles, which inflates one-time Compose first-composition and ART JIT overhead relative to release builds.

### Test Protocol & Preflight Hygiene

1. **Host Quiet Gate**: Confirmed `0` competing `qemu-system`, `PICO Emulator`, `blender`, `Unity`, `ffmpeg`, or `camera-worker` processes before launching solo `Pico_Emulator_6_3`.
2. **Mandatory Read-Only Preflight**: `persist.emulator.vsync_adjust.enable = true` (read-only context), 8s idle FastPerf `verdict = "ready"`, `baseline_eligible = true`, `source_samples = 7/7`, `sysFps p50 = 69` (min `65`, max `75`).
3. **Reproducible 30s Stress + 15s Steady-State Script** (identical for Run A and Run B on the same emulator instance, 5s cooldown between runs, identical persisted room state `Lv.5 | 21/37 | 2 attachments`):
   - `force-stop` -> `pico-cli app launch` -> wait foreground -> `2.5s` settle -> `spatial-trace start --channel perfetto,fast-perf`
   - `T+0.5s`: Click `"30s奇境"` (`DemoDirector`: 25 sequential syntheses + 4 dress-up beats)
   - `T+10.0s`: Click `"图鉴"` (open Codex `SpatialStubActivity` window)
   - `T+18.0s`: Click `"房间"` (open Room `SpatialStubActivity` window)
   - `T+24.0s`: Click `"网格"` (toggle live `SpatialMesh` frost wireframe overlay ON)
   - `T+30.0s`: `spatial-trace stop` -> immediately run 15s full-room steady-state `pico-cli perf live run`
4. **Trace Identities (dynamically probed via `spatial_probe.py --detail`, never hardcoded)**:
   - **Run A (Baseline)**: `30.366s` (`460 MiB`), app `upid=4` (`pid=3765`), frame-driving thread `islab.christmas` `utid=6`, SPR `upid=2` (`Eng-Render` `utid=1159`, `Spatial_Main` `utid=1132`).
   - **Run B (Optimized)**: `30.354s` (`344 MiB`), app `upid=393` (`pid=4640`), frame-driving thread `islab.christmas` `utid=400`, SPR `upid=351` (`Eng-Render` `utid=1177`, `Spatial_Main` `utid=1149`).

---

## 3. Trace-Driven Optimization Campaign Summary

All changes targeted bottlenecks directly proven in the Phase 1 baseline trace (`session-output-baseline-20261220-045136/`):

### 3.1 Asset & 3D Geometry Pipeline (`tools/perf/optimize_assets.py`)
- **GLB Micro-Primitive Merging & Parametric Rebuild**: Reduced raw GLB set from `43 -> 42` models, **`292 -> 150` primitives (-48.6%)**, and **`96,124 -> 64,396` triangles (-33.0%)** while preserving `0.0000%` AABB drift and 100% articulated creature joint hierarchies (`prop_reindeer`, `prop_arctic_fox`, `prop_penguin`, `prop_snowman`, `prop_christmas_elf`, `prop_gingerbread_man`).
  - Full-room instanced GLB load cut by **-51.0% draw calls** (`304 -> 149` / `316 -> 157`) and **-44.7% to -50.7% triangles** (`130.3k -> 72.1k` / `155.0k -> 76.5k`).
  - Converted `decor_ledge_snow.glb` icicles from `BLEND` (`1,920` tris/instance) to crisp high-gloss `OPAQUE` PBR (`0` `BLEND` tris, `-85.3%` to `-94.6%` instanced `BLEND` geometry).
  - Rebuilt dense snow blankets (`decor_floor_snow_blanket`: `5,472 -> 996` tris, `1` opaque prim) and hero trees/house/gift (`prop_glowing_tree` `12->4p`, `prop_xmas_tree` `7->3p`, `prop_gingerbread_house` `11->4p`, `prop_gift_box` `5->2p`, `prop_fireplace` `18->4p`, `decor_ceiling_garland` `8->3p`).
- **Fire Flipbook Texture Right-Sizing & Asset Cleanup**: Downscaled `fire_hearth_00..15.png` from `256x256` to `128x128` straight-alpha RGBA (Lanczos-3, zero dark halo; **-75% VRAM**, `4.0 -> 1.0 MB`, `-759 KB` disk). Deleted unused `box.usdz` and `decor_snow_drift.glb` (`-364 KB`), and losslessly fast-started `bgm_christmas_waltz.m4a` (`moov` before `mdat`). Total `noCompress` APK asset footprint reduced by **`~2.30 MB`**.

### 3.2 ECS, Spatial Rendering & VFX Pipeline (`spatial/*`, `room/SpatialMeshFrostRenderer.kt`)
- **Lazy Paced Textures & Off-MainThread Sprites (`SceneResourceRegistry.kt`)**: Removed eager `init` upload of 32 fire flipbooks (which caused `632.10 ms` synchronous `CreateTextureFromBitmap` startup blocking in Phase 1); fire flipbooks now decode on `Dispatchers.Default` lazily on first fireplace/candle spawn and upload strictly paced at `1 / 24ms`. Moved all 4 procedural sprites to `64x64` on `Dispatchers.Default`, added `unlitOpaque()` and non-fadeable `LightPoint` (eliminating `~334` peak `OpacityControllerComponent`s), and shrank static `Poses` LUTs by **-86.6%** (`46,652 -> 6,242` objects).
- **Atmosphere & Mood Light Overdraw Reduction (`RoomChristmasAtmosphere.kt`, `RoomMoodLights.kt`, `RoomWorldRenderer.kt`, `WorkbenchRingView.kt`)**:
  - Moved snowflakes (`72 -> 36`), golden motes (`18 -> 10`), frost glints (`24 -> 12`), garland LED cores, sleigh trail stars (`18 -> 8`), and workbench selection halos/arcs to `unlitOpaque` with 20–30 Hz staggered updates.
  - Eliminated temporary 180-entity garland and 21-entity/table frost fallback entity churn.
  - Trimmed near-eye `ColdBreath` (`5 -> 2` lower-edge puffs), `WorkbenchRingView` always-on transparent orb spheres/tori (`-14` near-eye transparent draws), `RoomMoodLights` (`33 -> 14` quads at 15 Hz), `DynamicFireplaceFire` (`34 -> 14` draws with 12 Hz staggered hearth flipbooks — `-73%` material swaps/s), and `TreeLights` (`26 -> 12` draws at 18 Hz).
- **Creature Articulation & Lighting (`FloorCreatureSystem.kt`, `ChristmasLightingRig.kt`)**: Skipped steering/axis updates while stationary, throttled joint articulation to 30 Hz staggered, scoped `ArticulatedRig` lookups by species, shrank `Axis` LUT density 8× (`800/m -> 100/m`), disabled directional shadow flags (`castsShadowEnabled = false`), tightened point light radii, and gated intensity writes at 20 Hz.
- **Mesh Wireframe Cap & Geometry Signature Cache (`SpatialMeshFrostRenderer.kt`)**: Capped live wireframe `MeshAnchor` overlays to top `10` structural anchors (`>= 12` tris, `>= 0.25 m²`), cached `GeometrySignature(vertexCount, indexCount, 2cm boundsHash)` so unchanged anchors update pose in-place without destroy/recreate churn, and paced new builds to `1 / 60ms` — cutting peak `meshResourceCount` from **`90 -> 29` (-67.8%)** and peak `vkCreateBuffer` max stall from **`140.11 ms -> 4.26 ms` (-97.0%)**.

### 3.3 SpatialUI, Store, Room Tracking, Persistence & Audio (`content/*`, `core/*`, `audio/*`, `room/RoomSpatialManager.kt`)
- **Zero-Amplification State & Structural UI Diffing (`ChristmasGameStore.kt`, `ChristmasTheme.kt`, `ChristmasSceneController.kt`)**: Made `ConsumeEvents` silent (no `revision` bump or 2× observer recomposition), decoupled subsystem syncs (`world`/`creatures`/`atmosphere`/`lightingRig`/`roomSpatialManager`) by structural diff, replaced `referentialEqualityPolicy()` with window-scoped structural predicates (`sameDockUiState`, `sameCodexUiState`, `sameRoomWindowUiState`), and slimmed startup GLB prewarm from `34 -> 10` core models deferred `400ms`.
- **Lazy SpatialUI & Cached Badges (`HomeStage.kt`, `ChristmasCodexWindow.kt`, `ChristmasRoomWindow.kt`)**: Replaced non-lazy `ElementPalette` (`Row.horizontalScroll`) with `LazyRow` and `ChristmasRoomWindow` scroll stack with a single `LazyColumn`, cached `OrbBadgeStyle` via `drawWithCache`, and memoized hints/dress-up queries (`TextStringSimpleNode::measure` calls **-54.6%**).
- **Throttled Room Tracking, Debounced Persistence & Async Audio (`RoomSpatialManager.kt`, `ChristmasSaveRepo.kt`, `ChristmasAudioEngine.kt`)**: Coalesced raw `AnchorUpdate` bursts with a 5cm/4° jitter filter and 500ms trailing publish throttle; coalesced saves via 750ms `DebouncedSaveDispatcher` with single-`fsync` atomic temp-rename + async `ResetProgress` deletion; moved `12x SoundPool.load` + `MediaPlayer` init off MainThread onto `Dispatchers.IO`.

---

## 4. Comprehensive A vs B Quantitative Comparison

> *Note on `doFrame` deduplication*: Android emits nested `Choreographer#doFrame - resynced` child slices inside resynced frames. All App `doFrame` and App FPS rows below filter strictly to unique parent `Choreographer#doFrame` slices (`name NOT LIKE '%resynced%'`) for exact frame accounting.
> *Note on Phase 1 Noisy Baseline*: Included in the final column purely as historical context showing how the same baseline APK collapsed under host CPU/GPU contention (`session-output-baseline-20261220-045136/`). All deltas compare **Clean Run A vs Clean Run B**.

### 4.1 Frame Rate, Frame Time & Spatial Pipeline

| Metric | Run A: Clean Baseline (`6892e6c`) | Run B: Clean Optimized | Delta (B vs A) | Phase 1 Ref (Noisy Baseline) |
|---|---:|---:|---:|---:|
| **App FPS (`0-30s` ramp)** p50 / p10 / min / avg | `56.5` / `43.5` / `36` / `53.4` | **`58.0` / `47.9` / `44` / `56.1`** | **+1.5 / +4.4 / +8 / +2.6 FPS** | `33.5` / `6.8` / `3` / `32.7` |
| **App FPS (`25-30s` peak)** p50 / p10 / min / avg | `55.0` / `49.8` / `47` / `54.4` | **`57.0` / `55.4` / `55` / `56.8`** | **+2.0 / +5.6 / +8 / +2.4 FPS** | `12.0` / `3.0` / `2` / `12.9` *(25-43s)* |
| **App `doFrame` (`0-30s`)** avg / p50 / p90 (ms) | `6.83` / `3.10` / `15.50` | **`4.13` / `1.75` / `8.46`** | **-39.5% / -43.5% / -45.4%** | `14.68 p50` / `34.25 p90` |
| **App `doFrame` (`0-30s`)** p95 / p99 / max (ms) | `21.51` / `57.67` / `156.29` | **`13.59` / `40.82` / `146.90`** | **-36.8% / -29.2% / -6.0%** | `52.99` / `218.01` / `438.30` |
| **App `doFrame` (`25-30s` peak)** avg / p50 / p95 / max (ms) | `9.18` / `4.87` / `16.84` / `156.29` | **`5.88` / `3.06` / `16.18` / `64.21`** | **-35.9% / -37.1% / -3.9% / -58.9%** | `35.11 p50` / `195.53 p95` / `1092.85 max` |
| **App `doFrame` over-budget (`0-30s`)** `>11.11ms` / `>16.67ms` | `277` (`17.3%`) / `111` (`6.9%`) | **`113` (`6.7%`) / `50` (`3.0%`)** | **-59.2% / -55.0%** | `810` (`71.2%`) / `531` (`46.7%`) |
| **App `doFrame` severe (`0-30s`)** `>33.33ms` / `>100ms` / `>200ms` | `45` / `6` / `0` | **`29` / `3` / `0`** (`0` in peak `25-30s`) | **-35.6% / -50.0% / —** | `211` / `55` / `19` |
| **SPR FPS (`OpenXRClientSpatialFrames`, `0-30s`)** p50 / p10 / min / avg | `67.0` / `46.5` / `39` / `63.0` | **`69.0` / `60.8` / `51` / `67.2`** | **+2.0 / +14.3 / +12 / +4.2 FPS** | `41.5` / `5.9` / `3` / `36.4` |
| **SPR FPS (`25-30s` peak)** p50 / p10 / min / avg | `64.0` / `55.4` / `51` / `63.4` | **`67.0` / `61.4` / `61` / `65.0`** | **+3.0 / +6.0 / +10 / +1.6 FPS** | `15.5` / `5.1` / `3` / `15.0` |
| **FastPerf 30s SPR FPS** p50 / p10 / min / avg | `66.0` / `51.8` / `42` / `63.8` | **`68.5` / `61.8` / `57` / `67.4`** | **+2.5 / +10.0 / +15 / +3.7 FPS** | `40.0` / `11.6` / `3` / `37.0` |
| **FastPerf 30s App CPU% / Sys CPU%** avg (max) | `37.49%` (`65.3%`) \| `130.0%` (`200%`) | **`25.07%` (`56.0%`) \| `113.5%` (`165%`)** | **-33.1% App / -12.7% Sys** | `51.9%` (`96.1%`) \| `181.7%` (`335%`) |
| **FastPerf 15s Full-Room Steady SPR FPS** p50 / p10 / min / avg | `69.0` / `67.0` / `65` / `69.1` | **`71.5` / `67.3` / `67` / `70.5`** | Ceiling-pinned (+2.5 p50) | *N/A* |
| **FastPerf 15s Full-Room Steady App CPU% / Sys CPU%** avg (max) | `24.92%` (`28.0%`) \| `141.2%` (`208%`) | **`11.66%` (`20.0%`) \| `131.4%` (`172%`)** | **-53.2% App / -7.0% Sys** | *N/A* |
| **SPR `OpenXRClientSpatialCPUTime`** avg / p50 / p95 / p99 / max (ms) | `11.40` / `9.03` / `24.99` / `47.13` / `161.49` | **`9.45` / `7.95` / `19.11` / `29.00` / `100.37`** | **-17.1% / -11.9% / -23.5% / -38.5% / -37.8%** | `38.77` / `24.17` / `107.59` / `313.36` / `1244.12` |
| **SPR `OpenXRClientSpatialCPUTime`** `>16ms` count / peak `25-30s` max | `295` (`15.4%`) / `161.49 ms` | **`175` (`8.6%`) / `35.70 ms`** | **-40.7% / -77.9%** | `1,038` (`81.7%`) / `1244.12 ms` |
| **SPR `OpenXRClientSpatialGPUTime`** avg / p50 / p95 / peak avg (ms) | `5.93` / `5.96` / `9.97` / `7.45` | **`4.88` / `4.83` / `8.44` / `6.24`** | **-17.7% / -19.0% / -15.3% / -16.2%** | `9.49` / `7.32` / `20.08` / `19.23` |
| **SPR Frame Labels (`0-30s`)** Normal / Late / Miss / Early / Abn% | `50.5%` / `38.0%` / `8.3%` / `3.3%` / `49.6%` | `43.2%` / `41.1%` / `13.5%` / `2.2%` / `56.8%`\* | **Abn dur -19.9% avg, -34.9% p95, -39.2% max** | `38.3%` / `49.2%` / `5.8%` / `6.6%` / `61.7%` |

> \* **Trace-Proven Explanation of Emulator SPR `Late`/`Miss` Label Rate**: Joining `OpenXRClientSpatialFrames` with `OpenXRClientSpatialCPUTime` reveals that in Run B, **85.1% of `Late` frames (`714 / 839`, avg CPU `8.48 ms`)** and **85.4% of `Miss` frames (`234 / 274`, avg CPU `8.54 ms`)** executed comfortably inside the 90 Hz `11.11 ms` CPU budget! Genuine over-budget (`CPU > 16.67 ms`) `Late` frames dropped **-47.5%** (`118 -> 62`) and `Miss` frames dropped **-42.9%** (`21 -> 12`). Because `persist.emulator.vsync_adjust.enable=true` runs the emulator at ~60–75 Hz while PICO OS 6 SPR diagnostic rules score deadlines against 90 Hz, faster frame delivery (`67.2` vs `63.0` SPR FPS, especially in light `5-10s` buckets at `70.4 FPS` / `85.5%` label rate) increases emulator-vsync `Late`/`Miss` tagging even as true CPU/GPU frame time and stall severity drop sharply.

### 4.2 Geometry, Draw Calls, Vulkan Churn & Memory/ECS Counters

| Metric | Run A: Clean Baseline (`6892e6c`) | Run B: Clean Optimized | Delta (B vs A) |
|---|---:|---:|---:|
| **`Draw Call Count`** full avg / max | `434.98` / `2,270` | **`265.07` / `1,481`** | **-39.1% / -34.8%** |
| **`Draw Call Count`** peak `25-30s` avg / max | `701.93` / `2,270` | **`440.37` / `1,481`** | **-37.3% / -34.8%** |
| **`3D Mesh Draw Call Count`** full avg / peak avg / max | `406.52` / `668.48` / `2,094` | **`243.33` / `407.77` / `1,371`** | **-40.1% / -39.0% / -34.5%** |
| **`3D Mesh Vertex Count`** full avg / peak avg / max | `632,346` / `950,314` / `4,188,315` | **`169,596` / `276,656` / `988,552`** | **-73.2% / -70.9% / -76.4%** |
| **`3D Mesh Triangle Count`** full avg / peak avg / max | `128,703` / `209,681` / `712,662` | **`57,569` / `101,453` / `377,562`** | **-55.3% / -51.6% / -47.0%** |
| **`Visible Lights` / `Shadow Draw Call`** avg / max | `5.01` (`6`) / `0.81` (`2`, `216` tris) | `5.20` (`6`) / `0.91` (`2`, `216` tris)\* | Directional shadows off; `216`-tri system shadow only |
| **`Texture2D Memory`** avg / max | `23.26 MiB` / `25.13 MiB` | **`19.16 MiB` / `20.84 MiB`** | **-17.6% / -17.0% (-4.28 MiB)** |
| **`Mesh Memory`** avg / max | `8.05 MiB` / `9.46 MiB` | **`6.17 MiB` / `6.71 MiB`** | **-23.3% / -29.0% (-2.74 MiB)** |
| **ECS Counters (max)** `entity` / `renderable` | `1,808` / `711` | **`1,472` / `498`** | **-18.6% / -30.0%** |
| **App Counters (max)** `transform` / `model` | `2,252` / `1,532` | **`1,542` / `982`** | **-31.5% / -35.9%** |
| **App Counters (max)** `opacityController` / `meshResource` / `pbrMat` | `526` / `90` / `88` | **`192` / `29` / `58`** | **-63.5% / -67.8% / -34.1%** |
| **`vkCmdDrawIndexed`** count / total ms | `687,311` / `233.38 ms` | **`352,103` / `120.82 ms`** | **-48.8% / -48.2%** |
| **`vkCmdBindDescriptorSets`** count / total ms | `1,590,832` / `737.64 ms` | **`905,674` / `463.72 ms`** | **-43.1% / -37.1%** |
| **`vkCmdBindPipeline`** count / total ms | `301,036` / `137.14 ms` | **`183,177` / `94.22 ms`** | **-39.2% / -31.3%** |
| **`vkCreateBuffer`** count / total ms / max ms | `7,406` / `921.97 ms` / `140.11 ms` | **`6,750` / `677.38 ms` / `15.10 ms`** | **-8.9% / -26.5% / -89.2% max** |
| **`vkCreateBuffer` (`Spatial_Main` peak `25-30s`)** count / ms / max | `1,618` / `321.11 ms` / `140.11 ms` | **`1,160` / `158.66 ms` / `4.26 ms`** | **-28.3% / -50.6% / -97.0% max** |
| **`vkCreateGraphicsPipelines`** count / total ms / max ms | `109` / `702.98 ms` / `140.75 ms` | **`41` / `319.25 ms` / `88.57 ms`** | **-62.4% / -54.6% / -37.1%** |
| **`vkCreateDescriptorSetLayout`** count | `145` | **`13`** | **-91.0%** |
| **`vkResetDescriptorPool`** count / total ms | `21,021` / `1,185.90 ms` (`11.0/f`) | `22,418` / `1,274.40 ms` (`11.0/f`) | Constant `11.0`/SPR-frame (Run B rendered +6.6% more frames) |
| **SPR `Slow[*]` GLB/Resource Loader** slices / total ms | `287` / `442.58 ms` | **`37` / `212.23 ms`** | **-87.1% slices / -52.0% ms** |

### 4.3 App Critical-Path Slices, GC, CPU Scheduling & Interaction Latency

| Metric | Run A: Clean Baseline (`6892e6c`) | Run B: Clean Optimized | Delta (B vs A) |
|---|---:|---:|---:|
| **`Choreographer#endSpatialFrame`** total / avg / max (ms) | `6,678.66` / `4.11` / `151.24` | **`3,493.25` / `2.05` / `78.56`** | **-47.7% / -50.1% / -48.1%** |
| **`Choreographer#endSpatialFrame` (`25-30s` peak)** avg / max (ms) | `5.58` / `151.24` | **`3.21` / `28.73`** | **-42.5% / -81.0%** |
| **`System_Update: ChristmasEcsSystem`** total / avg / peak avg (ms) | `1,987.99` / `1.22` / `1.62` | **`1,253.96` / `0.74` / `0.95`** | **-36.9% / -39.3% / -41.4%** |
| **`afterFramecallback`** total / avg / peak avg (ms) | `677.37` / `0.42` / `0.60` | **`308.61` / `0.18` / `0.23`** | **-54.4% / -57.1% / -61.7%** |
| **`traversal`** count / total / peak avg / peak max (ms) | `77` / `1,279.17` / `7.26` / `52.56` | **`73` / `1,071.12` / `5.16` / `34.45`** | **-16.3% / -28.9% pk avg / -34.5% pk max** |
| **`Recomposer:recompose`** count / total / avg / peak avg (ms) | `163` / `675.18` / `4.14` / `2.02` | **`158` / `464.27` / `2.94` / `1.42`** | **-31.2% / -29.0% / -29.7%** |
| **`TextStringSimpleNode::measure`** count / total ms | `944` / `275.76 ms` | **`429` / `183.59 ms`** | **-54.6% calls / -33.4% ms** |
| **`CreateTextureFromBitmap` (in-window)** count / ms | `0` / `0 ms` *(completed in 2.5s settle)* | `0` / `0 ms` *(lazy paced; -4.28 MiB VRAM)* | Phase 1 `632.10 ms` startup block eliminated |
| **ART Background GC** cycles / total ms / max ms | `29` / `741.87 ms` / `49.50 ms` | **`21` / `456.23 ms` / `29.80 ms`** | **-27.6% / -38.5% / -39.8%** |
| **ART Freed Heap / `Heap size (KB)` avg / max** | `376.94 MiB` / `19.12` / `48.66 MB` | **`213.55 MiB` / `16.03` / `48.78 MB`** | **-43.3% freed / -16.2% avg heap** |
| **`FullSuspendCheck` on App Main** count / total ms | `18` / `16.54 ms` | **`9` / `6.27 ms`** | **-50.0% / -62.1%** |
| **`App_Main` CPU** Running% (`ms`) / Runnable(+R+)% | `28.45%` (`8,638 ms`) / `0.66%` | **`22.67%` (`6,881 ms`) / `0.80%`** | **-20.3% CPU time (+4.9% more frames)** |
| **`Spatial_Main` CPU** Running% (`ms`) / Runnable(+R+)% | `34.66%` (`10,523 ms`) / `9.25%` | **`30.85%` (`9,363 ms`) / `8.37%`** | **-11.0% CPU time / -9.5% Runnable%** |
| **`Eng-Render` CPU** Running% (`ms`, `ms/frame`) / Runnable% | `54.58%` (`16,574 ms`, `8.68 ms/f`) / `0.13%` | **`53.56%` (`16,259 ms`, `7.98 ms/f`) / `0.15%`** | **-7.9% CPU ms/frame (+6.6% more frames)** |
| **Click-to-Ack Latency** (`30s奇境` / `图鉴` / `房间` / `网格`) | `1,895` / `2,798` / `2,285` / `2,945 ms` | **`1,359` / `2,118` / `1,168` / `2,338 ms`** | **-28% / -24% / -49% / -21%** |

### 4.4 5-Second Ramp Progression (Run A vs Run B)

| Window | `App FPS` (A -> B) | `doFrame` p50 / max (A -> B) | `endSpatial` avg (A -> B) | `ECS` avg (A -> B) | `SPR FPS` (A -> B) | `Draw Call` avg (A -> B) | `3D Mesh Verts` avg (A -> B) | `OpenXR CPU` avg (A -> B) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `0-5s` | `53.8 -> 54.0` | `2.53/68.1 -> 1.59/139.4 ms` | `2.41 -> 1.53 ms` | `0.93 -> 0.66 ms` | `61.8 -> 63.8` | `246 -> 129` | `319k -> 76k` | `7.56 -> 8.15 ms` |
| `5-10s` | `59.8 -> 58.8` | `1.32/35.6 -> 1.33/58.3 ms` | `1.23 -> 0.96 ms` | `0.58 -> 0.53 ms` | `71.4 -> 70.4` | `136 -> 88` | `98k -> 39k` | `5.64 -> 6.31 ms` |
| `10-15s` | `55.0 -> 56.6` | `2.35/125.9 -> 1.56/146.9 ms` | `4.78 -> 2.03 ms` | `1.10 -> 0.68 ms` | `59.6 -> 66.8` | `406 -> 248` | `723k -> 201k` | `12.52 -> 9.15 ms` |
| `15-20s` | `56.8 -> 58.2` | `3.63/109.8 -> 1.87/102.2 ms` | `5.79 -> 2.06 ms` | `1.47 -> 0.78 ms` | `61.4 -> 69.2` | `477 -> 319` | `902k -> 239k` | `13.22 -> 9.55 ms` |
| `20-25s` | `54.4 -> 59.0` | `3.68/127.7 -> 2.00/47.7 ms` | `4.83 -> 2.60 ms` | `1.68 -> 0.81 ms` | `60.2 -> 68.0` | `669 -> 364` | `874k -> 186k` | `15.77 -> 10.94 ms` |
| **`25-30s` (Peak)** | **`56.2 -> 58.2`** | **`4.95/156.3 -> 3.07/64.2 ms`** | **`5.58 -> 3.21 ms`** | **`1.62 -> 0.95 ms`** | **`63.4 -> 65.0`** | **`702 -> 440`** | **`950k -> 277k`** | **`14.55 -> 12.83 ms`** |

---

## 5. Visual Regression QA & Stability Verdict

Post-optimization full-room visual QA was captured at `1920x1080` spatial resolution in both `livingroom_night` (`session-output-ab-clean-20261220-053620/qa_after_night.png`) and `livingroom_day` (`session-output-ab-clean-20261220-053620/qa_after_day.png`) and visually inspected:

- **Fireplace & Flame Flipbook (`128x128` straight-alpha Lanczos-3, 12 Hz staggered)**: Roaring multi-tongue orange-gold flame over charred logs, zero dark alpha halo, crisp brick hearth, draped garland, hanging red stocking, and 4 lit mantel candles.
- **Glowing Christmas Tree, Snow Ledge & Gifts**: Lush snow-dusted foliage, spiral garlands, glossy ornaments, golden topper star, clustered base gifts, and `20` crisp glossy **OPAQUE** icicles along the TV console snow ledge with zero Z-sorting artifacts.
- **Articulated Floor Creatures & Accessories**: Santa-hatted Penguin (crisp red hat + white pom-pom + green scarf), Reindeer (glowing Rudolph nose, spotted coat, live striding displacement between night/day captures), and fluffy Arctic Fox patrolling smoothly across rebuilt low-poly snow blankets.
- **Ceiling Garlands, Fairy Lights, Wreath & Mood Lighting**: Overhead pine arches with red bows/golden bells/stars, arched TV fairy lights, wall wreath, warm TV side-wash glow, clean suspended snowflakes, and uncluttered alchemy holly ring workbench (no near-eye transparent sphere haze).
- **SpatialUI & Passthrough Clarity**: Crisp dark-emerald/gold frosted SpatialUI dock with `LazyRow` orb badges (`Lv.5 | 21/37 | 已饰 2 | 实景 97面`), full MR room passthrough clarity in both night and day lighting.
- **Logcat Stability Check**: `0` `FATAL EXCEPTION` / `AndroidRuntime` crashes, `0` `Unexpected 128x128` texture warnings, `0` app errors.

---

## 6. Residual Observations & Next Validation

**Verdict: ZERO P0 or P1 bottlenecks remain.** Only two minor P2 characteristics remain observable in the emulator trace:

1. **P2 — Three One-Time First-Open Window Layout Frames (`102–147 ms`, `0` in `25-30s` peak)**: Opening `图鉴` (`146.90 ms` at `t=12.14s`), `房间` (`102.24 ms` at `t=19.18s`), and the initial demo dock switch (`139.35 ms` at `t=1.81s`) each incur a single cold Compose first-composition/measure pass on this `DEBUGGABLE` APK. Re-verify under an R8 release build with Baseline Profiles on real hardware before adding further UI splitting.
2. **P2 — Real-Device 90 Hz Validation**: Re-run the same 30s full-room + 15s steady-state capture on physical **PICO Space Pro (`swan`)** hardware with GPU counters enabled to validate true 90 FPS headroom without the emulator's 60 FPS cap, `GPU=0` blind spot, or `vsync_adjust` `Late`/`Miss` label distortion.
