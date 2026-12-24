package com.genesislab.christmas.content.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.genesislab.christmas.core.ChristmasRuntime
import com.genesislab.christmas.core.alchemy.ChristmasHint
import com.genesislab.christmas.core.model.GameCommand
import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.SynthesisRecord
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.SwitchDefaults
import com.pico.spatial.ui.design.Text

private enum class RoomTab(val label: String) {
    OVERVIEW("总览"), JOURNAL("手记"), ORACLE("神谕")
}

@Composable
fun ChristmasRoomWindow() {
    val snapshot = rememberChristmasSnapshot(::sameRoomWindowUiState)
    DisposableEffect(Unit) {
        ChristmasUiBridge.roomPanelOpen = true
        onDispose { ChristmasUiBridge.roomPanelOpen = false }
    }
    var tab by remember { mutableStateOf(RoomTab.OVERVIEW) }
    val recentHistory = remember(snapshot.history) { snapshot.history.take(15) }
    Column(Modifier.fillMaxSize().nordicPanelSurface().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("房间与奇境控制", modifier = Modifier.weight(1f), style = PicoTheme.typography.titleLarge,
                color = ChristmasPalette.Snow)
            ChristmasPill("${snapshot.level.label} ${snapshot.level.titleZh}", ChristmasPalette.Gold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoomTab.entries.forEach { section ->
                ChristmasActionButton(section.label, Modifier.weight(1f).semantics { selected = tab == section },
                    highlighted = tab == section) { tab = section }
            }
        }
        key(tab) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (tab == RoomTab.OVERVIEW) {
                    item(key = "room_sensing") { RoomSensing(snapshot) }
                    item(key = "dress_up") { DressUpControls(snapshot) }
                    item(key = "atmosphere") { AtmosphereControls(snapshot) }
                }
                if (tab != RoomTab.JOURNAL) {
                    item(key = "oracle") { OracleCard(snapshot) }
                }
                if (tab != RoomTab.ORACLE) {
                    item(key = "journal_header") { JournalHeaderCard(recentHistory.size) }
                    if (recentHistory.isEmpty()) {
                        item(key = "journal_empty") { JournalEmptyCard() }
                    } else {
                        val totalHistory = snapshot.history.size
                        itemsIndexed(
                            items = recentHistory,
                            key = { index, record ->
                                val ordinal = totalHistory - index
                                "journal_${ordinal}_${record.firstElementId}_${record.secondElementId}_${record.resultElementId}"
                            },
                        ) { _, record ->
                            JournalEntryRow(record)
                        }
                    }
                }
                if (tab == RoomTab.OVERVIEW) {
                    item(key = "divider") { HorizontalDivider(color = PicoTheme.colorScheme.dividerLine) }
                    item(key = "management") { RoomManagement(snapshot.isDemoMode) }
                }
            }
        }
    }
}

@Composable
private fun RoomCard(title: String, badge: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().pineCard().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = PicoTheme.typography.titleSmall,
                color = ChristmasPalette.Snow)
            badge()
        }
        content()
    }
}

@Composable
private fun RoomSensing(snapshot: GameSnapshot) {
    val room = snapshot.room
    RoomCard("空间感知", badge = {
        ChristmasPill(if (room.isLive) "真实 PICO 空间 · ${room.livePlaneCount}面" else compactRoomBadge(room),
            if (room.isLive) ChristmasPalette.Ice else ChristmasPalette.Gold)
    }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Metric("平面 ${room.livePlaneCount}")
            Metric("网格 ${room.liveMeshCount}")
            Metric("摆件 ${snapshot.props.size}")
            Metric("生灵 ${snapshot.creatures.size}")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChristmasActionButton("刷新空间扫描", Modifier.weight(2f),
                onClick = ChristmasUiBridge::requestRefreshRoomScan)
            ChristmasActionButton("回正", Modifier.weight(1f), onClick = ChristmasUiBridge::recenterWorkspace)
        }
    }
}

@Composable
private fun Metric(label: String) {
    Text(label, style = PicoTheme.typography.labelMedium, color = ChristmasPalette.Frost)
}

