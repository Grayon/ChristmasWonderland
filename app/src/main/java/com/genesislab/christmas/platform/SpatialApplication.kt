package com.genesislab.christmas.platform

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.genesislab.christmas.mainApp
import com.genesislab.christmas.room.requestSpatialPermissionsIfNeeded
import com.pico.spatial.ui.foundation.dsl.launch
import java.lang.ref.WeakReference

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                activeActivity = WeakReference(activity)
                requestSpatialPermissionsIfNeeded(activity)
            }

            override fun onActivityStarted(activity: Activity) {
                activeActivity = WeakReference(activity)
            }

            override fun onActivityResumed(activity: Activity) {
                activeActivity = WeakReference(activity)
                requestSpatialPermissionsIfNeeded(activity)
            }

            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) {
                if (activeActivity?.get() === activity) activeActivity = null
            }
        })
        launch(::mainApp)
    }

    companion object {
        @Volatile
        private var activeActivity: WeakReference<Activity>? = null

        fun currentActivity(): Activity? = activeActivity?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
    }
}
