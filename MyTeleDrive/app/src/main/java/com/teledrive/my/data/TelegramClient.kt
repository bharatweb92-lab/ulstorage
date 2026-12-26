package com.teledrive.my.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import io.github.tdlibandroid.ktx.TdClient
import io.github.tdlibandroid.ktx.TdException
import io.github.tdlibandroid.ktx.updatesOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.Locale

sealed class AuthState {
    data object NeedsCredentials : AuthState()
    data object Initializing : AuthState()
    data object WaitPhoneNumber : AuthState()
    data class WaitCode(val codeInfo: String = "") : AuthState()
    data class WaitPassword(val hint: String = "") : AuthState()
    data class WaitEmailAddress(val message: String = "Enter your email address") : AuthState()
    data class WaitEmailCode(val pattern: String = "") : AuthState()
    data object Ready : AuthState()
    data object LoggingOut : AuthState()
    data object Closed : AuthState()
    data class Error(val message: String) : AuthState()
}

data class UploadedResult(
    val messageId: Long,
    val remoteFileId: String,
    val uploadDateMillis: Long,
    val fileSize: Long
)

data class FloodWaitInfo(
    val secondsRemaining: Long,
    val context: String
)

data class ChannelOption(
    val chatId: Long,
    val title: String,
    val isArchived: Boolean = false
)

/**
 * High-level wrapper around official TDLib (MTProto User API, supports files up to 2GB+).
 * Handles authentication (phone + OTP + 2FA), private channel auto-find/create,
 * history scanning, upload with live progress + FloodWait retry, download, and deletion.
 */
