package com.genesislab.christmas.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.genesislab.christmas.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
