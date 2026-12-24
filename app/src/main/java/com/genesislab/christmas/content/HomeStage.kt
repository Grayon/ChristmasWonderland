package com.genesislab.christmas.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.genesislab.christmas.content.windows.*
import com.genesislab.christmas.core.ChristmasRuntime
import com.genesislab.christmas.core.DemoDirector
import com.genesislab.christmas.core.alchemy.ChristmasCatalog
import com.genesislab.christmas.core.model.BASIC_IDS
import com.genesislab.christmas.core.model.ElementDef
import com.genesislab.christmas.core.model.GameCommand
import com.genesislab.christmas.core.model.GameEvent
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.SpatialRole
import com.genesislab.christmas.core.model.isSingletonRoomElement
import com.genesislab.christmas.core.xr.isGrabAllowedInteraction
import com.genesislab.christmas.platform.SpatialApplication
import com.genesislab.christmas.spatial.ChristmasSceneController
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.*
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.geometry.Offset3D
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlin.math.sqrt

private class PointerTrack(
    val downPos3D: Offset3D,
    var lastDevicePos3D: Offset3D,
    val downTimeMs: Long,
    val targetEntity: Entity,
    val kind: InteractionKind,
) {
    var lastPos3D = downPos3D
    var cumulativeDistMeters = 0f
    var movedPastSlop = false
    var seen = false
    var initialDeviceDelta = Vector3.ZERO
}

private fun cappedDelta(x: Float, y: Float, z: Float): Vector3 {
    val length = sqrt(x * x + y * y + z * z)
    if (!length.isFinite()) return Vector3.ZERO
    val scale = if (length > 1.2f) 1.2f / length else 1f
    return Vector3(x * scale, y * scale, z * scale)
}

private class StageOwner {
    val bridgeToken = Any()
    var controller by mutableStateOf<ChristmasSceneController?>(null)
    var content: SpatialViewContent? = null
    var closed = false
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    val visited = mutableSetOf<Context>()
    while (current != null && visited.add(current)) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}

