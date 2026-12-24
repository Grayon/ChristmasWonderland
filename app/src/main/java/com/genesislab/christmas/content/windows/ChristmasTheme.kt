package com.genesislab.christmas.content.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.genesislab.christmas.core.ChristmasRuntime
import com.genesislab.christmas.core.alchemy.ChristmasHint
import com.genesislab.christmas.core.model.*
import com.genesislab.christmas.spatial.ChristmasSceneController
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal object ChristmasPalette {
    val Snow = Color(0xFFF7F4EA)
    val Frost = Color(0xFFCCE2DA)
    val Muted = Color(0xFF9BB8AE)
    val Gold = Color(0xFFF2C96B)
    val Mint = Color(0xFF7DEBD2)
    val Ice = Color(0xFF8AD8FF)
    val Crimson = Color(0xFFFF7884)
    val Emerald = Color(0xFF2B8A68)
    val Card = Color(0xDB122A23)
    val SelectedCard = Color(0xF01C4236)
    val ReactorSurface = Color(0xE80E231D)
    val SlotSurface = Color(0xCC0A1C17)
    val Action = Color(0xE016342B)
    val ActiveAction = Color(0xFF236E55)
    val CrimsonAction = Color(0xFF9E2B39)
    val Panel = Brush.verticalGradient(listOf(Color(0xEC0B1916), Color(0xF310251F), Color(0xEC091613)))
    val Rim = Brush.linearGradient(listOf(Color(0xCCF5D076), Color(0xA68AD8FF), Color(0xBFE8BC5D)))
    val Progress = Brush.horizontalGradient(listOf(Emerald, Mint, Gold))
}

private val panelShape = RoundedCornerShape(24.dp)
private val cardShape = RoundedCornerShape(15.dp)
private val defaultCardBorder = ChristmasPalette.Frost.copy(alpha = .2f)
private val crimsonButtonEdge = ChristmasPalette.Crimson.copy(alpha = .65f)
private val highlightedButtonEdge = ChristmasPalette.Gold.copy(alpha = .62f)
private val defaultButtonEdge = ChristmasPalette.Frost.copy(alpha = .22f)
private val progressTrackColor = ChristmasPalette.Frost.copy(alpha = .16f)

internal fun Modifier.nordicPanelSurface() = clip(panelShape)
    .background(ChristmasPalette.Panel)
    .border(1.5.dp, ChristmasPalette.Rim, panelShape)

internal fun Modifier.pineCard(accent: Color? = null) =
    pineCard(accent, if (accent == null) ChristmasPalette.Card else ChristmasPalette.SelectedCard)

internal fun Modifier.pineCard(accent: Color?, surface: Color) = clip(cardShape)
    .background(surface)
    .border(1.dp, accent ?: defaultCardBorder, cardShape)

// Only the Stage owns the controller. A late disposal must not disconnect a newer Stage.
internal object ChristmasUiBridge {
    private val panelOperationSeq = AtomicLong(1_000_000_000L)
    fun nextPanelOperationId(): Long = panelOperationSeq.incrementAndGet()

    var muted by mutableStateOf(false)
        private set
    var bgmEnabled by mutableStateOf(true)
        private set
    var oracleRevealStage by mutableIntStateOf(0)
    var codexOpen by mutableStateOf(false)
    var roomPanelOpen by mutableStateOf(false)

    private var discoveryCount = -1
    private var ownerToken: Any? = null
    private var scene: WeakReference<ChristmasSceneController>? = null

    fun attachController(owner: Any, controller: ChristmasSceneController) {
        ownerToken = owner
        scene = WeakReference(controller)
        muted = controller.isMuted()
        bgmEnabled = controller.isBgmEnabled()
    }

    fun detachController(owner: Any) {
        if (ownerToken !== owner) return
        scene = null
        ownerToken = null
    }

    fun recenterWorkspace() {
        scene?.get()?.recenterWorkspace()
    }