@Composable
private fun DressUpControls(snapshot: GameSnapshot) {
    val dressUp = remember(snapshot.isDemoMode, snapshot.props, snapshot.creatures, snapshot.attachments) {
        computeRoomDressUpState(snapshot)
    }
    RoomCard("空间装扮与互动", badge = {
        ChristmasPill("已穿戴/挂饰 ${snapshot.attachments.size} 件",
            if (snapshot.attachments.isNotEmpty()) ChristmasPalette.Gold else ChristmasPalette.Mint)
    }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChristmasActionButton("给小动物戴圣诞帽", Modifier.weight(1f),
                enabled = dressUp.canHat, highlighted = dressUp.canHat, horizontalPadding = 6.dp) {
                val now = ChristmasRuntime.store.snapshot
                if (!now.isDemoMode) nextSantaHatCreatureCommand(now)?.let(ChristmasRuntime::dispatch)
            }
            ChristmasActionButton("挂饰圣诞树/壁炉", Modifier.weight(1f),
                enabled = dressUp.canDecorate, highlighted = dressUp.canDecorate, horizontalPadding = 6.dp) {
                val now = ChristmasRuntime.store.snapshot
                if (!now.isDemoMode) nextLandmarkDecorCommand(now)?.let(ChristmasRuntime::dispatch)
            }
        }
        ChristmasActionButton("抛起动物逗乐", Modifier.fillMaxWidth(), enabled = dressUp.canToss) {
            if (!ChristmasRuntime.store.snapshot.isDemoMode) ChristmasUiBridge.tossCreature()
        }
        val hint = if (dressUp.hasAnyHost) {
            "也可直接拖物品挪位 · 抓动物抛飞 · 拖帽袜装扮"
        } else {
            "合成小动物、圣诞树或壁炉后即可一键装扮与抛飞"
        }
        Text(hint, style = PicoTheme.typography.bodySmall, color = ChristmasPalette.Frost,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AtmosphereControls(snapshot: GameSnapshot) {
    val atmosphere = snapshot.atmosphere
    RoomCard("奇境氛围") {
        AtmosphereSwitch("空间网格霜花透视", atmosphere.showMeshScanOverlay) {
            ChristmasRuntime.dispatch(GameCommand.ToggleAtmosphere(meshOverlay = it))
        }
        AtmosphereSwitch("全屋飘雪", atmosphere.snowfallActive) {
            ChristmasRuntime.dispatch(GameCommand.ToggleAtmosphere(snowfall = it))
        }
        AtmosphereSwitch("极光与雪橇", atmosphere.auroraActive || atmosphere.santaSleighFlying) {
            ChristmasRuntime.dispatch(GameCommand.ToggleAtmosphere(aurora = it, sleighFlying = it))
        }
        if ("santa_miracle" in snapshot.discoveredIds) {
            ChristmasActionButton("重播圣诞奇迹", Modifier.fillMaxWidth(),
                enabled = !snapshot.isDemoMode, highlighted = true) {
                ChristmasRuntime.dispatch(GameCommand.ReplayFinale)
            }
        }
    }
}

@Composable
private fun AtmosphereSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = PicoTheme.typography.bodyMedium,
            color = if (checked) ChristmasPalette.Mint else ChristmasPalette.Frost)
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = label },
            colors = SwitchDefaults.switchColors(
                checkedTrackColor = ChristmasPalette.Emerald,
                checkedThumbColor = ChristmasPalette.Snow,
                uncheckedTrackColor = PicoTheme.colorScheme.fillTertiary,
                uncheckedThumbColor = ChristmasPalette.Frost,
            ),
        )
    }
}

@Composable
private fun OracleCard(snapshot: GameSnapshot) {
    val hint = remember(snapshot.discoveredIds, snapshot.wonderlandLevel) {
        ChristmasRuntime.hints.nextHint(snapshot)
    }
    val stage = ChristmasUiBridge.oracleRevealStage
    val clueText = remember(hint, stage, snapshot.discoveredIds) {
        oracleClueText(hint, stage, snapshot)
    }
    val missing = remember(hint, snapshot.orbs) {
        hint?.let { missingIngredient(it, snapshot) }
    }
    val label = when {
        hint == null -> "已集齐"
        stage == 2 -> "完整配方 3/3"
        else -> "线索 ${stage + 1}/3"
    }
    RoomCard("圣诞神谕", badge = { ChristmasPill(label, ChristmasPalette.Gold) }) {
        Text(clueText, style = PicoTheme.typography.bodyMedium,
            color = if (stage == 2) ChristmasPalette.Gold else ChristmasPalette.Frost)
        if (hint != null) {
            if (stage > 0) {
                val catalog = ChristmasRuntime.catalog
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ChristmasElementOrbBadge(catalog[hint.firstElementId], 26.dp)
                    ChristmasElementOrbBadge(catalog[hint.secondElementId], 26.dp)
                    Metric(if (missing == null) "原料已在工作台" else "可召回缺少的原料")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChristmasActionButton(if (stage == 2) "从头查看" else "下一级提示",
                    Modifier.weight(1f), highlighted = stage != 2, onClick = ChristmasUiBridge::nextClue)
                ChristmasActionButton("召回原料", Modifier.weight(1f),
                    enabled = !snapshot.isDemoMode && stage > 0 && missing != null) {
                    recallIngredients(hint)
                }
                if (stage == 2) {
                    ChristmasActionButton("直接合成", Modifier.weight(1f),
                        enabled = !snapshot.isDemoMode, highlighted = true) {
                        ChristmasRuntime.dispatch(GameCommand.CombineElements(
                            hint.firstElementId, hint.secondElementId, ChristmasUiBridge.nextPanelOperationId(),
                        ))
                    }
                }
            }
        }
    }
}

