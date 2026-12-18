package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.AppAccentColor
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.pulseDataStore: DataStore<Preferences> by preferencesDataStore(name = "pulse_prefs")

enum class PlusPlanType(val label: String) {
    FREE("Free"),
    YEARLY("Pulse Plus Yearly"),
    LIFETIME("Pulse Plus Lifetime")
}

data class PulsePreferencesState(
    val hasAcceptedPrivacy: Boolean = false,
    val isPulsePlus: Boolean = false,
    val planType: PlusPlanType = PlusPlanType.FREE,
    val lastStorageScanTimestampMs: Long = 0L,
    val weeklyStorageFreedBytes: Long = 0L,
    val weeklyDuplicatesRemoved: Int = 0,
    val weeklyAppsStopped: Int = 0,
    val weeklyDataSavedBytes: Long = 0L,
    val billingCycleStartDay: Int = 1,
    val monthlyDataCapGb: Float = 20f,
    val safFolderUri: String? = null,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val accentColor: AppAccentColor = AppAccentColor.TEAL
)

class PulsePreferencesRepository(private val context: Context) {

    private object Keys {
        val HAS_ACCEPTED_PRIVACY = booleanPreferencesKey("has_accepted_privacy")
        val IS_PULSE_PLUS = booleanPreferencesKey("is_pulse_plus")
        val PLAN_TYPE = stringPreferencesKey("plan_type")
        val LAST_STORAGE_SCAN_MS = longPreferencesKey("last_storage_scan_ms")
        val WEEKLY_STORAGE_FREED = longPreferencesKey("weekly_storage_freed")
        val WEEKLY_DUPLICATES_REMOVED = intPreferencesKey("weekly_duplicates_removed")
        val WEEKLY_APPS_STOPPED = intPreferencesKey("weekly_apps_stopped")
        val WEEKLY_DATA_SAVED = longPreferencesKey("weekly_data_saved")
        val BILLING_CYCLE_START_DAY = intPreferencesKey("billing_cycle_start_day")
        val MONTHLY_DATA_CAP_GB = floatPreferencesKey("monthly_data_cap_gb")
        val SAF_FOLDER_URI = stringPreferencesKey("saf_folder_uri")
        val WEEKLY_WINDOW_START_MS = longPreferencesKey("weekly_window_start_ms")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
    }

    val state: Flow<PulsePreferencesState> = context.pulseDataStore.data.map { prefs ->
        val planName = prefs[Keys.PLAN_TYPE] ?: PlusPlanType.FREE.name
        val planType = runCatching { PlusPlanType.valueOf(planName) }.getOrDefault(PlusPlanType.FREE)
        val themeName = prefs[Keys.THEME_MODE] ?: AppThemeMode.DARK.name
        val themeMode = runCatching { AppThemeMode.valueOf(themeName) }.getOrDefault(AppThemeMode.DARK)
        val accentName = prefs[Keys.ACCENT_COLOR] ?: AppAccentColor.TEAL.name
        val accentColor = runCatching { AppAccentColor.valueOf(accentName) }.getOrDefault(AppAccentColor.TEAL)

        PulsePreferencesState(
            hasAcceptedPrivacy = prefs[Keys.HAS_ACCEPTED_PRIVACY] ?: false,
            isPulsePlus = prefs[Keys.IS_PULSE_PLUS] ?: false,
            planType = planType,
            lastStorageScanTimestampMs = prefs[Keys.LAST_STORAGE_SCAN_MS] ?: 0L,
            weeklyStorageFreedBytes = prefs[Keys.WEEKLY_STORAGE_FREED] ?: 0L,
            weeklyDuplicatesRemoved = prefs[Keys.WEEKLY_DUPLICATES_REMOVED] ?: 0,
            weeklyAppsStopped = prefs[Keys.WEEKLY_APPS_STOPPED] ?: 0,
            weeklyDataSavedBytes = prefs[Keys.WEEKLY_DATA_SAVED] ?: 0L,
            billingCycleStartDay = prefs[Keys.BILLING_CYCLE_START_DAY] ?: 1,
            monthlyDataCapGb = prefs[Keys.MONTHLY_DATA_CAP_GB] ?: 20f,
            safFolderUri = prefs[Keys.SAF_FOLDER_URI],
            themeMode = themeMode,
            accentColor = accentColor
        )
    }

    suspend fun acceptPrivacyStatement() {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.HAS_ACCEPTED_PRIVACY] = true
            if (prefs[Keys.WEEKLY_WINDOW_START_MS] == null) {
                prefs[Keys.WEEKLY_WINDOW_START_MS] = System.currentTimeMillis()
            }
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setAccentColor(accent: AppAccentColor) {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.ACCENT_COLOR] = accent.name
        }
    }

    suspend fun setPulsePlusPlan(planType: PlusPlanType) {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.IS_PULSE_PLUS] = planType != PlusPlanType.FREE
            prefs[Keys.PLAN_TYPE] = planType.name
        }
    }

    suspend fun recordStorageScan(timestampMs: Long) {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.LAST_STORAGE_SCAN_MS] = timestampMs
        }
    }

    suspend fun recordDeletedFiles(freedBytes: Long, duplicatesCount: Int) {
        context.pulseDataStore.edit { prefs ->
            val currentFreed = prefs[Keys.WEEKLY_STORAGE_FREED] ?: 0L
            val currentDupes = prefs[Keys.WEEKLY_DUPLICATES_REMOVED] ?: 0
            prefs[Keys.WEEKLY_STORAGE_FREED] = currentFreed + freedBytes
            prefs[Keys.WEEKLY_DUPLICATES_REMOVED] = currentDupes + duplicatesCount
        }
    }

    suspend fun recordStoppedApps(count: Int, estimatedBackgroundDataBytes: Long = 0L) {
        context.pulseDataStore.edit { prefs ->
            val currentApps = prefs[Keys.WEEKLY_APPS_STOPPED] ?: 0
            val currentData = prefs[Keys.WEEKLY_DATA_SAVED] ?: 0L
            prefs[Keys.WEEKLY_APPS_STOPPED] = currentApps + count
            prefs[Keys.WEEKLY_DATA_SAVED] = currentData + estimatedBackgroundDataBytes
        }
    }

    suspend fun updateBillingSettings(startDay: Int, monthlyCapGb: Float) {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.BILLING_CYCLE_START_DAY] = startDay.coerceIn(1, 28)
            prefs[Keys.MONTHLY_DATA_CAP_GB] = monthlyCapGb.coerceIn(1f, 500f)
        }
    }

    suspend fun setSafFolderUri(uriString: String?) {
        context.pulseDataStore.edit { prefs ->
            if (uriString == null) {
                prefs.remove(Keys.SAF_FOLDER_URI)
            } else {
                prefs[Keys.SAF_FOLDER_URI] = uriString
            }
        }
    }

    suspend fun resetWeeklyReportCounters() {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.WEEKLY_STORAGE_FREED] = 0L
            prefs[Keys.WEEKLY_DUPLICATES_REMOVED] = 0
            prefs[Keys.WEEKLY_APPS_STOPPED] = 0
            prefs[Keys.WEEKLY_DATA_SAVED] = 0L
            prefs[Keys.WEEKLY_WINDOW_START_MS] = System.currentTimeMillis()
        }
    }
}