    fun requestRefreshRoomScan() {
        scene?.get()?.refreshRoomScan()
    }

    fun tossCreature(): Boolean = scene?.get()?.tossPlayfulCreature() == true

    fun toggleMuted() {
        val controller = scene?.get() ?: return
        controller.setMuted(!controller.isMuted())
        muted = controller.isMuted()
    }

    fun toggleBgm() {
        val controller = scene?.get() ?: return
        controller.setBgmEnabled(!controller.isBgmEnabled())
        bgmEnabled = controller.isBgmEnabled()
    }

    fun trackDiscoveries(count: Int) {
        if (discoveryCount != count) {
            discoveryCount = count
            oracleRevealStage = 0
        }
    }

    fun nextClue() {
        oracleRevealStage = (oracleRevealStage + 1) % 3
    }
}

private val speciesPriority = listOf(
    "arctic_fox", "reindeer", "penguin", "snowman", "christmas_elf", "gingerbread_man",
).withIndex().associate { it.value to it.index }
private val landmarkCapacity = mapOf("glowing_tree" to 8, "xmas_tree" to 8, "fireplace" to 4, "santa_sleigh" to 3)
private val treeOrnaments = listOf("stockings", "bell", "ribbon")
private val fireplaceOrnaments = listOf("stockings", "stockings", "ribbon", "bell")
private val sleighOrnaments = listOf("bell", "ribbon", "stockings")
private val dockOrnaments = treeOrnaments + "santa_hat"
private val dockFireplaceOrder = listOf("stockings", "ribbon", "bell", "santa_hat")

internal fun hasLandmarkDecorHost(snapshot: GameSnapshot): Boolean =
    snapshot.props.any { it.elementId in landmarkCapacity }

internal fun hasAnyAccessoryHost(snapshot: GameSnapshot): Boolean =
    snapshot.creatures.isNotEmpty() || hasLandmarkDecorHost(snapshot)

private fun AttachedAccessory.replaceWith(id: String) =
    GameCommand.AttachAccessory(id, hostType, hostId, slotIndex)

private fun List<String>.nextAfter(id: String): String = this[(indexOf(id) + 1) % size]

private class Landmark(val prop: PlacedRoomProp, val hooks: List<AttachedAccessory>) {
    val hasOpenHook get() = hooks.size < landmarkCapacity.getValue(prop.elementId)

    fun decorate(id: String) = GameCommand.AttachAccessory(id, AccessoryHostType.PROP, prop.propId.toString())
}

// Only live hosts participate in replacement. Furniture still counts toward the global limit.
private class DressUpTargets(snapshot: GameSnapshot) {
    private val canAdd = snapshot.attachments.size < ATTACHMENT_LIMIT
    private val creatureIds = snapshot.creatures.sortedWith(
        compareBy<RoomCreatureState> { speciesPriority[it.elementId] ?: Int.MAX_VALUE }.thenBy { it.creatureId },
    ).map { it.creatureId.toString() }
    private val worn = snapshot.attachments.filter {
        it.hostType == AccessoryHostType.CREATURE && it.hostId in creatureIds
    }
    private val landmarks = snapshot.props.mapNotNull { prop ->
        val capacity = landmarkCapacity[prop.elementId] ?: return@mapNotNull null
        val hostId = prop.propId.toString()
        Landmark(prop, snapshot.attachments.filter {
            it.hostType == AccessoryHostType.PROP && it.hostId == hostId && it.slotIndex in 0 until capacity
        })
    }

    fun dressCreature(id: String): GameCommand.AttachAccessory? {
        val slot = if (id == "santa_hat") 0 else 1
        for (hostId in creatureIds) {
            val current = worn.firstOrNull { it.hostId == hostId && it.slotIndex == slot }
            if (current == null && !canAdd) continue
            if (current != null && (slot == 1 || current.accessoryElementId == id)) continue
            return GameCommand.AttachAccessory(id, AccessoryHostType.CREATURE, hostId, slotIndex = slot)
        }
        return null
    }

