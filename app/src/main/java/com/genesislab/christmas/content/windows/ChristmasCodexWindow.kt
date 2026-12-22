package com.genesislab.christmas.content.windows

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.genesislab.christmas.core.ChristmasRuntime
import com.genesislab.christmas.core.model.ElementCategory
import com.genesislab.christmas.core.model.ElementDef
import com.genesislab.christmas.core.model.GameCommand
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.ORB_LIMIT
import com.genesislab.christmas.core.model.SpatialRole
import com.genesislab.christmas.core.model.isAccessoryElement
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect

private enum class CodexFilter(val label: String, vararg val categories: ElementCategory) {
    ALL("全部"),
    TABLE("桌面礼盒", ElementCategory.TABLE_GIFT),
    CREATURES("地面生灵", ElementCategory.CREATURE),
    DECOR("地标墙饰", ElementCategory.LANDMARK_WALL),
    SKY("雪景天象", ElementCategory.WONDERLAND),
    MATERIALS("基础素材", ElementCategory.BASIC, ElementCategory.MATERIAL),
}

@Composable
fun ChristmasCodexWindow() {
    val snapshot = rememberChristmasSnapshot(::sameCodexUiState)
    DisposableEffect(Unit) {
        ChristmasUiBridge.codexOpen = true
        onDispose { ChristmasUiBridge.codexOpen = false }
    }
    val elements = ChristmasRuntime.catalog.elements
    val known = snapshot.discoveredIds
    var filter by remember { mutableStateOf(CodexFilter.ALL) }
    val group = remember(filter, elements) {
        if (filter == CodexFilter.ALL) elements else elements.filter { it.category in filter.categories }
    }
    val discoveredInGroup = remember(group, known) { group.count { it.id in known } }
    var focusedElementId by remember(filter) { mutableStateOf(group.firstOrNull { it.id in known }?.id) }
    val focus = remember(group, focusedElementId) {
        group.firstOrNull { it.id == focusedElementId } ?: group.firstOrNull()
    }
    val onElementClick = remember(filter) {
        { elementId: String ->
            focusedElementId = elementId
            val now = ChristmasRuntime.store.snapshot
            if (!now.isDemoMode && elementId in now.discoveredIds) {
                ChristmasRuntime.dispatch(GameCommand.DeployElementFromCodex(elementId))
            }
        }
    }

    Column(Modifier.fillMaxSize().nordicPanelSurface().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("圣诞图鉴", modifier = Modifier.weight(1f), style = PicoTheme.typography.titleLarge,
                color = ChristmasPalette.Snow)
            ChristmasPill("${known.size} / ${elements.size}", ChristmasPalette.Gold)
        }
        ChristmasProgressBar(known.size.toFloat() / elements.size)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CodexFilter.entries.forEach { tab ->
                ChristmasActionButton(tab.label, Modifier.width(if (tab == CodexFilter.ALL) 58.dp else 88.dp)
                    .semantics { selected = filter == tab }, highlighted = filter == tab) { filter = tab }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("已发现 $discoveredInGroup / ${group.size}",
                style = PicoTheme.typography.labelMedium, color = ChristmasPalette.Frost)
            Text("工作台 ${snapshot.orbs.size}/$ORB_LIMIT",
                style = PicoTheme.typography.labelMedium, color = ChristmasPalette.Mint)
        }
        key(filter) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(group, key = { it.id }) { element ->
                    val discovered = element.id in known
                    ElementCard(element, discovered, focus == element, onElementClick)
                }
            }
        }
        if (focus != null) {
            FocusCard(focus, snapshot, discovered = focus.id in known, enabled = !snapshot.isDemoMode)
        }
    }
}

