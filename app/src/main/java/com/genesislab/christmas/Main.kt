package com.genesislab.christmas

import androidx.compose.ui.unit.dp
import com.genesislab.christmas.content.HomeStage
import com.genesislab.christmas.content.windows.ChristmasCodexWindow
import com.genesislab.christmas.content.windows.ChristmasRoomWindow
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultStage { PicoTheme { HomeStage() } }
        WindowContainer(
            id = "codex",
            form = Form.Planar,
            defaultSize = WindowContainerSize(360.dp, 430.dp),
            placement = {
                containers.firstOrNull { it.id == "room_panel" && it.tag == "main" }
                    ?.let { Placement.left(it, 36.dp) } ?: Placement.none()
            },
        ) { PicoTheme { ChristmasCodexWindow() } }
        WindowContainer(
            id = "room_panel",
            form = Form.Planar,
            defaultSize = WindowContainerSize(360.dp, 430.dp),
            placement = {
                containers.firstOrNull { it.id == "codex" && it.tag == "main" }
                    ?.let { Placement.right(it, 36.dp) } ?: Placement.none()
            },
        ) { PicoTheme { ChristmasRoomWindow() } }
    }
