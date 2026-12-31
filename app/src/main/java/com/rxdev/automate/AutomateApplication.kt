package com.rxdev.automate

import android.app.Application
import com.rxdev.automate.darker.DarkerDimmerController
import com.rxdev.automate.darker.DarkerPreferences
import com.rxdev.automate.update.UpdateManager

class AutomateApplication : Application() {
    lateinit var darkerPreferences: DarkerPreferences
        private set

    lateinit var darkerController: DarkerDimmerController
        private set

    lateinit var updateManager: UpdateManager
        private set

    override fun onCreate() {
        super.onCreate()
        darkerPreferences = DarkerPreferences(this)
        darkerController = DarkerDimmerController(this, darkerPreferences)
        updateManager = UpdateManager(this)

        // Restore Darker overlay or schedule alarms safely on process startup.
        darkerController.applyCurrentState()
    }
}