    fun openLandmark(fireplaceFirst: Boolean = false, balance: Boolean = false): Landmark? {
        if (!canAdd) return null
        // Exhaust the trees and fireplaces before using the sleigh, even when balancing hook counts.
        return landmarks.filter { it.hasOpenHook }.minWithOrNull(
            compareBy<Landmark> { it.prop.elementId == "santa_sleigh" }
                .thenBy { if (balance) it.hooks.size else 0 }
                .thenBy {
                    when (it.prop.elementId) {
                        "fireplace" -> if (fireplaceFirst || (balance && it.hooks.isEmpty())) 0 else 3
                        "glowing_tree" -> 1
                        "xmas_tree" -> 2
                        else -> 4
                    }
                }
                .thenBy { it.prop.propId },
        )
    }

    fun oldestHook(): AttachedAccessory? = landmarks.flatMap { it.hooks }.minByOrNull { it.attachmentId }

    fun oldestWorn(slot: Int): AttachedAccessory? =
        worn.filter { it.slotIndex == slot }.minByOrNull { it.attachmentId }
}

internal fun nextSantaHatCreatureCommand(snapshot: GameSnapshot): GameCommand.AttachAccessory? {
    val targets = DressUpTargets(snapshot)
    return targets.dressCreature("santa_hat") ?: targets.oldestWorn(0)?.replaceWith("santa_hat")
}

internal fun nextLandmarkDecorCommand(snapshot: GameSnapshot): GameCommand.AttachAccessory? {
    val targets = DressUpTargets(snapshot)
    val landmark = targets.openLandmark(balance = true)
    if (landmark != null) {
        val ornaments = when (landmark.prop.elementId) {
            "fireplace" -> fireplaceOrnaments
            "santa_sleigh" -> sleighOrnaments
            else -> treeOrnaments
        }
        return landmark.decorate(ornaments[landmark.hooks.size % ornaments.size])
    }
    val oldest = targets.oldestHook() ?: return null
    return oldest.replaceWith(treeOrnaments.nextAfter(oldest.accessoryElementId))
}

internal fun quickDockDressUpCommand(snapshot: GameSnapshot): GameCommand.AttachAccessory? {
    val known = snapshot.discoveredIds
    if (!known.any(::isAccessoryElement) || !hasAnyAccessoryHost(snapshot)) return null
    val targets = DressUpTargets(snapshot)
    if ("santa_hat" in known) targets.dressCreature("santa_hat")?.let { return it }
    val collar = when {
        "bell" in known -> "bell"
        "ribbon" in known -> "ribbon"
        else -> null
    }
    if (collar != null) targets.dressCreature(collar)?.let { return it }

    val unlocked = dockOrnaments.filter { it in known }
    targets.openLandmark(fireplaceFirst = true)?.let { landmark ->
        val id = if (landmark.prop.elementId == "fireplace") {
            dockFireplaceOrder.first { it in known }
        } else {
            unlocked[landmark.hooks.size % unlocked.size]
        }
        return landmark.decorate(id)
    }
    // Stockings can also fill a collar when no bell or ribbon is available.
    if (collar == null && "stockings" in known) targets.dressCreature("stockings")?.let { return it }
    targets.oldestHook()?.let { return it.replaceWith(unlocked.nextAfter(it.accessoryElementId)) }
    val collars = unlocked.filterNot { it == "santa_hat" }
    val head = if ("santa_hat" in known) targets.oldestWorn(0) else null
    val neck = if (collars.isNotEmpty()) targets.oldestWorn(1) else null
    val oldest = listOfNotNull(head, neck).minByOrNull { it.attachmentId } ?: return null
    return oldest.replaceWith(if (oldest.slotIndex == 0) "santa_hat" else collars.nextAfter(oldest.accessoryElementId))
}

