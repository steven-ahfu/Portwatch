package com.ahfu.portwatch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import android.os.Bundle
import android.text.Spanned
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.Constraints
import com.ahfu.portwatch.repositories.RestartResult
import com.ahfu.portwatch.viewmodels.DockerListerViewModel
import kotlinx.coroutines.launch
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.ahfu.portwatch.globalvars.GlobalApp
import com.ahfu.portwatch.globalvars.MonitorStore
import com.ahfu.portwatch.workers.StatsMonitorWorker
import java.util.concurrent.TimeUnit
import com.ahfu.portwatch.globalvars.PermaVals.APP_SETTINGS
import com.ahfu.portwatch.globalvars.PermaVals.LOG_SETTINGS
import com.ahfu.portwatch.globalvars.PermaVals.SP_DB
import com.ahfu.portwatch.globalvars.PermaVals.USERS_CREDENTIALS
import com.ahfu.portwatch.models.Credential
import com.ahfu.portwatch.models.CredentialDeserializer
import com.ahfu.portwatch.models.KontainerFilterPref
import com.ahfu.portwatch.models.KontainerSortField
import com.ahfu.portwatch.models.KontainerStateFilter
import com.ahfu.portwatch.models.LogSettings
import com.ahfu.portwatch.models.StackSortField
import com.ahfu.portwatch.models.StackStateFilter
import com.ahfu.portwatch.models.retrofit.AppSettings
import com.google.android.material.snackbar.Snackbar
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import dagger.hilt.android.AndroidEntryPoint
import io.noties.markwon.Markwon
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime

@AndroidEntryPoint
class MainActiviy : AppCompatActivity() {

    private var logoutMsg: String? = null
    fun getLogoutMsg() = logoutMsg
    fun setLogoutMsg(msg: String?) {
        logoutMsg = msg
    }

    private var loginToDockerLister: Boolean = true
    fun getIsLoginToDockerLister() = loginToDockerLister
    fun setIsLoginToDockerLister(msg: Boolean) {
        loginToDockerLister = msg
    }

    /**
     * The app's one snackbar.
     *
     * [snackBckColor] is tinted onto the themed background rather than painted
     * over it with setBackgroundColor: that call replaces the M3 shape drawable
     * with a flat rectangle, which is what made every snackbar in the app a
     * square edge-to-edge bar instead of the inset, rounded, elevated container
     * the Material3Expressive theme already provides. Shape, inset and
     * elevation come from Widget.Portwatch.Snackbar; only the colour, which
     * carries meaning here (running / exited / unhealthy), is set in code.
     */
    fun showGenericSnack(
        context: Context,
        view: View,
        snackbarText: String,
        textColor: Int,
        snackBckColor: Int,
        duration: Int = 3000,
    ) {
        val markwon = Markwon.create(context)
        val mardownFormattedText: Spanned = markwon.toMarkdown(snackbarText)

        val snackbar = Snackbar.make(view, mardownFormattedText, duration)
            .setBackgroundTint(ContextCompat.getColor(context, snackBckColor))
            .setTextColor(ContextCompat.getColor(context, textColor))
            .setActionTextColor(ContextCompat.getColor(context, textColor))

        // Start-aligned per M3; the text was centred back when the bar spanned
        // the full width and had no shape to align to.
        val textView = snackbar.view.findViewById<TextView>(R.id.snackbar_text)
        textView.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        textView.maxLines = 3

        snackbar.show()
    }