@Composable
private fun ElementCard(
    element: ElementDef,
    discovered: Boolean,
    focused: Boolean,
    onElementClick: (String) -> Unit,
) {
    val onClick = remember(element.id, onElementClick) { { onElementClick(element.id) } }
    Row(
        Modifier.fillMaxWidth().height(52.dp).pineCard(if (focused) ChristmasPalette.Gold else null)
            .spatialHoverEffect()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = focused }
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (discovered) {
            ChristmasElementOrbBadge(element, 32.dp)
        } else {
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                Text("✧", Modifier.clearAndSetSemantics {}, style = PicoTheme.typography.titleMedium,
                    color = ChristmasPalette.Muted)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (discovered) element.nameZh else "???",
                style = PicoTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (discovered) ChristmasPalette.Snow else ChristmasPalette.Muted)
            ChristmasPill(roleShortLabel(element.spatialRole),
                if (discovered) roleTint(element.spatialRole) else ChristmasPalette.Muted)
        }
    }
}

@Composable
private fun FocusCard(element: ElementDef, snapshot: GameSnapshot, discovered: Boolean, enabled: Boolean) {
    Column(Modifier.fillMaxWidth().height(112.dp).pineCard().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
        if (!discovered) {
            Text("未解锁的圣诞元素", style = PicoTheme.typography.titleMedium, color = ChristmasPalette.Gold)
            Text("可通过手边元素球合成解锁，或在「房间」窗口查看神谕线索。",
                style = PicoTheme.typography.bodyMedium, color = ChristmasPalette.Frost)
            return@Column
        }
        val role = element.spatialRole
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChristmasElementOrbBadge(element, 28.dp)
            Text(element.nameZh, style = PicoTheme.typography.titleSmall, color = ChristmasPalette.Snow)
            Text(element.nameEn, modifier = Modifier.weight(1f), style = PicoTheme.typography.bodySmall,
                color = ChristmasPalette.Frost, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ChristmasPill(roleShortLabel(role), roleTint(role))
        }
        Text(element.summaryZh, modifier = Modifier.weight(1f), style = PicoTheme.typography.bodySmall,
            color = ChristmasPalette.Frost, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val ingredient = role == SpatialRole.INGREDIENT
        val showDressUp = remember(element.id, snapshot.props, snapshot.creatures) {
            isAccessoryElement(element.id) && hasAnyAccessoryHost(snapshot)
        }
        val canDress = remember(
            enabled, showDressUp, element.id,
            snapshot.props, snapshot.creatures, snapshot.attachments,
        ) {
            enabled && showDressUp && dressSpecificAccessoryCommand(snapshot, element.id) != null
        }
        val padding = if (showDressUp) 5.dp else 8.dp
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (showDressUp) 5.dp else 6.dp)) {
            if (!ingredient) {
                ChristmasActionButton(
                    if (role == SpatialRole.ROOM_ATMOSPHERE) "触发全屋天象" else "一键放入房间",
                    Modifier.weight(if (showDressUp) 1.1f else 1.35f), enabled = enabled,
                    highlighted = true, horizontalPadding = padding,
                ) { ChristmasRuntime.dispatch(GameCommand.DeployElementFromCodex(element.id)) }
            }
            if (showDressUp) {
                ChristmasActionButton("戴给生灵/挂树", Modifier.weight(if (ingredient) 1.2f else 1.25f),
                    enabled = canDress, highlighted = true, horizontalPadding = padding) {
                    val now = ChristmasRuntime.store.snapshot
                    if (!now.isDemoMode && element.id in now.discoveredIds) {
                        dressSpecificAccessoryCommand(now, element.id)?.let(ChristmasRuntime::dispatch)
                    }
                }
            }
            ChristmasActionButton(if (ingredient) "召唤到工作台" else "召球合成",
                Modifier.weight(if (showDressUp && !ingredient) 0.85f else 1f), enabled = enabled,
                highlighted = ingredient && !showDressUp, horizontalPadding = padding) {
                ChristmasRuntime.dispatch(GameCommand.SpawnOrb(element.id))
            }
        }
    }
}