internal data class RoomDressUpState(
    val canToss: Boolean,
    val canHat: Boolean,
    val canDecorate: Boolean,
    val hasAnyHost: Boolean,
)

internal fun computeRoomDressUpState(snapshot: GameSnapshot): RoomDressUpState {
    if (snapshot.isDemoMode) {
        return RoomDressUpState(
            canToss = false,
            canHat = false,
            canDecorate = false,
            hasAnyHost = hasAnyAccessoryHost(snapshot),
        )
    }
    val targets = DressUpTargets(snapshot)
    return RoomDressUpState(
        canToss = snapshot.creatures.isNotEmpty(),
        canHat = targets.dressCreature("santa_hat") != null || targets.oldestWorn(0) != null,
        canDecorate = targets.openLandmark(balance = true) != null || targets.oldestHook() != null,
        hasAnyHost = hasAnyAccessoryHost(snapshot),
    )
}

internal fun dressSpecificAccessoryCommand(
    snapshot: GameSnapshot, accessoryElementId: String,
): GameCommand.AttachAccessory? {
    if (!isAccessoryElement(accessoryElementId)) return null
    val targets = DressUpTargets(snapshot)
    val creatureFirst = accessoryElementId == "santa_hat" || accessoryElementId == "bell"
    if (creatureFirst) targets.dressCreature(accessoryElementId)?.let { return it }
    targets.openLandmark(fireplaceFirst = accessoryElementId == "stockings")?.let {
        return it.decorate(accessoryElementId)
    }
    if (!creatureFirst) targets.dressCreature(accessoryElementId)?.let { return it }
    val oldest = if (accessoryElementId == "santa_hat") {
        targets.oldestWorn(0) ?: targets.oldestHook()
    } else {
        targets.oldestHook() ?: targets.oldestWorn(1)
    }
    return oldest?.replaceWith(accessoryElementId)
}

private fun samePropIdentities(a: List<PlacedRoomProp>, b: List<PlacedRoomProp>): Boolean {
    if (a === b) return true
    if (a.size != b.size) return false
    for (i in a.indices) {
        if (a[i].propId != b[i].propId || a[i].elementId != b[i].elementId) return false
    }
    return true
}

private fun sameCreatureIdentities(a: List<RoomCreatureState>, b: List<RoomCreatureState>): Boolean {
    if (a === b) return true
    if (a.size != b.size) return false
    for (i in a.indices) {
        if (a[i].creatureId != b[i].creatureId || a[i].elementId != b[i].elementId) return false
    }
    return true
}

private fun sameRecentHistory(a: List<SynthesisRecord>, b: List<SynthesisRecord>, limit: Int = 15): Boolean {
    if (a === b) return true
    val count = minOf(a.size, limit)
    if (count != minOf(b.size, limit)) return false
    for (i in 0 until count) {
        if (a[i] != b[i]) return false
    }
    return true
}

internal fun sameUiState(a: GameSnapshot, b: GameSnapshot): Boolean {
    if (a === b) return true
    return a.isDemoMode == b.isDemoMode &&
        a.wonderlandLevel == b.wonderlandLevel &&
        a.selectedOrbId == b.selectedOrbId &&
        a.atmosphere == b.atmosphere &&
        a.room.source == b.room.source &&
        a.room.livePlaneCount == b.room.livePlaneCount &&
        a.room.liveMeshCount == b.room.liveMeshCount &&
        a.discoveredIds == b.discoveredIds &&
        a.orbs == b.orbs &&
        a.history == b.history &&
        a.attachments == b.attachments &&
        samePropIdentities(a.props, b.props) &&
        sameCreatureIdentities(a.creatures, b.creatures)
}