private fun missingIngredient(hint: ChristmasHint, snapshot: GameSnapshot): String? {
    val first = hint.firstElementId
    val second = hint.secondElementId
    return when {
        snapshot.orbs.none { it.elementId == first } -> first
        snapshot.orbs.count { it.elementId == second } < (if (first == second) 2 else 1) -> second
        else -> null
    }
}

private fun recallIngredients(hint: ChristmasHint) {
    // The first spawn on a full bench may evict the other ingredient. Re-read after each spawn.
    repeat(2) {
        val now = ChristmasRuntime.store.snapshot
        if (now.isDemoMode || ChristmasRuntime.hints.nextHint(now) != hint) return
        val missing = missingIngredient(hint, now) ?: return
        ChristmasRuntime.dispatch(GameCommand.SpawnOrb(missing))
    }
}

@Composable
private fun JournalHeaderCard(count: Int) {
    Row(
        Modifier.fillMaxWidth().pineCard().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("合成手记", modifier = Modifier.weight(1f), style = PicoTheme.typography.titleSmall,
            color = ChristmasPalette.Snow)
        ChristmasPill("最近 $count 条", ChristmasPalette.Mint)
    }
}

@Composable
private fun JournalEmptyCard() {
    Box(Modifier.fillMaxWidth().pineCard().padding(10.dp)) {
        Text("试着让冰雪和暖火碰一碰，合成第一杯热可可吧。", style = PicoTheme.typography.bodyMedium,
            color = ChristmasPalette.Frost)
    }
}

@Composable
private fun JournalEntryRow(record: SynthesisRecord) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 34.dp).pineCard().padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ChristmasRecipeRow(record.firstElementId, record.secondElementId, record.resultElementId, Modifier.weight(1f))
        if (record.isFirstDiscovery) ChristmasPill("新发现", ChristmasPalette.Gold)
    }
}

@Composable
private fun RoomManagement(isDemoMode: Boolean) {
    var confirming by remember(isDemoMode) { mutableStateOf(false) }
    RoomCard("房间管理") {
        if (!confirming) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChristmasActionButton("清空桌面工作台", Modifier.weight(1f), enabled = !isDemoMode) {
                    ChristmasRuntime.dispatch(GameCommand.ClearWorkbench)
                }
                ChristmasActionButton("清空房间布置", Modifier.weight(1f), enabled = !isDemoMode) {
                    ChristmasRuntime.dispatch(GameCommand.ClearRoomDecor)
                }
            }
            ChristmasActionButton("重置全部进度", Modifier.fillMaxWidth(), enabled = !isDemoMode, crimson = true) {
                confirming = true
            }
        } else {
            Column(Modifier.fillMaxWidth()
                .background(ChristmasPalette.CrimsonAction.copy(alpha = .48f), RoundedCornerShape(12.dp))
                .padding(7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("图鉴、手记和布置将全部清除，无法撤销。", style = PicoTheme.typography.bodySmall,
                    color = ChristmasPalette.Snow)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChristmasActionButton("取消", Modifier.weight(1f)) { confirming = false }
                    ChristmasActionButton("确认重置", Modifier.weight(1f), enabled = !isDemoMode, crimson = true) {
                        confirming = false
                        ChristmasRuntime.dispatch(GameCommand.ResetProgress)
                    }
                }
            }
        }
    }
}
