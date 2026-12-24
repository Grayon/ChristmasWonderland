package com.genesislab.christmas.platform

import com.genesislab.christmas.room.requestSpatialPermissionsIfNeeded
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class LaunchActivity : SpatialLaunchActivity() {
    override fun onResume() {
        super.onResume()
        requestSpatialPermissionsIfNeeded(this)
    }
}