internal fun sameDockUiState(a: GameSnapshot, b: GameSnapshot): Boolean {
    if (a === b) return true
    return a.isDemoMode == b.isDemoMode &&
        a.wonderlandLevel == b.wonderlandLevel &&
        a.selectedOrbId == b.selectedOrbId &&
        a.atmosphere.showMeshScanOverlay == b.atmosphere.showMeshScanOverlay &&
        a.room.source == b.room.source &&
        a.room.livePlaneCount == b.room.livePlaneCount &&
        a.discoveredIds == b.discoveredIds &&
        a.orbs == b.orbs &&
        a.history == b.history &&
        a.attachments == b.attachments &&
        samePropIdentities(a.props, b.props) &&
        sameCreatureIdentities(a.creatures, b.creatures)
}

internal fun sameCodexUiState(a: GameSnapshot, b: GameSnapshot): Boolean {
    if (a === b) return true
    return a.isDemoMode == b.isDemoMode &&
        a.orbs.size == b.orbs.size &&
        a.discoveredIds == b.discoveredIds &&
        a.attachments == b.attachments &&
        samePropIdentities(a.props, b.props) &&
        sameCreatureIdentities(a.creatures, b.creatures)
}

internal fun sameRoomWindowUiState(a: GameSnapshot, b: GameSnapshot): Boolean {
    if (a === b) return true
    return a.isDemoMode == b.isDemoMode &&
        a.wonderlandLevel == b.wonderlandLevel &&
        a.atmosphere.showMeshScanOverlay == b.atmosphere.showMeshScanOverlay &&
        a.atmosphere.snowfallActive == b.atmosphere.snowfallActive &&
        a.atmosphere.auroraActive == b.atmosphere.auroraActive &&
        a.atmosphere.santaSleighFlying == b.atmosphere.santaSleighFlying &&
        a.room.source == b.room.source &&
        a.room.livePlaneCount == b.room.livePlaneCount &&
        a.room.liveMeshCount == b.room.liveMeshCount &&
        a.discoveredIds == b.discoveredIds &&
        a.orbs == b.orbs &&
        a.attachments == b.attachments &&
        sameRecentHistory(a.history, b.history) &&
        samePropIdentities(a.props, b.props) &&
        sameCreatureIdentities(a.creatures, b.creatures)
}

@Composable
internal fun rememberChristmasSnapshot(
    areEquivalent: (GameSnapshot, GameSnapshot) -> Boolean = ::sameUiState,
): GameSnapshot {
    val appContext = LocalContext.current.applicationContext
    val currentEquivalent by rememberUpdatedState(areEquivalent)
    val state = remember(appContext) {
        ChristmasRuntime.initialize(appContext)
        mutableStateOf(ChristmasRuntime.store.snapshot, structuralEqualityPolicy())
    }
    DisposableEffect(state) {
        val unsubscribe = ChristmasRuntime.observe { incoming ->
            ChristmasUiBridge.trackDiscoveries(incoming.discoveredIds.size)
            if (!currentEquivalent(state.value, incoming)) {
                state.value = incoming
            }
        }
        onDispose { unsubscribe() }
    }
    return state.value
}

@Composable
internal fun <T> rememberChristmasState(selector: (GameSnapshot) -> T): T {
    val appContext = LocalContext.current.applicationContext
    val currentSelector by rememberUpdatedState(selector)
    val state = remember(appContext) {
        ChristmasRuntime.initialize(appContext)
        mutableStateOf(currentSelector(ChristmasRuntime.store.snapshot))
    }
    DisposableEffect(state) {
        val unsubscribe = ChristmasRuntime.observe { incoming ->
            ChristmasUiBridge.trackDiscoveries(incoming.discoveredIds.size)
            val projected = currentSelector(incoming)
            if (state.value != projected) {
                state.value = projected
            }
        }
        onDispose { unsubscribe() }
    }
    return state.value
}

