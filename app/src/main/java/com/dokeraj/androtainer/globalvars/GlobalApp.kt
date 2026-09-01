package com.dokeraj.androtainer.globalvars

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.view.ContextThemeWrapper
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.dokeraj.androtainer.R
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.HarmonizedColors
import com.google.android.material.color.HarmonizedColorsOptions
import com.google.gson.Gson
import com.dokeraj.androtainer.models.Credential
import com.dokeraj.androtainer.models.LogSettings
import com.dokeraj.androtainer.models.retrofit.AppSettings
import com.dokeraj.androtainer.util.NotificationHelper
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class GlobalApp : Application(), Configuration.Provider {
    var credentials: MutableMap<String, Credential> = mutableMapOf()
    var currentUser: Credential? = null
    var logSettings: LogSettings? = null
    var appSettings: AppSettings? = null

    @Inject
    lateinit var hiltWorkerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(hiltWorkerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        applyDynamicColor()
        // Two channels, because "CPU is high" and "your service died" do not
        // deserve the same interruption - and users should be able to silence one
        // without losing the other.
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(
            NotificationHelper.CHANNEL_ID,
            "Resource thresholds",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "When a container goes over its CPU or memory limit"
        })
        manager.createNotificationChannel(NotificationChannel(
            NotificationHelper.CHANNEL_STATE,
            "Container state",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "When a container exits unexpectedly or turns unhealthy"
        })
    }

    /**
     * Material You, plus harmonized status colours.
     *
     * Read straight from prefs rather than [appSettings]: MainActiviy hydrates
     * that in its own onCreate, which runs after this.
     *
     * HarmonizedColors is the part that matters for a monitoring app. Running,
     * unhealthy and exited must stay recognisably green/amber/red under any
     * wallpaper-derived palette, so they are declared as custom colours and
     * nudged toward the active primary rather than being replaced by it.
     */
    private fun applyDynamicColor() {
        val prefs = getSharedPreferences(PermaVals.SP_DB, MODE_PRIVATE)
        val enabled = try {
            val json = prefs.getString(PermaVals.APP_SETTINGS, null)
            if (json == null) true
            else Gson().fromJson(json, AppSettings::class.java)?.dynamicColor ?: true
        } catch (e: Exception) {
            true
        }

        if (enabled) {
            DynamicColors.applyToActivitiesIfAvailable(this)
        }

        // Application's ContextImpl has no theme resource of its own: <application
        // android:theme> seeds activities, not this context, so getTheme() falls back
        // to the system default (Theme.DeviceDefault), which has no colorPrimary and
        // makes HarmonizedColors throw at launch. Wrap in the app theme so the
        // attribute resolves. The ResourcesLoader still lands on the application
        // Resources, so harmonization stays global.
        HarmonizedColors.applyToContextIfAvailable(
            ContextThemeWrapper(this, R.style.Theme_AndroTainer),
            HarmonizedColorsOptions.Builder()
                .setColorResourceIds(intArrayOf(
                    R.color.status_running,
                    R.color.status_unhealthy,
                    R.color.status_exited,
                    R.color.status_created,
                    R.color.status_paused))
                .build())
    }
}
