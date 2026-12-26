package com.teledrive.my.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.teledrive.my.BuildConfig

/**
 * Encrypted local preferences backed by Android Keystore.
 * Stores API credentials, target channel, auto-backup config, and optional encryption settings.
 */
class AppPreferences(context: Context) {

    private val prefs: SharedPreferences = createEncryptedPrefs(context)

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback in case Keystore gets invalidated on unusual ROMs
            context.getSharedPreferences("${PREFS_NAME}_fallback", Context.MODE_PRIVATE)
        }
    }

    var apiId: Int
        get() {
            val stored = prefs.getInt(KEY_API_ID, 0)
            return if (stored > 0) stored else BuildConfig.TELEGRAM_API_ID
        }
        set(value) = prefs.edit().putInt(KEY_API_ID, value).apply()

    var apiHash: String
        get() {
            val stored = prefs.getString(KEY_API_HASH, null)
            return if (!stored.isNullOrBlank()) stored else BuildConfig.TELEGRAM_API_HASH
        }
        set(value) = prefs.edit().putString(KEY_API_HASH, value.trim()).apply()

    var phoneNumber: String
        get() {
            val stored = prefs.getString(KEY_PHONE, null)
            return if (!stored.isNullOrBlank()) stored else BuildConfig.TELEGRAM_PHONE
        }
        set(value) = prefs.edit().putString(KEY_PHONE, value.trim()).apply()

    /**
     * Optional user-supplied channel username (@name), numeric ID (-100...), or title.
     * When blank, the app auto-finds or auto-creates a private channel named "My TeleDrive".
     */
    var configuredChannel: String
        get() {
            val stored = prefs.getString(KEY_CONFIGURED_CHANNEL, null)
            return if (stored != null) stored else BuildConfig.TELEGRAM_CHANNEL
        }
        set(value) = prefs.edit().putString(KEY_CONFIGURED_CHANNEL, value.trim()).apply()

    var channelId: Long
        get() = prefs.getLong(KEY_CHANNEL_ID, 0L)
        set(value) = prefs.edit().putLong(KEY_CHANNEL_ID, value).apply()

    var channelTitle: String
        get() = prefs.getString(KEY_CHANNEL_TITLE, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_CHANNEL_TITLE, value).apply()

    var isLoggedIn: Boolean
        get() = prefs.getBoolean(KEY_IS_LOGGED_IN, false)
        set(value) = prefs.edit().putBoolean(KEY_IS_LOGGED_IN, value).apply()

    var hasInitialSyncCompleted: Boolean
        get() = prefs.getBoolean(KEY_INITIAL_SYNC_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_INITIAL_SYNC_DONE, value).apply()

    var wifiOnly: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, true)
        set(value) = prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()

    var autoBackupEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_BACKUP_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_BACKUP_ENABLED, value).apply()

    var backupFolderUri: String?
        get() = prefs.getString(KEY_BACKUP_FOLDER_URI, null)
        set(value) = prefs.edit().putString(KEY_BACKUP_FOLDER_URI, value).apply()

    var backupFolderName: String
        get() = prefs.getString(KEY_BACKUP_FOLDER_NAME, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_BACKUP_FOLDER_NAME, value).apply()

    var lastBackupTime: Long
        get() = prefs.getLong(KEY_LAST_BACKUP_TIME, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_BACKUP_TIME, value).apply()

    // V2: optional client-side AES-256-GCM encryption
    var encryptionEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENCRYPTION_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENCRYPTION_ENABLED, value).apply()

    var encryptionPassword: String
        get() = prefs.getString(KEY_ENCRYPTION_PASSWORD, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_ENCRYPTION_PASSWORD, value).apply()

    /** Tracks fingerprints (name|size|lastModified) of files already auto-backed up. */
    fun isFingerprintBackedUp(fingerprint: String): Boolean {
        val set = prefs.getStringSet(KEY_BACKED_UP_FINGERPRINTS, emptySet()) ?: emptySet()
        return set.contains(fingerprint)
    }

    fun markFingerprintBackedUp(fingerprint: String) {
        val current = HashSet(prefs.getStringSet(KEY_BACKED_UP_FINGERPRINTS, emptySet()) ?: emptySet())
        current.add(fingerprint)
        prefs.edit().putStringSet(KEY_BACKED_UP_FINGERPRINTS, current).apply()
    }

    fun hasCredentials(): Boolean = apiId > 0 && apiHash.isNotBlank()

    fun maskedApiId(): String {
        val id = apiId
        if (id <= 0) return "Not set"
        val s = id.toString()
        return if (s.length <= 4) "****" else "${s.take(2)}${"*".repeat(s.length - 4)}${s.takeLast(2)}"
    }

    fun clearSession() {
        prefs.edit()
            .putBoolean(KEY_IS_LOGGED_IN, false)
            .putBoolean(KEY_INITIAL_SYNC_DONE, false)
            .putLong(KEY_CHANNEL_ID, 0L)
            .putString(KEY_CHANNEL_TITLE, "")
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "myteledrive_secure_prefs"
        private const val KEY_API_ID = "api_id"
        private const val KEY_API_HASH = "api_hash"
        private const val KEY_PHONE = "phone_number"
        private const val KEY_CONFIGURED_CHANNEL = "configured_channel"
        private const val KEY_CHANNEL_ID = "channel_id"
        private const val KEY_CHANNEL_TITLE = "channel_title"
        private const val KEY_IS_LOGGED_IN = "is_logged_in"
        private const val KEY_INITIAL_SYNC_DONE = "initial_sync_done"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_AUTO_BACKUP_ENABLED = "auto_backup_enabled"
        private const val KEY_BACKUP_FOLDER_URI = "backup_folder_uri"
        private const val KEY_BACKUP_FOLDER_NAME = "backup_folder_name"
        private const val KEY_LAST_BACKUP_TIME = "last_backup_time"
        private const val KEY_ENCRYPTION_ENABLED = "encryption_enabled"
        private const val KEY_ENCRYPTION_PASSWORD = "encryption_password"
        private const val KEY_BACKED_UP_FINGERPRINTS = "backed_up_fingerprints"
        const val DEFAULT_CHANNEL_NAME = "My TeleDrive"
    }
}