    fun setGlobalAppSettings(
        inputKontainerFilter: KontainerFilterPref? = null,
        searchTermVisibility: Boolean? = null,
        sortField: KontainerSortField? = null,
        sortAscending: Boolean? = null,
        stateFilters: List<KontainerStateFilter>? = null,
        monitorIntervalMinutes: Int? = null,
        stackFilters: List<String>? = null,
        alertsOnly: Boolean? = null,
        stateAlertsEnabled: Boolean? = null,
        notifyOnUnexpectedExit: Boolean? = null,
        notifyOnUnhealthy: Boolean? = null,
        notifyOnCleanExit: Boolean? = null,
        cardCharts: Boolean? = null,
        dynamicColor: Boolean? = null,
        stackSortField: StackSortField? = null,
        stackSortAscending: Boolean? = null,
        stackStateFilters: List<StackStateFilter>? = null,
    ) {
        val global = (this.application as GlobalApp)

        val kontainerFilterToSave: KontainerFilterPref =
            inputKontainerFilter ?: global.appSettings!!.kontainerFilter
        val searchTermVisibilityToSave: Boolean =
            searchTermVisibility ?: global.appSettings!!.searchTermVisibility

        val appSettings = AppSettings(
            kontainerFilterToSave,
            searchTermVisibilityToSave,
            sortField = sortField ?: global.appSettings!!.sortField,
            sortAscending = sortAscending ?: global.appSettings!!.sortAscending,
            stateFilters = stateFilters ?: global.appSettings!!.stateFilters,
            monitorIntervalMinutes = monitorIntervalMinutes
                ?: global.appSettings!!.monitorIntervalMinutes,
            stackFilters = stackFilters ?: global.appSettings!!.stackFilters,
            alertsOnly = alertsOnly ?: global.appSettings!!.alertsOnly,
            stateAlertsEnabled = stateAlertsEnabled ?: global.appSettings!!.stateAlertsEnabled,
            notifyOnUnexpectedExit = notifyOnUnexpectedExit
                ?: global.appSettings!!.notifyOnUnexpectedExit,
            notifyOnUnhealthy = notifyOnUnhealthy ?: global.appSettings!!.notifyOnUnhealthy,
            notifyOnCleanExit = notifyOnCleanExit ?: global.appSettings!!.notifyOnCleanExit,
            cardCharts = cardCharts ?: global.appSettings!!.cardCharts,
            dynamicColor = dynamicColor ?: global.appSettings!!.dynamicColor,
            stackSortField = stackSortField ?: global.appSettings!!.stackSortField,
            stackSortAscending = stackSortAscending ?: global.appSettings!!.stackSortAscending,
            stackStateFilters = stackStateFilters ?: global.appSettings!!.stackStateFilters)
        // set app settings to global var
        global.appSettings = appSettings

        // save the app settings to the perma val
        saveAppSettingsToPerma(appSettings)
    }

    fun saveAppSettingsToPerma(appSettings: AppSettings) {
        val sharedPrefs = this.getSharedPreferences(SP_DB, MODE_PRIVATE)
        sharedPrefs?.edit {
            putString(APP_SETTINGS, Gson().toJson(appSettings))
        }
    }

    fun setGlobalLoggingSettings(
        autoRefresh: Boolean,
        timestamp: Boolean,
        linesCount: Int?,
        autoRefreshInterval: Long?,
    ) {
        val global = (this.application as GlobalApp)

        val logLinesCount: Int = linesCount ?: global.logSettings?.let {
            it.linesCount
        } ?: 1000

        val arInterval: Long = autoRefreshInterval ?: global.logSettings?.let {
            it.autoRefreshInterval
        } ?: 6000L

        val logSettings = LogSettings(autoRefresh, timestamp, logLinesCount, arInterval)
        // set logging settings to global var
        global.logSettings = logSettings

        // save the logging settings to the perma val
        saveLoggingSettingsToPerma(logSettings)
    }

    fun saveLoggingSettingsToPerma(
        logSettings: LogSettings,
    ) {
        val sharedPrefs = this.getSharedPreferences(SP_DB, MODE_PRIVATE)
        sharedPrefs?.edit {
            putString(LOG_SETTINGS, Gson().toJson(logSettings))
        }
    }

    fun saveCredentialsPermaData(
        users: Map<String, Credential>,
    ) {
        val creds: List<Credential> = users.map { (_, v) -> v }

        val jsArrayCreds: String = Gson().toJson(creds)

        val sharedPrefs = this.getSharedPreferences(SP_DB, MODE_PRIVATE)
        sharedPrefs?.edit {
            putString(USERS_CREDENTIALS, jsArrayCreds)
        }
    }

    fun setGlobalCredentials(user: Credential, isFromLogin: Boolean = false) {
        val global = (this.application as GlobalApp)

        val currentUser: Credential = if (isFromLogin) {
            // create new user cred
            val lastActivity: Long = ZonedDateTime.now(ZoneOffset.UTC).toInstant().toEpochMilli()
            user.copy(lastActivity = lastActivity)
        } else
            user

        // set this user as current user
        global.currentUser = currentUser

        // add the user to the mutable map (it will be updated or new)
        global.credentials["${currentUser.serverUrl}.${currentUser.username}"] = currentUser

        // save the mutable map to perma
        saveCredentialsPermaData(global.credentials)
    }

