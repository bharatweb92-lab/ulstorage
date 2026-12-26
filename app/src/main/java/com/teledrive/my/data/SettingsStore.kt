package com.teledrive.my.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.teledrive.my.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom

/** Immutable snapshot of everything persisted by [SettingsStore]. */
data class TeleSettings(
    val apiId: Int = 0,
    val apiHash: String = "",
    val phoneNumber: String = "",
    /** Free-form channel reference entered by the user (username, numeric id or title). */
    val channelRef: String = "",
    /** Resolved TDLib chat id of the storage channel (0 = not resolved yet). */
    val channelChatId: Long = 0L,
    val channelTitle: String = "",
    val channelUsername: String = "",
    /** chatId for which the full history has already been scanned into Room. */
    val historyScannedChatId: Long = 0L,
    /** Persisted SAF tree URI of the auto-backup folder ("" = none selected). */
    val backupFolderUri: String = "",
    val autoBackupEnabled: Boolean = false,
    val wifiOnly: Boolean = true,
    val lastBackupScanAt: Long = 0L
) {
    val hasApiCredentials: Boolean get() = apiId != 0 && apiHash.isNotBlank()
    val hasChannel: Boolean get() = channelChatId != 0L
}

/**
 * Persists Telegram credentials and app settings in encrypted storage
 * (AES256-GCM AndroidX Security, backed by the Android Keystore), falling
 * back to plain private preferences if the keystore is unavailable.
 *
 * Nothing secret is ever compiled into the APK, so the same APK works for
 * every install and credentials can be changed from the Settings screen.
 */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences = createPrefs(context.applicationContext)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<TeleSettings> = _settings.asStateFlow()

    val current: TeleSettings get() = _settings.value

    private fun createPrefs(context: Context): SharedPreferences {
        return try {
            val keyGenSpec = KeyGenParameterSpec.Builder(
                "myteledrive_master_key",
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            val masterKeyAlias = MasterKeys.getOrCreate(keyGenSpec)
            EncryptedSharedPreferences.create(
                "myteledrive_secure_settings",
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (t: Throwable) {
            // Keystore problems (rare, e.g. broken lock screen)must not brick the app.
            context.getSharedPreferences("myteledrive_settings", Context.MODE_PRIVATE)
        }
    }

    private fun read(): TeleSettings {
        // Optional build-time defaults (BuildConfig, fed by CI secrets /
        // git-ignored local.properties). Used only until the user saves their
        // own values or explicitly resets credentials.
        val storedApiId = prefs.getInt(KEY_API_ID, 0)
        val useBuildConfig = storedApiId == 0 &&
            BuildConfig.TELEGRAM_API_ID != 0 &&
            !prefs.getBoolean(KEY_CREDENTIALS_CLEARED, false)
        return TeleSettings(
        apiId = if (useBuildConfig) BuildConfig.TELEGRAM_API_ID else storedApiId,
        apiHash = prefs.getString(KEY_API_HASH, if (useBuildConfig) BuildConfig.TELEGRAM_API_HASH else "") ?: "",
        phoneNumber = prefs.getString(KEY_PHONE, if (useBuildConfig) BuildConfig.TELEGRAM_PHONE else "") ?: "",
        channelRef = prefs.getString(KEY_CHANNEL_REF, if (useBuildConfig) BuildConfig.TELEGRAM_CHANNEL_REF else "") ?: "",
        channelChatId = prefs.getLong(KEY_CHANNEL_ID, 0L),
        channelTitle = prefs.getString(KEY_CHANNEL_TITLE, "") ?: "",
        channelUsername = prefs.getString(KEY_CHANNEL_USERNAME, "") ?: "",
        historyScannedChatId = prefs.getLong(KEY_HISTORY_SCANNED, 0L),
        backupFolderUri = prefs.getString(KEY_BACKUP_URI, "") ?: "",
        autoBackupEnabled = prefs.getBoolean(KEY_AUTO_BACKUP, false),
        wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true),
        lastBackupScanAt = prefs.getLong(KEY_LAST_BACKUP_SCAN, 0L)
        )
    }

    private fun publish() {
        _settings.value = read()
    }

    /** Saved from the first-run setup form (and changeable later in Settings). */
    fun saveApiCredentials(apiId: Int, apiHash: String, phoneNumber: String, channelRef: String) {
        prefs.edit().apply {
            putInt(KEY_API_ID, apiId)
            putString(KEY_API_HASH, apiHash.trim())
            putString(KEY_PHONE, normalizePhone(phoneNumber))
            putString(KEY_CHANNEL_REF, channelRef.trim())
            // Credentials changed -> the previously resolved channel may be wrong.
            remove(KEY_CHANNEL_ID)
            remove(KEY_CHANNEL_TITLE)
            remove(KEY_CHANNEL_USERNAME)
            remove(KEY_HISTORY_SCANNED)
            putBoolean(KEY_CREDENTIALS_CLEARED, false)
        }.apply()
        publish()
    }

    fun savePhoneNumber(phoneNumber: String) {
        prefs.edit().putString(KEY_PHONE, normalizePhone(phoneNumber)).apply()
        publish()
    }

    fun saveChannel(chatId: Long, title: String, username: String) {
        prefs.edit().apply {
            putLong(KEY_CHANNEL_ID, chatId)
            putString(KEY_CHANNEL_TITLE, title)
            putString(KEY_CHANNEL_USERNAME, username)
        }.apply()
        publish()
    }

    fun markHistoryScanned(chatId: Long) {
        prefs.edit().putLong(KEY_HISTORY_SCANNED, chatId).apply()
        publish()
    }

    fun setBackupFolder(uriString: String) {
        prefs.edit().putString(KEY_BACKUP_URI, uriString).apply()
        publish()
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_BACKUP, enabled).apply()
        publish()
    }

    fun setWifiOnly(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, enabled).apply()
        publish()
    }

    fun markBackupScannedAt(timestamp: Long) {
        prefs.edit().putLong(KEY_LAST_BACKUP_SCAN, timestamp).apply()
        publish()
    }

    /** Clears the Telegram session pointers but keeps api credentials for a quick re-login. */
    fun clearSession() {
        prefs.edit().apply {
            remove(KEY_CHANNEL_ID)
            remove(KEY_CHANNEL_TITLE)
            remove(KEY_CHANNEL_USERNAME)
            remove(KEY_HISTORY_SCANNED)
        }.apply()
        publish()
    }

    /** Removes everything, returning the app to the first-run setup form. */
    fun clearAllCredentials() {
        prefs.edit().clear()
            .putBoolean(KEY_CREDENTIALS_CLEARED, true)
            .apply()
        publish()
    }

    /**
     * Random 32-byte key used as the TDLib database encryption key.
     * Generated once and kept in secure storage so the TDLib session/database
     * stays readable across restarts.
     */
    fun tdlibDatabaseKey(): ByteArray {
        val existing = prefs.getString(KEY_TDLIB_DB_KEY, null)
        if (!existing.isNullOrBlank()) {
            try {
                return Base64.decode(existing, Base64.NO_WRAP)
            } catch (_: IllegalArgumentException) {
                // fall through and regenerate
            }
        }
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString(KEY_TDLIB_DB_KEY, Base64.encodeToString(key, Base64.NO_WRAP))
            .apply()
        return key
    }

    companion object {
        private const val KEY_API_ID = "api_id"
        private const val KEY_API_HASH = "api_hash"
        private const val KEY_PHONE = "phone_number"
        private const val KEY_CHANNEL_REF = "channel_ref"
        private const val KEY_CHANNEL_ID = "channel_chat_id"
        private const val KEY_CHANNEL_TITLE = "channel_title"
        private const val KEY_CHANNEL_USERNAME = "channel_username"
        private const val KEY_HISTORY_SCANNED = "history_scanned_chat_id"
        private const val KEY_BACKUP_URI = "backup_folder_uri"
        private const val KEY_AUTO_BACKUP = "auto_backup_enabled"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_LAST_BACKUP_SCAN = "last_backup_scan_at"
        private const val KEY_TDLIB_DB_KEY = "tdlib_db_key"
        private const val KEY_CREDENTIALS_CLEARED = "credentials_cleared"

        /** Normalises to "+<country><number>" form required by TDLib. */
        fun normalizePhone(raw: String): String {
            val digits = raw.trim().replace(Regex("[^0-9+]"), "")
            return digits
        }
    }
}