@Composable
internal fun ChristmasActionButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    crimson: Boolean = false,
    large: Boolean = false,
    height: Dp? = null,
    horizontalPadding: Dp = 8.dp,
    onClick: () -> Unit,
) {
    val buttonHeight = height ?: if (large) 42.dp else 32.dp
    val fill = when {
        crimson -> ChristmasPalette.CrimsonAction
        highlighted -> ChristmasPalette.ActiveAction
        else -> ChristmasPalette.Action
    }
    val edge = when {
        crimson -> crimsonButtonEdge
        highlighted -> highlightedButtonEdge
        else -> defaultButtonEdge
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(buttonHeight).border(1.dp, edge, CircleShape),
        shape = CircleShape,
        size = ButtonDefaults.buttonSize(height = buttonHeight, minWidth = 36.dp),
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ChristmasPalette.Snow),
    ) {
        Text(label, style = if (large) PicoTheme.typography.labelLarge else PicoTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ChristmasPill(label: String, tint: Color, modifier: Modifier = Modifier) {
    Text(
        label, style = PicoTheme.typography.labelMedium, color = tint,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.background(tint.copy(alpha = .09f), CircleShape)
            .border(1.dp, tint.copy(alpha = .32f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

@Composable
internal fun ChristmasProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val fraction = progress.coerceIn(0f, 1f)
    Box(modifier.fillMaxWidth().height(5.dp).progressSemantics(fraction)
        .background(progressTrackColor, CircleShape)) {
        Spacer(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(ChristmasPalette.Progress, CircleShape))
    }
}

private class OrbBadgeStyle(
    val secondary: Color,
    val rim: Color,
    val halo: Brush,
    val glass: Brush,
)

private val orbBadgeStyles = ConcurrentHashMap<String, OrbBadgeStyle>()

private fun orbBadgeStyle(element: ElementDef): OrbBadgeStyle =
    orbBadgeStyles.computeIfAbsent(element.id) {
        val accent = Color(android.graphics.Color.parseColor(element.accentHex))
        val secondary = Color(android.graphics.Color.parseColor(element.secondaryHex))
        OrbBadgeStyle(
            secondary = secondary,
            rim = secondary.copy(alpha = .8f),
            halo = Brush.radialGradient(.55f to accent.copy(alpha = .55f), 1f to accent.copy(alpha = 0f)),
            glass = Brush.linearGradient(listOf(secondary, accent, accent, ChristmasPalette.Card)),
        )
    }

@Composable
internal fun ChristmasElementOrbBadge(element: ElementDef, diameter: Dp) {
    val style = remember(element.id) { orbBadgeStyle(element) }
    Spacer(
        Modifier.size(diameter).drawWithCache {
            val r = size.minDimension / 2f
            val innerR = r * .73f
            val dotR = r * .07f
            val rimStroke = Stroke(.85.dp.toPx())
            val sparkleWidth = .95.dp.toPx()
            val cx = size.width / 2f
            val cy = size.height / 2f
            val sx = cx - .24f * r
            val sy = cy - .26f * r
            val dx = .18f * r
            val dy = .23f * r
            val hStart = Offset(sx - dx, sy)
            val hEnd = Offset(sx + dx, sy)
            val vStart = Offset(sx, sy - dy)
            val vEnd = Offset(sx, sy + dy)
            val dotCenter = Offset(cx + .28f * r, cy + .22f * r)
            onDrawBehind {
                drawCircle(style.halo, r)
                drawCircle(style.glass, innerR)
                drawCircle(style.rim, innerR, style = rimStroke)
                drawLine(Color.White, hStart, hEnd, sparkleWidth)
                drawLine(Color.White, vStart, vEnd, sparkleWidth)
                drawCircle(style.secondary, dotR, dotCenter)
            }
        },
    )
}

@Composable
internal fun ChristmasRecipeRow(firstId: String, secondId: String, resultId: String, modifier: Modifier = Modifier) {
    val catalog = ChristmasRuntime.catalog
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ChristmasElementOrbBadge(catalog[resultId], 22.dp)
        Text("${catalog[firstId].nameZh} + ${catalog[secondId].nameZh} → ${catalog[resultId].nameZh}",
            style = PicoTheme.typography.bodySmall, color = ChristmasPalette.Snow)
    }
}

internal fun roleShortLabel(role: SpatialRole) = when (role) {
    SpatialRole.TABLE_PROP -> "桌"
    SpatialRole.FLOOR_CREATURE -> "地"
    SpatialRole.FLOOR_LANDMARK -> "地标"
    SpatialRole.WALL_DECOR -> "墙"
    SpatialRole.ROOM_ATMOSPHERE -> "全屋"
    SpatialRole.INGREDIENT -> "材"
}

internal fun roleTint(role: SpatialRole) = when (role) {
    SpatialRole.TABLE_PROP, SpatialRole.FLOOR_LANDMARK -> ChristmasPalette.Gold
    SpatialRole.FLOOR_CREATURE, SpatialRole.WALL_DECOR -> ChristmasPalette.Mint
    SpatialRole.ROOM_ATMOSPHERE -> ChristmasPalette.Ice
    SpatialRole.INGREDIENT -> ChristmasPalette.Frost
}

internal val RoomSnapshot.isLive: Boolean
    get() = source == RoomSource.LIVE_PICO_PLANES || source == RoomSource.LIVE_PICO_PLANES_AND_MESH

internal fun compactRoomBadge(room: RoomSnapshot): String =
    if (room.isLive) "实景 ${room.livePlaneCount}面" else "自动适配"

internal fun compactOracleClueText(hint: ChristmasHint?, revealStage: Int, state: GameSnapshot): String {
    if (hint == null) return "神谕: 圣诞图鉴已集齐 ✦"
    if (hint.firstElementId !in state.discoveredIds || hint.secondElementId !in state.discoveredIds) {
        return "神谕: 点选两枚元素尝试合成…"
    }
    val catalog = ChristmasRuntime.catalog
    val first = catalog[hint.firstElementId].nameZh
    val second = catalog[hint.secondElementId].nameZh
    val target = catalog[hint.resultElementId].nameZh
    return when (revealStage) {
        2 -> "神谕: 「$first」+「$second」➔ $target"
        1 -> "神谕: ${hint.message}"
        else -> if (first == second) "神谕: 试试两份「$first」相合…" else "神谕: 试试「$first」+「$second」…"
    }
}

internal fun roomSourceLabel(room: RoomSnapshot) = when (room.source) {
    RoomSource.LIVE_PICO_PLANES -> "真实房间 · ${room.livePlaneCount}平面"
    RoomSource.LIVE_PICO_PLANES_AND_MESH -> "真实房间 · ${room.livePlaneCount}面/${room.liveMeshCount}网"
    else -> "模拟客厅 · 开箱即用"
}

internal fun oracleClueText(hint: ChristmasHint?, revealStage: Int, state: GameSnapshot): String {
    if (hint == null) return "圣诞图鉴已集齐，给房间添一份喜欢的装饰吧。"
    if (hint.firstElementId !in state.discoveredIds || hint.secondElementId !in state.discoveredIds) {
        return "让手边的两颗元素球碰一碰吧。"
    }
    val catalog = ChristmasRuntime.catalog
    val first = catalog[hint.firstElementId].nameZh
    val target = catalog[hint.resultElementId]
    val role = when (target.spatialRole) {
        SpatialRole.INGREDIENT -> "合成素材"
        SpatialRole.TABLE_PROP -> "桌面小礼物"
        SpatialRole.FLOOR_CREATURE -> "地面小生灵"
        SpatialRole.FLOOR_LANDMARK -> "落地装饰"
        SpatialRole.WALL_DECOR -> "墙上挂饰"
        SpatialRole.ROOM_ATMOSPHERE -> "全屋天象"
    }
    return when (revealStage) {
        2 -> "$first + ${catalog[hint.secondElementId].nameZh} → ${target.nameZh}"
        1 -> hint.message
        else -> "从${first}开始，试着唤醒新的${role}吧。"
    }
}