    fun deleteUser(credToDel: Credential) {
        val global = (this.application as GlobalApp)

        val keyToDelete = "${credToDel.serverUrl}.${credToDel.username}"

        // remove the credential from the list of saved credentials
        global.credentials.remove(keyToDelete)

        // check to see if the current user is chosen to be deleted and if so set the currentUser to the latest other user that had activity
        if ("${global.currentUser?.serverUrl}.${global.currentUser?.username}" == keyToDelete) {
            global.currentUser = getLatestActivityUser(global.credentials.map { (_, v) -> v })
        }

        // save the mutable map to perma
        saveCredentialsPermaData(global.credentials)
    }

    fun isUserCurrentlyLoggedIn(credToCheck: Credential): Boolean {
        val global = (this.application as GlobalApp)

        val keyToCheck = "${credToCheck.serverUrl}.${credToCheck.username}"
        return "${global.currentUser?.serverUrl}.${global.currentUser?.username}" == keyToCheck
    }

    fun invalidateJwt() {
        val global = (this.application as GlobalApp)

        // validUntil hack to not keep in endless login loop when using Api Key
        val jwtValidUntil = if (global.currentUser!!.isUsingApiKey) -1L else 0L

        // jwt should not be invalidated if user is using Api Key; another hack
        val jwt = if (global.currentUser!!.isUsingApiKey) global.currentUser!!.jwt else null


        // create new cred that has user's JWT to null and validUntil to 0 and updated lastActivity
        val lastActivity: Long = ZonedDateTime.now(ZoneOffset.UTC).toInstant().toEpochMilli()
        val curUser: Credential =
            global.currentUser!!.copy(jwt = jwt,
                jwtValidUntil = jwtValidUntil,
                lastActivity = lastActivity)

        // add that user to globals current cred
        global.currentUser = curUser

        // return that user into the mutable map
        global.credentials["${curUser.serverUrl}.${curUser.username}"] = curUser

        // save the mutable map to perma
        saveCredentialsPermaData(global.credentials)
    }

    fun isJwtValid(): Boolean {
        val global = (this.application as GlobalApp)

        // hack to not keep you in the login loop when using an API Key login
        val jwtIsValid: Boolean? = if (global.currentUser!!.isUsingApiKey)
            global.currentUser?.jwtValidUntil?.let {
                it == 0L
            }
        else global.currentUser?.jwtValidUntil?.let {
            val validUntilInstant: Instant = Instant.ofEpochMilli(it)
            val instantNow = Instant.now()
            instantNow.isBefore(validUntilInstant)
        }


        return jwtIsValid == true
    }

    fun hasJwt(): Boolean {
        val global = (this.application as GlobalApp)
        return global.currentUser?.jwt != null
    }

    fun isUserUsingApiKey(): Boolean {
        val global = (this.application as GlobalApp)
        return global.currentUser?.isUsingApiKey == true
    }