@Composable
fun HomeStage() {
    val ctx = LocalContext.current
    val stage = remember(ctx) {
        ChristmasRuntime.initialize(ctx.applicationContext)
        StageOwner()
    }
    val scope = rememberCoroutineScope()
    val nav = LocalSpatialNavigator.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current
    val converter = LocalPhysicalLengthConverter.current
    fun metres(px: Float) = with(density) { converter.dpToLength(px.toDp(), LengthUnit.Meters) }

    DisposableEffect(stage) {
        onDispose {
            stage.closed = true
            stage.content = null
            ChristmasUiBridge.detachController(stage.bridgeToken)
            stage.controller?.dispose()
            stage.controller = null
        }
    }
    // Register when the view is ready so an already resumed owner also delivers ON_RESUME.
    val controller = stage.controller
    DisposableEffect(lifecycle, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> controller?.onPause()
                Lifecycle.Event.ON_RESUME -> controller?.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val dockSize = panelSize(460.dp, 368.dp)
    val captionSize = panelSize(700.dp, 92.dp)
    SpatialView(
        modifier = Modifier.fillMaxSize()
            .pointerInput(ctx, stage, density, converter) {
                val tracks = LinkedHashMap<Long, PointerTrack>()
                val pokeHover = LinkedHashMap<Long, Entity>()
                fun delta(at: Offset3D, last: Offset3D): Vector3 {
                    val dx = at.x - last.x
                    val dy = at.y - last.y
                    val dz = at.z - last.z
                    val viewContent = stage.content
                    if (viewContent != null) {
                        val converted = runCatching {
                            val space = viewContent.localSpatialCoordinateSpace
                            val origin = viewContent.convertPosition(Vector3.ZERO, ViewCoordinateSpace.Local, space)
                            val end = viewContent.convertPosition(Vector3(dx, dy, dz), ViewCoordinateSpace.Local, space)
                            if (origin.isFinite() && end.isFinite()) {
                                cappedDelta(end.x - origin.x, end.y - origin.y, end.z - origin.z)
                            } else {
                                null
                            }
                        }.getOrNull()
                        if (converted != null) return converted
                    }
                    // ViewCoordinateSpace is left-handed (+X right, +Y down, +Z away); Stage is right-handed (+Y up, +Z toward user).
                    return cappedDelta(metres(dx), -metres(dy), -metres(dz))
                }
                fun finish(id: Long, track: PointerTrack, now: Long) {
                    val ctrl = stage.controller ?: return
                    if (!track.movedPastSlop && !ctrl.isDragEngaged(id) && now - track.downTimeMs in 0L until 340L)
                        ctrl.onPointerTap(id, track.targetEntity)
                    else ctrl.onPointerUp(id, cancelled = false)
                }
                try {
                    detectSpatialPointerEvent(ctx, targetedToEntity = TargetEntity.any {
                        val c = stage.controller
                        c != null && (it in c.orbTargetEntities || it in c.roomInteractiveEntities ||
                            it in c.handleTargetEntities)
                    }) { batch ->
                        val ctrl = stage.controller ?: return@detectSpatialPointerEvent false
                        var consumed = tracks.isNotEmpty()
                        for (track in tracks.values) track.seen = false
                        val now = batch.maxOfOrNull { it.uptimeMillis } ?: android.os.SystemClock.uptimeMillis()
                        for (info in batch) {
                            val id = info.pointerId.value
                            val pos = info.position3D
                            val device = info.inputDevicePose.rawPosition
                            val track = tracks[id]
                            if (!info.pressed || info.isUpEvent()) {
                                pokeHover.remove(id)
                                if (track != null) {
                                    tracks.remove(id)
                                    finish(id, track, info.uptimeMillis)
                                }
                                continue
                            }
                            if (!isGrabAllowedInteraction(info.kind == InteractionKind.Poke)) {
                                // Open finger entered or remained inside a collider without pinching:
                                // release any active pinch immediately and remember target in case thumb+index pinch next.
                                if (track != null) {
                                    tracks.remove(id)
                                    pokeHover[id] = track.targetEntity
                                    finish(id, track, info.uptimeMillis)
                                } else {
                                    info.targetedEntity?.let { pokeHover[id] = it }
                                }
                                continue
                            }
                            if (track == null) {
                                val promotedFromPoke = pokeHover.remove(id)
                                if (!info.isDownEvent() && promotedFromPoke == null) continue
                                val target = info.targetedEntity ?: promotedFromPoke ?: continue
                                val devicePos = if (device.x.isFinite() && device.y.isFinite() && device.z.isFinite()) {
                                    Vector3(device.x, device.y, device.z)
                                } else {
                                    Vector3.ZERO
                                }
                                if (ctrl.onPointerDown(id, target, info.kind, devicePos)) {
                                    tracks[id] = PointerTrack(pos, device, info.uptimeMillis, target, info.kind)
                                        .also { it.seen = true }
                                    consumed = true
                                }
                                continue
                            }
                            track.seen = true
                            var movement = delta(pos, track.lastPos3D)
                            var hand = cappedDelta(
                                device.x - track.lastDevicePos3D.x,
                                device.y - track.lastDevicePos3D.y,
                                device.z - track.lastDevicePos3D.z,
                            )
                            track.lastPos3D = pos
                            track.lastDevicePos3D = device
                            if (!track.movedPastSlop) {
                                track.cumulativeDistMeters += sqrt(
                                    movement.x * movement.x + movement.y * movement.y + movement.z * movement.z
                                )
                                track.initialDeviceDelta = track.initialDeviceDelta + hand
                                if (track.cumulativeDistMeters < .008f) continue
                                track.movedPastSlop = true
                                movement = delta(pos, track.downPos3D)
                                val initial = track.initialDeviceDelta
                                hand = cappedDelta(initial.x, initial.y, initial.z)
                            }
                            ctrl.onPointerMove(id, movement, hand)
                        }
                        val iterator = tracks.entries.iterator()
                        while (iterator.hasNext()) {
                            val (id, track) = iterator.next()
                            if (!track.seen) {
                                iterator.remove()
                                finish(id, track, now)
                            }
                        }
                        consumed
                    }
                } finally {
                    stage.controller?.cancelAllDrags()
                }
            },
        attachments = {
            AttachmentPanel("christmas_dock", size = dockSize) {
                PicoTheme {
                    ChristmasDock(
                        openCodex = { nav.openWindowContainer("codex", tag = "main") },
                        openRoom = { nav.openWindowContainer("room_panel", tag = "main") },
                    )
                }
            }
            AttachmentPanel("christmas_finale_caption", size = captionSize) {
                PicoTheme { FinaleCaption() }
            }
        },
        initial = { content, panels ->
            if (!stage.closed && stage.controller == null) {
                stage.content = content
                val ctrl = ChristmasSceneController(ctx)
                stage.controller = ctrl
                val dockHalfHeightMeters = converter.dpToLength(368.dp, LengthUnit.Meters) * 0.5f
                ctrl.attachToView(content, panels.entity("christmas_dock"), panels.entity("christmas_finale_caption"), dockHalfHeightMeters)
                ctrl.start(scope)
                ChristmasUiBridge.attachController(stage.bridgeToken, ctrl)
                ctrl.requestRoomPermissionIfNeeded(ctx.findActivity() ?: SpatialApplication.currentActivity())
            }
        },
    )
}

private sealed interface ReactorFeedback {
    val firstId: String?
    val secondId: String?
    val eventId: Long

    data class Success(
        override val firstId: String,
        override val secondId: String,
        val resultId: String,
        val role: SpatialRole,
        val isFirstDiscovery: Boolean,
        val placedInRoom: Boolean,
        override val eventId: Long,
    ) : ReactorFeedback

    data class Rejected(
        override val firstId: String?,
        override val secondId: String?,
        override val eventId: Long,
    ) : ReactorFeedback
}

@Composable
private fun ChristmasDock(openCodex: () -> Unit, openRoom: () -> Unit) {
    val snapshot = rememberChristmasSnapshot(::sameDockUiState)
    var collapsed by remember { mutableStateOf(false) }
    var panelSlotA by remember { mutableStateOf<String?>(null) }
    var pendingPair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var feedback by remember { mutableStateOf<ReactorFeedback?>(null) }

    // Observe each commit directly. The scene may acknowledge events before the next composition.
    DisposableEffect(Unit) {
        val initial = ChristmasRuntime.store.snapshot
        var lastSeenEventId = initial.events.maxOfOrNull { it.eventId } ?: 0L
        var lastDemo = initial.isDemoMode
        var lastDiscoveredCount = initial.discoveredIds.size
        var starterId = initial.orbs.first { it.slotIndex == 0 }.instanceId
        val unsubscribe = ChristmasRuntime.observe { state ->
            // A reset at four discoveries also replaces the starter orbs.
            val currentStarterId = state.orbs.first { it.slotIndex == 0 }.instanceId
            if (lastDemo != state.isDemoMode || state.discoveredIds.size < lastDiscoveredCount ||
                starterId != currentStarterId
            ) {
                panelSlotA = null
                pendingPair = null
                feedback = null
                // Leaving a demo restores the suspended snapshot, including any old events.
                lastSeenEventId = maxOf(lastSeenEventId, state.events.maxOfOrNull { it.eventId } ?: 0L)
            }
            lastDemo = state.isDemoMode
            lastDiscoveredCount = state.discoveredIds.size
            starterId = currentStarterId
            for (event in state.events) {
                if (event.eventId <= lastSeenEventId) continue
                lastSeenEventId = event.eventId
                when (event) {
                    is GameEvent.CombineSuccess -> {
                        val latest = state.history.firstOrNull()
                        feedback = latest?.let {
                            ReactorFeedback.Success(
                                it.firstElementId, it.secondElementId, event.resultId, event.role,
                                event.isFirstDiscovery, event.placedPropId != null || event.creatureId != null,
                                event.eventId,
                            )
                        }
                    }
                    is GameEvent.CombineRejected -> {
                        val first = pendingPair?.first ?: state.orbs.find { it.instanceId == event.firstId }?.elementId
                        val second = pendingPair?.second ?: state.orbs.find { it.instanceId == event.secondId }?.elementId
                        feedback = ReactorFeedback.Rejected(first, second, event.eventId)
                    }
                    else -> continue
                }
                panelSlotA = null
                pendingPair = null
            }
        }
        onDispose { unsubscribe() }
    }

    var previousOrbId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(snapshot.selectedOrbId) {
        val selectedId = snapshot.selectedOrbId
        if (selectedId != null) {
            panelSlotA = snapshot.orbs.find { it.instanceId == selectedId }?.elementId
            if (feedback is ReactorFeedback.Rejected) feedback = null
        } else if (previousOrbId != null) {
            panelSlotA = null
        }
        previousOrbId = selectedId
    }

    val clearSlot = remember {
        {
            panelSlotA = null
            if (ChristmasRuntime.store.snapshot.selectedOrbId != null) {
                ChristmasRuntime.dispatch(GameCommand.ClearOrbSelection)
            }
        }
    }

    val onPickElement = remember {
        { elementId: String ->
            if (!ChristmasRuntime.store.snapshot.isDemoMode) {
                val first = panelSlotA
                if (first == null) {
                    panelSlotA = elementId
                    if (feedback is ReactorFeedback.Rejected) feedback = null
                } else {
                    pendingPair = first to elementId
                    panelSlotA = null
                    ChristmasRuntime.dispatch(
                        GameCommand.CombineElements(first, elementId, ChristmasUiBridge.nextPanelOperationId())
                    )
                }
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        if (collapsed) {
            Column(
                Modifier.fillMaxWidth().wrapContentHeight().nordicPanelSurface().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                DockHeader(snapshot, collapsed = true) { collapsed = false }
                DockControls(snapshot, openCodex, openRoom, collapsed = true)
            }
        } else {
            Column(
                Modifier.fillMaxSize().nordicPanelSurface().padding(horizontal = 14.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DockHeader(snapshot, collapsed = false) { collapsed = true }
                SynthesisReactor(snapshot, panelSlotA, feedback, clearSlot)
                ElementPalette(snapshot, panelSlotA, Modifier.weight(1f), onPickElement)
                OracleStrip(snapshot)
                DockControls(snapshot, openCodex, openRoom, collapsed = false)
            }
        }
    }
}

@Composable
private fun DockHeader(snapshot: GameSnapshot, collapsed: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("✦ 圣诞合成台", style = PicoTheme.typography.titleSmall, color = ChristmasPalette.Gold, maxLines = 1)
        ChristmasPill("Lv.${snapshot.level.index + 1}", ChristmasPalette.Gold)
        ChristmasPill("${snapshot.discoveredIds.size}/${ChristmasRuntime.catalog.elements.size}", ChristmasPalette.Mint)
        ChristmasPill(compactRoomBadge(snapshot.room), if (snapshot.room.isLive) ChristmasPalette.Ice else ChristmasPalette.Gold)
        Spacer(Modifier.weight(1f))
        ChristmasActionButton("回正", Modifier.width(44.dp), height = 26.dp, horizontalPadding = 3.dp,
            onClick = ChristmasUiBridge::recenterWorkspace)
        ChristmasActionButton(if (collapsed) "展开" else "收起", Modifier.width(46.dp),
            highlighted = collapsed, height = 26.dp, horizontalPadding = 4.dp, onClick = onToggle)
    }
}

private val slotShape = RoundedCornerShape(12.dp)
private val discoveryGlow = Brush.radialGradient(
    listOf(ChristmasPalette.Gold.copy(alpha = .16f), ChristmasPalette.Gold.copy(alpha = 0f)),
)

@Composable
private fun SynthesisReactor(
    snapshot: GameSnapshot, panelSlotA: String?, feedback: ReactorFeedback?, onClear: () -> Unit,
) {
    val latest = snapshot.history.firstOrNull()
    val demo = snapshot.isDemoMode
    val picking = !demo && panelSlotA != null
    val active = feedback.takeUnless { demo || picking }
    val success = active as? ReactorFeedback.Success
    val rejected = active is ReactorFeedback.Rejected
    val first = when {
        picking -> panelSlotA
        active != null -> active.firstId
        else -> latest?.firstElementId
    }
    val second = when {
        picking -> null
        active != null -> active.secondId
        else -> latest?.secondElementId
    }
    val result = if (rejected) null else success?.resultId ?: latest?.resultElementId
    val tag = when {
        demo && latest != null -> if (latest.isFirstDiscovery) "新发现✦" else "已演绎✓"
        success == null -> null
        success.role == SpatialRole.ROOM_ATMOSPHERE -> "全屋天象✦"
        success.isFirstDiscovery -> if (success.role == SpatialRole.INGREDIENT) "新素材✦" else "新发现✦"
        success.placedInRoom -> "已入房✓"
        else -> "已合成✓"
    }
    val glow = (demo && latest != null) || success?.isFirstDiscovery == true
    val reactorBorderAccent = when {
        rejected -> ChristmasPalette.Crimson
        glow || picking -> ChristmasPalette.Gold
        else -> ChristmasPalette.Mint.copy(alpha = .35f)
    }
    Column(
        Modifier.fillMaxWidth().height(84.dp).pineCard(reactorBorderAccent, ChristmasPalette.ReactorSurface)
            .then(if (glow) Modifier.background(discoveryGlow) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            ReactorSlot(first, "○ 槽位 A", Modifier.weight(1f), onClear = if (picking) onClear else null)
            Text("+", style = PicoTheme.typography.titleSmall, color = ChristmasPalette.Frost)
            ReactorSlot(second, if (picking) "选第2项" else "○ 槽位 B", Modifier.weight(1f))
            Text("➔", style = PicoTheme.typography.titleSmall, color = ChristmasPalette.Gold)
            ReactorSlot(result, when {
                rejected -> "未匹配"
                picking -> "待合成"
                else -> "✦ 待炼金"
            }, Modifier.weight(1.18f), tag = tag, dimmed = picking, rejected = rejected)
        }
        Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (demo) {
                Text("演绎 ${snapshot.history.size} / ${DemoDirector.steps.size}",
                    style = PicoTheme.typography.labelSmall, color = ChristmasPalette.Gold)
                ChristmasProgressBar(snapshot.history.size.toFloat() / DemoDirector.steps.size, Modifier.weight(1f))
                if (latest != null) {
                    Text(ChristmasRuntime.catalog[latest.resultElementId].nameZh,
                        style = PicoTheme.typography.labelSmall, color = ChristmasPalette.Snow, maxLines = 1)
                }
            } else {
                ReactorStatus(panelSlotA, active, onClear)
            }
        }
    }
}

@Composable
private fun ReactorSlot(
    elementId: String?, prompt: String, modifier: Modifier, tag: String? = null, dimmed: Boolean = false,
    rejected: Boolean = false, onClear: (() -> Unit)? = null,
) {
    val accent = when {
        rejected -> ChristmasPalette.Crimson
        onClear != null || tag != null -> ChristmasPalette.Gold
        else -> ChristmasPalette.Frost.copy(alpha = .22f)
    }
    val surface = modifier.fillMaxHeight().clip(slotShape).background(ChristmasPalette.SlotSurface)
        .then(if (tag != null) Modifier.background(discoveryGlow) else Modifier)
        .border(1.dp, accent, slotShape)
    val target = if (onClear == null) surface else surface.spatialHoverEffect(enabled = true)
        .clickable(role = Role.Button, onClickLabel = "清槽", onClick = onClear)
    Row(
        target.alpha(if (dimmed) .55f else 1f).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        if (elementId == null) {
            Text(prompt, style = PicoTheme.typography.labelMedium, maxLines = 1,
                color = if (rejected) ChristmasPalette.Crimson else ChristmasPalette.Frost)
        } else {
            val element = ChristmasRuntime.catalog[elementId]
            ChristmasElementOrbBadge(element, 24.dp)
            Column(Modifier.weight(1f, fill = false)) {
                Text(element.nameZh, style = PicoTheme.typography.labelMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = if (onClear != null) ChristmasPalette.Gold else ChristmasPalette.Snow)
                if (tag != null) Text(tag, style = PicoTheme.typography.bodyTiny, color = ChristmasPalette.Gold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun RowScope.ReactorStatus(
    panelSlotA: String?, feedback: ReactorFeedback?, onClear: () -> Unit,
) {
    val catalog = ChristmasRuntime.catalog
    val message = when {
        panelSlotA != null -> "已选「${catalog[panelSlotA].nameZh}」· 点击下方元素合成"
        feedback is ReactorFeedback.Rejected -> "配方未匹配，换个组合试试"
        feedback is ReactorFeedback.Success -> {
            val praise = when {
                feedback.role == SpatialRole.ROOM_ATMOSPHERE -> "已激活全屋天象 ✦"
                feedback.role == SpatialRole.INGREDIENT && feedback.isFirstDiscovery -> "新素材解锁 ✦"
                feedback.placedInRoom && feedback.isFirstDiscovery -> "新发现并已入房 ✦"
                feedback.placedInRoom -> "已放入房间 ✓"
                feedback.role == SpatialRole.INGREDIENT -> "素材已合成 ✓"
                isSingletonRoomElement(feedback.resultId, feedback.role) -> "已在房间中（唯一摆件）✓"
                else -> "合成成功 · 房间已满"
            }
            "${catalog[feedback.resultId].nameZh} · $praise"
        }
        else -> "转盘自动轮换 · 拖球入房摆放 · 拖入右侧回收桶丢弃"
    }
    val tint = when {
        panelSlotA != null -> ChristmasPalette.Mint
        feedback is ReactorFeedback.Rejected -> ChristmasPalette.Crimson
        feedback is ReactorFeedback.Success -> ChristmasPalette.Gold
        else -> ChristmasPalette.Frost
    }
    Text(message, modifier = Modifier.weight(1f), style = PicoTheme.typography.bodySmall,
        color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (panelSlotA != null) {
        ChristmasActionButton("清槽", Modifier.width(46.dp), height = 22.dp, horizontalPadding = 4.dp, onClick = onClear)
        if (catalog[panelSlotA].spatialRole != SpatialRole.INGREDIENT) {
            ChristmasActionButton("放入房间", Modifier.width(68.dp), highlighted = true, height = 22.dp, horizontalPadding = 4.dp) {
                val now = ChristmasRuntime.store.snapshot
                if (!now.isDemoMode) {
                    val selectedOrb = now.orbs.find { it.instanceId == now.selectedOrbId && it.elementId == panelSlotA }
                    val command = if (selectedOrb != null) GameCommand.DeployOrbToRoom(selectedOrb.instanceId)
                        else GameCommand.DeployElementFromCodex(panelSlotA)
                    ChristmasRuntime.dispatch(command)
                }
            }
        }
    }
}

private data class OrderedPalette(val elements: List<ElementDef>, val combinableIds: Set<String>)

private fun orderedPaletteElements(snapshot: GameSnapshot, catalog: ChristmasCatalog): OrderedPalette {
    val combinableIds = buildSet {
        for (recipe in catalog.recipes) {
            if (recipe.result !in snapshot.discoveredIds) {
                add(recipe.a)
                add(recipe.b)
            }
        }
    }
    val recency = mutableMapOf<String, Int>()
    snapshot.history.forEachIndexed { index, record ->
        recency.putIfAbsent(record.firstElementId, index)
        recency.putIfAbsent(record.secondElementId, index)
        recency.putIfAbsent(record.resultElementId, index)
    }
    // Stable sorting preserves catalog order when all three priorities tie.
    val unlocked = catalog.elements.filter { !it.isBasic && it.id in snapshot.discoveredIds }
        .sortedWith(compareBy<ElementDef> { it.id !in combinableIds }
            .thenBy { recency[it.id] ?: Int.MAX_VALUE }
            .thenBy { it.spatialRole != SpatialRole.INGREDIENT })
    return OrderedPalette(BASIC_IDS.map { catalog[it] } + unlocked, combinableIds)
}

private data class PaletteColumn(val top: ElementDef, val bottom: ElementDef?)

@Composable
private fun ElementPalette(
    snapshot: GameSnapshot, panelSlotA: String?, modifier: Modifier, onPickElement: (String) -> Unit,
) {
    val catalog = ChristmasRuntime.catalog
    val ordered = remember(catalog, snapshot.discoveredIds, snapshot.history) {
        orderedPaletteElements(snapshot, catalog)
    }
    val palette = ordered.elements
    val combinableIds = ordered.combinableIds
    val columns = remember(palette) {
        // Keep the four starters in the first row. Overflow fills one column at a time.
        val count = maxOf(4, (palette.size + 1) / 2)
        List(count) { column ->
            val top = if (column < 4) column else column * 2
            val bottom = if (column < 4) column + 4 else top + 1
            PaletteColumn(palette[top], palette.getOrNull(bottom))
        }
    }
    val enabled = !snapshot.isDemoMode
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
        Row(Modifier.fillMaxWidth().height(16.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("元素素材槽", style = PicoTheme.typography.labelSmall, color = ChristmasPalette.Frost)
            Text(if (palette.size > 8) "已解锁 ${palette.size}/${catalog.elements.size} · 左右滑动" else "点击任选两项 · 支持同元素合成",
                style = PicoTheme.typography.labelSmall, color = ChristmasPalette.Mint, maxLines = 1)
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(items = columns, key = { it.top.id }) { col ->
                val top = col.top
                val bottom = col.bottom
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PaletteChip(
                        element = top,
                        isSelectedA = top.id == panelSlotA,
                        isCombinable = !top.isBasic && top.id in combinableIds,
                        enabled = enabled,
                        onPickElement = onPickElement,
                    )
                    PaletteChip(
                        element = bottom,
                        isSelectedA = bottom != null && bottom.id == panelSlotA,
                        isCombinable = bottom != null && !bottom.isBasic && bottom.id in combinableIds,
                        enabled = enabled,
                        onPickElement = onPickElement,
                    )
                }
            }
        }
    }
}

@Composable
private fun PaletteChip(
    element: ElementDef?,
    isSelectedA: Boolean,
    isCombinable: Boolean,
    enabled: Boolean,
    onPickElement: (String) -> Unit,
) {
    val size = Modifier.width(103.dp).height(46.dp)
    if (element == null) {
        Box(size.pineCard(), contentAlignment = Alignment.Center) {
            Text("✧ 合成解锁", style = PicoTheme.typography.labelSmall, color = ChristmasPalette.Muted, maxLines = 1)
        }
        return
    }
    val tint = roleTint(element.spatialRole)
    val accent = when {
        isSelectedA -> ChristmasPalette.Gold
        isCombinable -> tint.copy(alpha = .45f)
        else -> null
    }
    val onClick = remember(element.id, onPickElement) { { onPickElement(element.id) } }
    Row(
        size.pineCard(accent).spatialHoverEffect(enabled = enabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { selected = isSelectedA }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ChristmasElementOrbBadge(element, 24.dp)
        Column(Modifier.weight(1f)) {
            Text(element.nameZh, style = PicoTheme.typography.labelMedium, color = ChristmasPalette.Snow,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (isSelectedA) "槽位A" else roleShortLabel(element.spatialRole),
                style = PicoTheme.typography.bodyTiny, color = if (isSelectedA) ChristmasPalette.Gold else tint, maxLines = 1)
        }
    }
}

@Composable
private fun OracleStrip(snapshot: GameSnapshot) {
    val ui = ChristmasUiBridge
    val stage = ui.oracleRevealStage
    val hint = remember(snapshot.discoveredIds, snapshot.wonderlandLevel) {
        ChristmasRuntime.hints.nextHint(snapshot)
    }
    val message = remember(snapshot.isDemoMode, hint, stage, snapshot.discoveredIds) {
        if (snapshot.isDemoMode) "30s 奇境自动演绎中 · 退出后恢复原有房间布置"
        else compactOracleClueText(hint, stage, snapshot)
    }
    Row(
        Modifier.fillMaxWidth().height(24.dp).clip(slotShape).background(ChristmasPalette.Card)
            .border(1.dp, ChristmasPalette.Gold.copy(alpha = .3f), slotShape)
            .spatialHoverEffect(enabled = !snapshot.isDemoMode)
            .clickable(enabled = !snapshot.isDemoMode, role = Role.Button, onClick = ui::nextClue)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("✦", Modifier.clearAndSetSemantics {}, style = PicoTheme.typography.labelSmall, color = ChristmasPalette.Gold)
        Text(message, style = PicoTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (stage == 2 && !snapshot.isDemoMode) ChristmasPalette.Gold else ChristmasPalette.Snow)
    }
}

@Composable
private fun DockControls(snapshot: GameSnapshot, openCodex: () -> Unit, openRoom: () -> Unit, collapsed: Boolean) {
    val ui = ChristmasUiBridge
    val demo = snapshot.isDemoMode
    var confirmingReset by remember(demo) { mutableStateOf(false) }
    val primaryHeight = if (collapsed) 28.dp else 30.dp
    Row(Modifier.fillMaxWidth().height(primaryHeight), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ChristmasActionButton("图鉴", Modifier.weight(1f), highlighted = ui.codexOpen, height = primaryHeight, onClick = openCodex)
        ChristmasActionButton("房间", Modifier.weight(1f), highlighted = ui.roomPanelOpen, height = primaryHeight, onClick = openRoom)
        if (!collapsed) {
            ChristmasActionButton("神谕", Modifier.weight(1f), enabled = !demo,
                highlighted = ui.oracleRevealStage > 0, height = primaryHeight, onClick = ui::nextClue)
        }
        ChristmasActionButton(if (demo) "退出演示" else "30s奇境", Modifier.weight(1.38f),
            highlighted = !demo, crimson = demo, height = primaryHeight) {
            if (demo) ChristmasRuntime.demo.stop() else ChristmasRuntime.demo.start()
        }
        if (collapsed) RoomShortcuts(snapshot, collapsed = true, onRequestReset = {})
    }
    if (!collapsed) {
        Row(
            Modifier.fillMaxWidth().height(27.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (confirmingReset && !demo) {
                Text(
                    "清除全部进度？",
                    modifier = Modifier.weight(1.8f),
                    style = PicoTheme.typography.labelSmall,
                    color = ChristmasPalette.Snow,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ChristmasActionButton("取消", Modifier.weight(1f), height = 27.dp, horizontalPadding = 4.dp) {
                    confirmingReset = false
                }
                ChristmasActionButton("确认重置", Modifier.weight(1.3f), enabled = !demo,
                    crimson = true, height = 27.dp, horizontalPadding = 4.dp) {
                    confirmingReset = false
                    ChristmasRuntime.dispatch(GameCommand.ResetProgress)
                }
            } else {
                RoomShortcuts(snapshot, collapsed = false, onRequestReset = { confirmingReset = true })
            }
        }
    }
}

@Composable
private fun RowScope.RoomShortcuts(
    snapshot: GameSnapshot,
    collapsed: Boolean,
    onRequestReset: () -> Unit,
) {
    val ui = ChristmasUiBridge
    val demo = snapshot.isDemoMode
    val mesh = snapshot.atmosphere.showMeshScanOverlay
    val height = if (collapsed) 28.dp else 27.dp
    val canQuickDress = remember(
        collapsed, demo, snapshot.discoveredIds,
        snapshot.props, snapshot.creatures, snapshot.attachments,
    ) {
        !collapsed && !demo && quickDockDressUpCommand(snapshot) != null
    }
    if (canQuickDress) {
        ChristmasActionButton("装扮", Modifier.weight(1f), highlighted = true, height = height, horizontalPadding = 4.dp) {
            val now = ChristmasRuntime.store.snapshot
            if (!now.isDemoMode) quickDockDressUpCommand(now)?.let(ChristmasRuntime::dispatch)
        }
    }
    ChristmasActionButton("网格", Modifier.weight(1f), highlighted = mesh, height = height, horizontalPadding = 4.dp) {
        ChristmasRuntime.dispatch(GameCommand.ToggleAtmosphere(meshOverlay = !mesh))
    }
    if (!collapsed) {
        ChristmasActionButton("音乐", Modifier.weight(1f), highlighted = ui.bgmEnabled && !ui.muted,
            height = height, horizontalPadding = 4.dp, onClick = ui::toggleBgm)
    }
    ChristmasActionButton("静音", Modifier.weight(1f), crimson = ui.muted, height = height,
        horizontalPadding = 4.dp, onClick = ui::toggleMuted)
    if (!collapsed) {
        ChristmasActionButton("清房", Modifier.weight(1f), enabled = !demo, height = height, horizontalPadding = 4.dp) {
            if (!ChristmasRuntime.store.snapshot.isDemoMode) {
                ChristmasRuntime.dispatch(GameCommand.ClearRoomDecor)
            }
        }
        ChristmasActionButton("重置", Modifier.weight(1f), enabled = !demo, crimson = true,
            height = height, horizontalPadding = 4.dp, onClick = onRequestReset)
    }
}

@Composable
private fun FinaleCaption() {
    val visible = rememberChristmasState { it.atmosphere.showFinaleCaption }
    if (!visible) return
    val glow = remember {
        Brush.radialGradient(listOf(ChristmasPalette.Gold.copy(alpha = .18f), ChristmasPalette.Gold.copy(alpha = 0f)))
    }
    Row(Modifier.fillMaxSize().nordicPanelSurface().background(glow).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("✦", Modifier.clearAndSetSemantics {}, color = ChristmasPalette.Gold, style = PicoTheme.typography.titleLarge)
        Text("愿魔法降临你所在的每一寸空间 · Merry Christmas", modifier = Modifier.weight(1f),
            style = PicoTheme.typography.titleMedium, color = ChristmasPalette.Snow, maxLines = 2)
        Text("✦", Modifier.clearAndSetSemantics {}, color = ChristmasPalette.Gold, style = PicoTheme.typography.titleLarge)
        ChristmasActionButton("继续装扮房间", Modifier.width(150.dp), highlighted = true, large = true) {
            ChristmasRuntime.dispatch(GameCommand.DismissFinaleCaption)
        }
    }
}