class TelegramClient(
    private val context: Context,
    private val prefs: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var tdClient: TdClient? = null
    private var updatesJob: Job? = null
    private var errorsJob: Job? = null

    private val _authState = MutableStateFlow<AuthState>(
        if (prefs.hasCredentials()) AuthState.Initializing else AuthState.NeedsCredentials
    )
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _connectionLabel = MutableStateFlow("Connecting...")
    val connectionLabel: StateFlow<String> = _connectionLabel.asStateFlow()

    private val _floodWait = MutableStateFlow<FloodWaitInfo?>(null)
    val floodWait: StateFlow<FloodWaitInfo?> = _floodWait.asStateFlow()

    private val _currentUserLabel = MutableStateFlow("")
    val currentUserLabel: StateFlow<String> = _currentUserLabel.asStateFlow()

    private val tdlibDir: String
        get() = File(context.filesDir, "tdlib").apply { mkdirs() }.absolutePath

    @Synchronized
    fun ensureStarted(forceRestart: Boolean = false) {
        if (!prefs.hasCredentials()) {
            _authState.value = AuthState.NeedsCredentials
            return
        }
        if (tdClient != null && !forceRestart) return

        closeInternal()
        _authState.value = AuthState.Initializing

        try {
            System.loadLibrary("tdjni")
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "Failed to load libtdjni.so", e)
            _authState.value = AuthState.Error("Failed to load Telegram native library: ${e.message}")
            return
        }

        val client = TdClient(
            filesDir = tdlibDir,
            verbosityLevel = 1,
            apiId = prefs.apiId,
            apiHash = prefs.apiHash
        )
        tdClient = client

        updatesJob = scope.launch {
            client.updates.collect { update ->
                handleUpdate(update)
            }
        }
        errorsJob = scope.launch {
            client.errors.collect { err ->
                Log.e(TAG, "TDLib async error", err)
                _authState.value = AuthState.Error(err.message ?: "TDLib initialization error")
            }
        }

        client.init()

        // Immediately query current authorization state in case it's already ready
        scope.launch {
            runCatching {
                client.awaitInit()
                val state = client.send(TdApi.GetAuthorizationState())
                handleAuthState(state)
            }.onFailure { err ->
                Log.w(TAG, "Initial auth state check failed", err)
            }
        }
    }

    private fun handleUpdate(update: TdApi.Update) {
        when (update) {
            is TdApi.UpdateAuthorizationState -> handleAuthState(update.authorizationState)
            is TdApi.UpdateConnectionState -> {
                _connectionLabel.value = when (update.state) {
                    is TdApi.ConnectionStateReady -> "Connected"
                    is TdApi.ConnectionStateConnecting -> "Connecting..."
                    is TdApi.ConnectionStateConnectingToProxy -> "Connecting to proxy..."
                    is TdApi.ConnectionStateUpdating -> "Updating..."
                    is TdApi.ConnectionStateWaitingForNetwork -> "Waiting for network"
                    else -> "Offline"
                }
            }
        }
    }

    private fun handleAuthState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                _authState.value = AuthState.Initializing
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                prefs.isLoggedIn = false
                _authState.value = AuthState.WaitPhoneNumber
            }
            is TdApi.AuthorizationStateWaitCode -> {
                val hint = when (state.codeInfo.type) {
                    is TdApi.AuthenticationCodeTypeTelegramMessage -> "Sent via Telegram app"
                    is TdApi.AuthenticationCodeTypeSms -> "Sent via SMS"
                    is TdApi.AuthenticationCodeTypeCall -> "Incoming phone call"
                    else -> "Check your Telegram app or SMS"
                }
                _authState.value = AuthState.WaitCode(hint)
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                _authState.value = AuthState.WaitPassword(state.passwordHint.orEmpty())
            }
            is TdApi.AuthorizationStateWaitEmailAddress -> {
                _authState.value = AuthState.WaitEmailAddress()
            }
            is TdApi.AuthorizationStateWaitEmailCode -> {
                _authState.value = AuthState.WaitEmailCode(
                    state.codeInfo.emailAddressPattern.orEmpty()
                )
            }
            is TdApi.AuthorizationStateReady -> {
                prefs.isLoggedIn = true
                _authState.value = AuthState.Ready
                scope.launch { fetchCurrentUser() }
            }
            is TdApi.AuthorizationStateLoggingOut -> {
                _authState.value = AuthState.LoggingOut
            }
            is TdApi.AuthorizationStateClosing -> Unit
            is TdApi.AuthorizationStateClosed -> {
                _authState.value = AuthState.Closed
                // Restart fresh client if user logged out so login screen works immediately
                if (!prefs.isLoggedIn && prefs.hasCredentials()) {
                    scope.launch {
                        delay(400)
                        ensureStarted(forceRestart = true)
                    }
                }
            }
            else -> Unit
        }
    }

    private suspend fun fetchCurrentUser() {
        runCatching {
            val client = tdClient ?: return
            val me = client.send(TdApi.GetMe())
            val username = me.usernames?.activeUsernames?.firstOrNull()
            val fullName = listOfNotNull(me.firstName, me.lastName)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            _currentUserLabel.value = if (!username.isNullOrBlank()) {
                "$fullName (@$username)"
            } else {
                fullName
            }
        }
    }

    /** Suspend until client is authenticated and ready, or return false on timeout. */
    suspend fun awaitReady(timeoutMs: Long = 30_000L): Boolean {
        if (!prefs.hasCredentials()) return false
        ensureStarted()
        if (_authState.value is AuthState.Ready) return true
        return withTimeoutOrNull(timeoutMs) {
            authState.filter {
                it is AuthState.Ready || it is AuthState.WaitPhoneNumber || it is AuthState.NeedsCredentials || it is AuthState.Error
            }.first()
        } is AuthState.Ready
    }

    // ---- Auth actions ----

    suspend fun sendPhoneNumber(phone: String) = withContext(Dispatchers.IO) {
        val cleaned = phone.trim()
        require(cleaned.isNotEmpty()) { "Enter a valid phone number with country code (e.g. +91...)" }
        prefs.phoneNumber = cleaned
        val client = requireClient()
        executeWithFloodWait("Login") {
            client.send(
                TdApi.SetAuthenticationPhoneNumber(
                    cleaned,
                    TdApi.PhoneNumberAuthenticationSettings()
                )
            )
        }
    }

    suspend fun submitOtpCode(code: String) = withContext(Dispatchers.IO) {
        val cleaned = code.trim()
        require(cleaned.isNotEmpty()) { "Enter the OTP code" }
        val client = requireClient()
        executeWithFloodWait("Verify OTP") {
            client.send(TdApi.CheckAuthenticationCode(cleaned))
        }
    }

    suspend fun submitPassword(password: String) = withContext(Dispatchers.IO) {
        require(password.isNotEmpty()) { "Enter your 2FA password" }
        val client = requireClient()
        executeWithFloodWait("Verify 2FA") {
            client.send(TdApi.CheckAuthenticationPassword(password))
        }
    }

    suspend fun submitEmail(email: String) = withContext(Dispatchers.IO) {
        val client = requireClient()
        executeWithFloodWait("Email") {
            client.send(TdApi.SetAuthenticationEmailAddress(email.trim()))
        }
    }

    suspend fun submitEmailCode(code: String) = withContext(Dispatchers.IO) {
        val client = requireClient()
        executeWithFloodWait("Email code") {
            client.send(TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(code.trim())))
        }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        val client = tdClient
        prefs.clearSession()
        _currentUserLabel.value = ""
        if (client != null) {
            runCatching { client.send(TdApi.LogOut()) }
            delay(500)
        }
        // Clear local TDLib session directory so next login starts clean
        runCatching { File(tdlibDir).deleteRecursively() }
        closeInternal()
        if (prefs.hasCredentials()) {
            ensureStarted(forceRestart = true)
        } else {
            _authState.value = AuthState.NeedsCredentials
        }
    }

    fun updateCredentialsAndRestart(apiId: Int, apiHash: String, phone: String, channel: String) {
        prefs.apiId = apiId
        prefs.apiHash = apiHash.trim()
        if (phone.isNotBlank()) prefs.phoneNumber = phone.trim()
        val oldChannel = prefs.configuredChannel
        prefs.configuredChannel = channel.trim()
        if (oldChannel != channel.trim()) {
            prefs.channelId = 0L
            prefs.channelTitle = ""
            prefs.hasInitialSyncCompleted = false
        }
        ensureStarted(forceRestart = true)
    }

    // ---- Channel resolution ----

    /**
     * Loads all chats from Telegram servers into TDLib's local cache for both
     * Main and Archive lists. Essential on fresh install / re-login so existing
     * private channels like "My TeleDrive" are always found instead of duplicated.
     */
    private suspend fun loadAllChats(client: TdClient) {
        val lists = listOf(TdApi.ChatListMain(), TdApi.ChatListArchive())
        for (chatList in lists) {
            var guard = 0
            while (guard < 20) { // up to 2000 chats per list
                guard++
                try {
                    client.send(TdApi.LoadChats(chatList, 100))
                } catch (e: TdException) {
                    // TDLib returns 404 when all chats in this list have been loaded
                    if (e.code == 404) break
                    if (e.isFloodWait) {
                        val wait = e.floodWaitSeconds.coerceIn(1L, 10L)
                        delay(wait * 1000L)
                        continue
                    }
                    break
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    /**
     * Returns all Telegram channels (Main + Archive) the user can select as storage.
     */
    suspend fun listAvailableChannels(): List<ChannelOption> = withContext(Dispatchers.IO) {
        val client = requireClient()
        loadAllChats(client)

        val seen = HashSet<Long>()
        val result = mutableListOf<ChannelOption>()

        val lists = listOf(
            TdApi.ChatListMain() to false,
            TdApi.ChatListArchive() to true
        )
        for ((chatList, isArchived) in lists) {
            val chats = runCatching { client.send(TdApi.GetChats(chatList, 500)) }.getOrNull() ?: continue
            for (chatId in chats.chatIds) {
                if (!seen.add(chatId)) continue
                val chat = runCatching { client.send(TdApi.GetChat(chatId)) }.getOrNull() ?: continue
                val type = chat.type
                if (type is TdApi.ChatTypeSupergroup && type.isChannel) {
                    result.add(ChannelOption(chatId = chat.id, title = chat.title, isArchived = isArchived))
                }
            }
        }
        result.sortedWith(
            compareByDescending<ChannelOption> { it.title.equals(AppPreferences.DEFAULT_CHANNEL_NAME, ignoreCase = true) }
                .thenBy { it.title.lowercase(Locale.ROOT) }
        )
    }

    /**
     * Resolves the target private Telegram channel:
     * 1. Saved channelId in prefs (if still accessible)
     * 2. User-configured channel ID / @username
     * 3. Loads ALL chats from Telegram server (Main + Archive) and finds existing channel
     *    matching configured title (or "My TeleDrive"). Prevents duplicate creation on reinstall!
     * 4. Only creates a new private channel if none exists anywhere in the account.
     */
    suspend fun ensureStorageChannel(): Pair<Long, String> = withContext(Dispatchers.IO) {
        val client = requireClient()

        // 1. Reuse cached channelId if valid
        val savedId = prefs.channelId
        if (savedId != 0L) {
            val existing = runCatching { client.send(TdApi.GetChat(savedId)) }.getOrNull()
            if (existing != null) {
                prefs.channelTitle = existing.title
                return@withContext existing.id to existing.title
            }
        }

        val target = prefs.configuredChannel.trim()
        val desiredTitle = target.ifBlank { AppPreferences.DEFAULT_CHANNEL_NAME }

        // 2. If user supplied numeric chat ID (e.g. -1001234567890)
        val numericId = target.toLongOrNull()
        if (numericId != null) {
            val chat = runCatching { client.send(TdApi.GetChat(numericId)) }.getOrNull()
                ?: runCatching {
                    val alt = if (numericId > 0) -1000000000000L - numericId else numericId
                    client.send(TdApi.GetChat(alt))
                }.getOrNull()
            if (chat != null) {
                prefs.channelId = chat.id
                prefs.channelTitle = chat.title
                return@withContext chat.id to chat.title
            }
        }

        // 3. If user supplied @username
        if (target.startsWith("@") || (target.isNotBlank() && !target.contains(" ") && target.all { it.isLetterOrDigit() || it == '_' })) {
            val username = target.removePrefix("@")
            val byUsername = runCatching {
                executeWithFloodWait("Find channel") {
                    client.send(TdApi.SearchPublicChat(username))
                }
            }.getOrNull()
            if (byUsername != null) {
                prefs.channelId = byUsername.id
                prefs.channelTitle = byUsername.title
                return@withContext byUsername.id to byUsername.title
            }
        }

        // 4. Load ALL server chats (Main + Archive) so fresh installs ALWAYS find existing channel!
        val allChannels = listAvailableChannels()
        val exactMatches = allChannels.filter { it.title.equals(desiredTitle, ignoreCase = true) }
        if (exactMatches.isNotEmpty()) {
            // If duplicates ever existed, pick the one with the most recent message
            val best = exactMatches.maxByOrNull { option ->
                runCatching { client.send(TdApi.GetChat(option.chatId)).lastMessage?.date ?: 0 }.getOrDefault(0)
            } ?: exactMatches.first()
            prefs.channelId = best.chatId
            prefs.channelTitle = best.title
            return@withContext best.chatId to best.title
        }

        // Also check fallback match if user renamed slightly or left default blank
        if (target.isBlank()) {
            val fallbackMatch = allChannels.firstOrNull {
                it.title.replace(" ", "").equals("MyTeleDrive", ignoreCase = true)
            }
            if (fallbackMatch != null) {
                prefs.channelId = fallbackMatch.chatId
                prefs.channelTitle = fallbackMatch.title
                return@withContext fallbackMatch.chatId to fallbackMatch.title
            }
        }

        // 5. Auto-create a new private channel only when genuinely missing
        val created = executeWithFloodWait("Create channel") {
            client.send(
                TdApi.CreateNewSupergroupChat(
                    /* title = */ desiredTitle,
                    /* isForum = */ false,
                    /* isChannel = */ true,
                    /* description = */ "Personal cloud storage managed by MyTeleDrive",
                    /* location = */ null,
                    /* messageAutoDeleteTime = */ 0,
                    /* forImport = */ false
                )
            )
        }
        prefs.channelId = created.id
        prefs.channelTitle = created.title
        created.id to created.title
    }

    // ---- History scan ----

    /**
     * Scans up to [maxMessages] messages from the storage channel (newest to oldest)
     * and converts every file/media message into a [TeleFile] entry.
     * Opens the chat first so Telegram streams full server history even on a fresh install.
     * Returns pair of (foundFiles, reachedEndOfHistory).
     */
    suspend fun scanChannelHistory(maxMessages: Int = 5000): Pair<List<TeleFile>, Boolean> = withContext(Dispatchers.IO) {
        val client = requireClient()
        val (chatId, _) = ensureStorageChannel()

        runCatching { client.send(TdApi.OpenChat(chatId)) }
        try {
            val found = mutableListOf<TeleFile>()
            val seenIds = HashSet<Long>()
            var fromMessageId = 0L
            var scanned = 0
            var reachedEnd = false

            while (scanned < maxMessages) {
                val batchSize = minOf(100, maxMessages - scanned)
                val messages = executeWithFloodWait("Sync files") {
                    client.send(TdApi.GetChatHistory(chatId, fromMessageId, 0, batchSize, false))
                }
                val list = messages.messages
                if (list.isNullOrEmpty()) {
                    reachedEnd = true
                    break
                }

                for (msg in list) {
                    if (!seenIds.add(msg.id)) continue
                    val parsed = messageToTeleFile(msg)
                    if (parsed != null) {
                        found.add(parsed)
                    }
                }
                scanned += list.size
                val lastId = list.last().id
                if (lastId == fromMessageId) {
                    reachedEnd = true
                    break
                }
                fromMessageId = lastId
            }
            found to reachedEnd
        } finally {
            runCatching { client.send(TdApi.CloseChat(chatId)) }
        }
    }

    private fun messageToTeleFile(msg: TdApi.Message): TeleFile? {
        val dateMillis = msg.date.toLong() * 1000L
        return when (val content = msg.content) {
            is TdApi.MessageDocument -> {
                val doc = content.document
                val size = maxOf(doc.document.expectedSize, doc.document.size)
                val name = doc.fileName.ifBlank { "document_${msg.id}" }
                val folder = FullBackupScanner.parseFolderTag(content.caption?.text)
                TeleFile(
                    messageId = msg.id,
                    fileId = doc.document.remote?.id.orEmpty(),
                    fileName = name,
                    fileSize = size,
                    mimeType = doc.mimeType.ifBlank { FileUtils.guessMimeTypeFromName(name) },
                    uploadDate = dateMillis,
                    localPath = doc.document.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    status = FileStatus.DONE,
                    isEncrypted = CryptoHelper.isEncryptedFileName(name),
                    folderName = folder
                )
            }
            is TdApi.MessagePhoto -> {
                val best = content.photo.sizes.maxByOrNull { it.width * it.height } ?: return null
                val size = maxOf(best.photo.expectedSize, best.photo.size)
                val name = "photo_${msg.id}.jpg"
                val folder = FullBackupScanner.parseFolderTag(content.caption?.text)
                TeleFile(
                    messageId = msg.id,
                    fileId = best.photo.remote?.id.orEmpty(),
                    fileName = name,
                    fileSize = size,
                    mimeType = "image/jpeg",
                    uploadDate = dateMillis,
                    localPath = best.photo.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    status = FileStatus.DONE,
                    folderName = folder
                )
            }
            is TdApi.MessageVideo -> {
                val v = content.video
                val size = maxOf(v.video.expectedSize, v.video.size)
                val name = v.fileName.ifBlank { "video_${msg.id}.mp4" }
                val folder = FullBackupScanner.parseFolderTag(content.caption?.text)
                TeleFile(
                    messageId = msg.id,
                    fileId = v.video.remote?.id.orEmpty(),
                    fileName = name,
                    fileSize = size,
                    mimeType = v.mimeType.ifBlank { "video/mp4" },
                    uploadDate = dateMillis,
                    localPath = v.video.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    status = FileStatus.DONE,
                    folderName = folder
                )
            }
            is TdApi.MessageAudio -> {
                val a = content.audio
                val size = maxOf(a.audio.expectedSize, a.audio.size)
                val name = a.fileName.ifBlank { "${a.title.ifBlank { "audio_${msg.id}" }}.mp3" }
                val folder = FullBackupScanner.parseFolderTag(content.caption?.text)
                TeleFile(
                    messageId = msg.id,
                    fileId = a.audio.remote?.id.orEmpty(),
                    fileName = name,
                    fileSize = size,
                    mimeType = a.mimeType.ifBlank { "audio/mpeg" },
                    uploadDate = dateMillis,
                    localPath = a.audio.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    status = FileStatus.DONE,
                    folderName = folder
                )
            }
            is TdApi.MessageAnimation -> {
                val anim = content.animation
                val size = maxOf(anim.animation.expectedSize, anim.animation.size)
                val name = anim.fileName.ifBlank { "animation_${msg.id}.mp4" }
                TeleFile(
                    messageId = msg.id,
                    fileId = anim.animation.remote?.id.orEmpty(),
                    fileName = name,
                    fileSize = size,
                    mimeType = anim.mimeType.ifBlank { "video/mp4" },
                    uploadDate = dateMillis,
                    localPath = anim.animation.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    status = FileStatus.DONE
                )
            }
            is TdApi.MessageVoiceNote -> {
                val vn = content.voiceNote
                val size = maxOf(vn.voice.expectedSize, vn.voice.size)
                TeleFile(
                    messageId = msg.id,
                    fileId = vn.voice.remote?.id.orEmpty(),
                    fileName = "voice_${msg.id}.ogg",
                    fileSize = size,
                    mimeType = vn.mimeType.ifBlank { "audio/ogg" },
                    uploadDate = dateMillis,
                    localPath = vn.voice.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    status = FileStatus.DONE
                )
            }
            is TdApi.MessageVideoNote -> {
                val vn = content.videoNote
                val size = maxOf(vn.video.expectedSize, vn.video.size)
                TeleFile(
                    messageId = msg.id,
                    fileId = vn.video.remote?.id.orEmpty(),
                    fileName = "video_note_${msg.id}.mp4",
                    fileSize = size,
                    mimeType = "video/mp4",
                    uploadDate = dateMillis,
                    localPath = vn.video.local?.path?.takeIf { it.isNotBlank() && File(it).exists() },
                    status = FileStatus.DONE
                )
            }
            else -> null
        }
    }

    // ---- Upload ----

    /**
     * Uploads [file] as a Document message to the private Telegram channel.
     * Emits real-time progress via [onProgress] (0..100) and automatically waits on FloodWait.
     */
    suspend fun uploadFile(
        file: File,
        caption: String = "",
        onProgress: (uploadedBytes: Long, totalBytes: Long, percent: Int) -> Unit = { _, _, _ -> },
        onFloodWait: (secondsLeft: Long) -> Unit = {}
    ): UploadedResult = withContext(Dispatchers.IO) {
        val client = requireClient()
        val (chatId, _) = ensureStorageChannel()
        val totalBytes = file.length()
        require(totalBytes > 0L) { "Cannot upload empty file: ${file.name}" }
        require(totalBytes <= MAX_UPLOAD_BYTES) {
            "File exceeds Telegram's 2 GB standard limit (${FileUtils.formatSize(totalBytes)})"
        }

        executeWithFloodWait(
            label = "Upload ${file.name}",
            onTick = onFloodWait
        ) {
            // Attach a tiny 320px JPEG thumbnail for images so Gallery loads instantly after reinstall
            val thumbResult = if (!CryptoHelper.isEncryptedFileName(file.name) &&
                FileUtils.categorize(file.name, FileUtils.guessMimeTypeFromName(file.name)) == FileCategory.PHOTO
            ) {
                createImageThumbnail(file)
            } else {
                null
            }
            val inputThumb = thumbResult?.let { (thumbFile, w, h) ->
                TdApi.InputThumbnail(TdApi.InputFileLocal(thumbFile.absolutePath), w, h)
            }

            val content = TdApi.InputMessageDocument(
                TdApi.InputDocument(
                    TdApi.InputFileLocal(file.absolutePath),
                    inputThumb,
                    true // disableContentTypeDetection so original bytes/name are preserved
                ),
                TdApi.FormattedText(caption, emptyArray())
            )
            val sendOptions = TdApi.MessageSendOptions().apply {
                disableNotification = true
            }

            val sendDone = CompletableDeferred<TdApi.Message>()
            val pendingMessage = client.send(
                TdApi.SendMessage(
                    /* chatId = */ chatId,
                    /* topicId = */ null,
                    /* replyTo = */ null,
                    /* options = */ sendOptions,
                    /* replyMarkup = */ null,
                    /* inputMessageContent = */ content
                )
            )
            val tempMsgId = pendingMessage.id
            val trackedFileId = (pendingMessage.content as? TdApi.MessageDocument)?.document?.document?.id ?: -1

            // Listen for progress and send completion/failure simultaneously
            val progressJob = launch {
                client.updatesOf<TdApi.UpdateFile>().collect { update ->
                    val f = update.file
                    if ((trackedFileId > 0 && f.id == trackedFileId) || f.local?.path == file.absolutePath) {
                        val uploaded = f.remote?.uploadedSize ?: 0L
                        val expected = maxOf(totalBytes, f.expectedSize, f.size)
                        val pct = if (expected > 0) ((uploaded * 100L) / expected).toInt().coerceIn(0, 100) else 0
                        onProgress(uploaded, expected, pct)
                    }
                }
            }
            val resultJob = launch {
                client.updates.collect { update ->
                    when (update) {
                        is TdApi.UpdateMessageSendSucceeded -> {
                            if (update.oldMessageId == tempMsgId) {
                                sendDone.complete(update.message)
                            }
                        }
                        is TdApi.UpdateMessageSendFailed -> {
                            if (update.oldMessageId == tempMsgId) {
                                sendDone.completeExceptionally(
                                    TdException(update.error.code, update.error.message)
                                )
                            }
                        }
                    }
                }
            }

            try {
                // Wait up to 3 hours for very large uploads
                val finalMsg = sendDone.await()
                val docFile = (finalMsg.content as? TdApi.MessageDocument)?.document?.document
                val remoteId = docFile?.remote?.id.orEmpty()
                onProgress(totalBytes, totalBytes, 100)
                UploadedResult(
                    messageId = finalMsg.id,
                    remoteFileId = remoteId,
                    uploadDateMillis = finalMsg.date.toLong() * 1000L,
                    fileSize = totalBytes
                )
            } finally {
                progressJob.cancel()
                resultJob.cancel()
                thumbResult?.first?.let { runCatching { it.delete() } }
            }
        }
    }

    /**
     * Generates a tiny JPEG thumbnail (max 320px) for fast Gallery previews on Telegram.
     */
    private fun createImageThumbnail(source: File): Triple<File, Int, Int>? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sample = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / sample > 640) sample *= 2

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = BitmapFactory.decodeFile(source.absolutePath, decodeOpts) ?: return@runCatching null
        val scale = 320f / maxOf(raw.width, raw.height).coerceAtLeast(1)
        val tw = (raw.width * scale).toInt().coerceIn(1, 320)
        val th = (raw.height * scale).toInt().coerceIn(1, 320)
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(raw, tw, th, true) else raw
        val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
        val thumbFile = File(dir, "thumb_${System.currentTimeMillis()}_${source.name.hashCode()}.jpg")
        thumbFile.outputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
        }
        val finalW = scaled.width
        val finalH = scaled.height
        if (scaled !== raw) scaled.recycle()
        raw.recycle()
        Triple(thumbFile, finalW, finalH)
    }.getOrNull()

    /**
     * Downloads the tiny Telegram thumbnail (usually 10-35 KB) for instant Gallery grid previews.
     */
    suspend fun downloadThumbnail(messageId: Long, priority: Int = 20): File? = withContext(Dispatchers.IO) {
        if (messageId <= 0L) return@withContext null
        val client = requireClient()
        val (chatId, _) = ensureStorageChannel()
        val msg = runCatching { client.send(TdApi.GetMessage(chatId, messageId)) }.getOrNull()
            ?: return@withContext null

        val thumbTdFile: TdApi.File? = when (val c = msg.content) {
            is TdApi.MessageDocument -> c.document.thumbnail?.file
            is TdApi.MessagePhoto -> {
                // Pick compact medium thumbnail (~320px) for fast grid load
                val sizes = c.photo.sizes
                sizes.firstOrNull { maxOf(it.width, it.height) in 200..640 }?.photo
                    ?: sizes.minByOrNull { it.width * it.height }?.photo
            }
            is TdApi.MessageVideo -> c.video.thumbnail?.file
            else -> null
        }

        val target = thumbTdFile ?: return@withContext null
        val cached = target.local?.path
        if (target.local?.isDownloadingCompleted == true && !cached.isNullOrBlank() && File(cached).exists()) {
            return@withContext File(cached)
        }

        val fileId = target.id
        val done = CompletableDeferred<File?>()
        val job = launch {
            client.updatesOf<TdApi.UpdateFile>().collect { update ->
                val f = update.file
                if (f.id == fileId && f.local?.isDownloadingCompleted == true && !f.local.path.isNullOrBlank()) {
                    done.complete(File(f.local.path))
                }
            }
        }
        try {
            val started = runCatching {
                client.send(TdApi.DownloadFile(fileId, priority, 0L, 0L, false))
            }.getOrNull() ?: return@withContext null
            if (started.local?.isDownloadingCompleted == true && !started.local.path.isNullOrBlank()) {
                val f = File(started.local.path)
                if (f.exists()) return@withContext f
            }
            withTimeoutOrNull(12_000L) { done.await() }
        } finally {
            job.cancel()
        }
    }

    // ---- Download ----

    /**
     * Downloads a Telegram message's attached file and returns the local TDLib cached File.
     * [priority] ranges 1 (background prefetch) .. 32 (active viewer - highest speed).
     */
    suspend fun downloadFile(
        remoteFileId: String,
        messageId: Long,
        priority: Int = 32,
        onProgress: (downloadedBytes: Long, totalBytes: Long, percent: Int) -> Unit = { _, _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val client = requireClient()
        val (chatId, _) = ensureStorageChannel()

        // Resolve TDLib numeric file.id via message (most reliable) or remoteFileId fallback
        val targetFile: TdApi.File = resolveFileForDownload(client, chatId, messageId, remoteFileId)
        val localPath = targetFile.local?.path
        if (targetFile.local?.isDownloadingCompleted == true && !localPath.isNullOrBlank() && File(localPath).exists()) {
            val existing = File(localPath)
            onProgress(existing.length(), existing.length(), 100)
            return@withContext existing
        }

        val fileId = targetFile.id
        val expectedSize = maxOf(targetFile.expectedSize, targetFile.size)
        val done = CompletableDeferred<File>()

        val trackJob = launch {
            client.updatesOf<TdApi.UpdateFile>().collect { update ->
                val f = update.file
                if (f.id == fileId) {
                    val downloaded = f.local?.downloadedSize ?: 0L
                    val total = maxOf(expectedSize, f.expectedSize, f.size)
                    val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                    onProgress(downloaded, total, pct)
                    if (f.local?.isDownloadingCompleted == true && !f.local.path.isNullOrBlank()) {
                        done.complete(File(f.local.path))
                    }
                }
            }
        }

        try {
            val started = executeWithFloodWait("Download") {
                client.send(TdApi.DownloadFile(fileId, priority.coerceIn(1, 32), 0L, 0L, false))
            }
            if (started.local?.isDownloadingCompleted == true && !started.local.path.isNullOrBlank()) {
                val f = File(started.local.path)
                if (f.exists()) {
                    onProgress(f.length(), f.length(), 100)
                    return@withContext f
                }
            }
            done.await()
        } finally {
            trackJob.cancel()
        }
    }

    private suspend fun resolveFileForDownload(
        client: TdClient,
        chatId: Long,
        messageId: Long,
        remoteFileId: String
    ): TdApi.File {
        if (messageId > 0L) {
            val msg = runCatching { client.send(TdApi.GetMessage(chatId, messageId)) }.getOrNull()
            if (msg != null) {
                extractTdFile(msg.content)?.let { return it }
            }
        }
        if (remoteFileId.isNotBlank()) {
            return client.send(TdApi.GetRemoteFile(remoteFileId, TdApi.FileTypeDocument()))
        }
        throw IllegalStateException("File reference not found in Telegram channel")
    }

    private fun extractTdFile(content: TdApi.MessageContent): TdApi.File? = when (content) {
        is TdApi.MessageDocument -> content.document.document
        is TdApi.MessagePhoto -> content.photo.sizes.maxByOrNull { it.width * it.height }?.photo
        is TdApi.MessageVideo -> content.video.video
        is TdApi.MessageAudio -> content.audio.audio
        is TdApi.MessageAnimation -> content.animation.animation
        is TdApi.MessageVoiceNote -> content.voiceNote.voice
        is TdApi.MessageVideoNote -> content.videoNote.video
        else -> null
    }

    // ---- Delete ----

    suspend fun deleteMessage(messageId: Long) = withContext(Dispatchers.IO) {
        if (messageId <= 0L) return@withContext
        val client = requireClient()
        val (chatId, _) = ensureStorageChannel()
        executeWithFloodWait("Delete file") {
            client.send(TdApi.DeleteMessages(chatId, longArrayOf(messageId), true))
        }
    }

    // ---- FloodWait handler ----

    private suspend fun <T> executeWithFloodWait(
        label: String,
        maxRetries: Int = 3,
        onTick: (secondsLeft: Long) -> Unit = {},
        block: suspend () -> T
    ): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TdException) {
                val waitSec = parseFloodWaitSeconds(e)
                if (waitSec > 0 && attempt < maxRetries) {
                    attempt++
                    for (remaining in waitSec downTo 1) {
                        _floodWait.value = FloodWaitInfo(remaining, label)
                        onTick(remaining)
                        delay(1000)
                    }
                    _floodWait.value = null
                    continue
                }
                throw e
            }
        }
    }

    private fun parseFloodWaitSeconds(e: TdException): Long {
        if (e.isFloodWait) return e.floodWaitSeconds.coerceAtLeast(1L)
        val msg = e.message.uppercase(Locale.ROOT)
        if (msg.contains("RETRY AFTER")) {
            return msg.substringAfter("RETRY AFTER").trim()
                .takeWhile { it.isDigit() }
                .toLongOrNull()
                ?.coerceAtLeast(1L) ?: 0L
        }
        return 0L
    }

    private fun requireClient(): TdClient {
        ensureStarted()
        return tdClient ?: throw IllegalStateException("Telegram client is not initialized")
    }

    private fun closeInternal() {
        updatesJob?.cancel()
        errorsJob?.cancel()
        updatesJob = null
        errorsJob = null
        runCatching { tdClient?.close() }
        tdClient = null
    }

    fun close() {
        closeInternal()
    }

    companion object {
        private const val TAG = "TelegramClient"
        const val MAX_UPLOAD_BYTES = 2L * 1024L * 1024L * 1024L // 2 GB standard Telegram limit
    }
}