    private fun initializeGlobalVar(): Unit {
        val sharedPrefs = this.getSharedPreferences(SP_DB, AppCompatActivity.MODE_PRIVATE)
        val usersStr: String? = sharedPrefs?.getString(USERS_CREDENTIALS, null)
        val credentials: List<Credential> = if (usersStr != null) {
            val credentialGSon =
                GsonBuilder().registerTypeAdapter(Credential::class.java, CredentialDeserializer())
                    .create()
            credentialGSon.fromJson(usersStr, Array<Credential>::class.java).toList()
        } else listOf()

        val collectionCreds: MutableMap<String, Credential> = credentials.map {
            "${it.serverUrl}.${it.username}" to it
        }.toMap().toMutableMap()

        val logSettingsStr: String? = sharedPrefs?.getString(LOG_SETTINGS, null)
        val logSettings: LogSettings? = if (logSettingsStr != null)
            GsonBuilder().create().fromJson(logSettingsStr, LogSettings::class.java)
        else null

        val appSettingsStr: String? = sharedPrefs?.getString(APP_SETTINGS, null)
        val rawAppSettings: AppSettings = if (appSettingsStr != null)
            GsonBuilder().create().fromJson(appSettingsStr, AppSettings::class.java)
        else AppSettings(KontainerFilterPref.RUNNING, false)

        /** Gson bypasses Kotlin default values, so fields added after v2.3 come back
         * null from legacy persisted JSON — normalize them to their defaults here */
        val appSettings: AppSettings = rawAppSettings.copy(
            sortField = rawAppSettings.sortField ?: KontainerSortField.NAME,
            sortAscending = rawAppSettings.sortAscending ?: true,
            stateFilters = rawAppSettings.stateFilters ?: emptyList(),
            monitorIntervalMinutes = rawAppSettings.monitorIntervalMinutes ?: 15,
            stackFilters = rawAppSettings.stackFilters ?: emptyList(),
            alertsOnly = rawAppSettings.alertsOnly ?: false,
            stateAlertsEnabled = rawAppSettings.stateAlertsEnabled ?: true,
            notifyOnUnexpectedExit = rawAppSettings.notifyOnUnexpectedExit ?: true,
            notifyOnUnhealthy = rawAppSettings.notifyOnUnhealthy ?: true,
            notifyOnCleanExit = rawAppSettings.notifyOnCleanExit ?: false,
            cardCharts = rawAppSettings.cardCharts ?: true,
            dynamicColor = rawAppSettings.dynamicColor ?: true,
            stackSortField = rawAppSettings.stackSortField ?: StackSortField.NAME,
            stackSortAscending = rawAppSettings.stackSortAscending ?: true,
            stackStateFilters = rawAppSettings.stackStateFilters ?: emptyList())

        val lastUsedCred: Credential? = getLatestActivityUser(credentials)

        val global = (this.application as GlobalApp)
        global.credentials = collectionCreds
        global.currentUser = lastUsedCred
        global.logSettings = logSettings
        global.appSettings = appSettings
    }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* best effort */ }

    /** contextual runtime request (API 33+), fired when the user saves their first threshold */
    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * (Re)schedule the periodic metrics and alert monitor.
     *
     * It stays scheduled because utilization history is useful even when every
     * notification is disabled; the worker exits cheaply until a credential has
     * been selected. WorkManager batches this network-constrained work and
     * respects Doze.
     */
    fun syncMonitorWork() {
        val workManager = WorkManager.getInstance(this)
        val intervalMinutes =
            ((this.application as GlobalApp).appSettings?.monitorIntervalMinutes ?: 15)
                .coerceAtLeast(15)
                .toLong()

        val request = PeriodicWorkRequestBuilder<StatsMonitorWorker>(
            intervalMinutes, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build())
            .build()

        workManager.enqueueUniquePeriodicWork(StatsMonitorWorker.UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request)
    }

    private fun getLatestActivityUser(allCredentials: List<Credential>): Credential? {
        val lastActivities: List<Credential> =
            allCredentials.filter { it.lastActivity != null }
        return lastActivities.maxByOrNull { it.lastActivity!! }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val containers = ViewModelProvider(this)[DockerListerViewModel::class.java]
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                containers.restartResults.collect { (name, result) ->
                    val message = getString(when (result.outcome) {
                        RestartResult.Outcome.RESTARTED -> R.string.restart_success
                        RestartResult.Outcome.INSPECT_FAILED -> R.string.restart_inspect_failed
                        RestartResult.Outcome.REJECTED -> R.string.restart_rejected
                        RestartResult.Outcome.STOPPED -> R.string.restart_exited
                        RestartResult.Outcome.UNCONFIRMED -> R.string.restart_unconfirmed
                    }, name)
                    val text = result.httpCode?.let { getString(R.string.restart_http_error, message, it) }
                        ?: message
                    val success = result.outcome == RestartResult.Outcome.RESTARTED
                    Snackbar.make(findViewById(android.R.id.content), text, Snackbar.LENGTH_LONG)
                        .setTextMaxLines(3)
                        .setBackgroundTint(ContextCompat.getColor(this@MainActiviy,
                            if (success) R.color.status_running_container else R.color.status_unhealthy_container))
                        .setTextColor(ContextCompat.getColor(this@MainActiviy,
                            if (success) R.color.status_on_running_container else R.color.status_on_unhealthy_container))
                        .show()
                }
            }
        }

        /** Load saved data from storage to a global var */
        initializeGlobalVar()
        syncMonitorWork()
    }


}
