package com.teledrive.my.telegram

import android.content.Context
import android.os.Build
import android.util.Log
import com.teledrive.my.data.FileDao
import com.teledrive.my.data.SettingsStore
import com.teledrive.my.data.TeleFile
import com.teledrive.my.data.TeleStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Error reported by TDLib (error code + message, e.g. 429 / "FLOOD_WAIT_17"). */
class TdException(val code: Int, val tdMessage: String) :
    Exception("Telegram error $code: $tdMessage") {

    val isFloodWait: Boolean get() = code == 429 || tdMessage.contains("FLOOD_WAIT")

    val floodWaitSeconds: Int? get() = FLOOD_WAIT_REGEX.find(tdMessage)?.groupValues?.getOrNull(1)?.toIntOrNull()

    companion object {
        private val FLOOD_WAIT_REGEX = Regex("FLOOD_WAIT_(\\d+)")
    }
}

enum class LoginPhase {
    NOT_CONFIGURED,
    INITIALIZING,
    WAIT_PHONE,
    WAIT_CODE,
    WAIT_PASSWORD,
    WAIT_OTHER_DEVICE,
    LOGGING_OUT,
    CLOSED,
    READY,
    ERROR
}

data class LoginState(
    val phase: LoginPhase = LoginPhase.NOT_CONFIGURED,
    val message: String? = null,
    val phoneNumber: String = "",
    val passwordHint: String = "",
    val deviceLink: String = ""
)

/**
 * Single-user Telegram client built on TDLib (org.drinkless.tdlib).
 *
 * Responsibilities:
 *  - one-time phone + OTP + 2FA authorisation, driven by TDLib updates;
 *  - resolving (or auto-creating) the private storage channel
 *    "My TeleDrive";
 *  - scanning channel history into the local Room database;
 *  - uploading documents with progress, downloading files, deleting messages.
 *
 * All network-heavy work is cancellable coroutines; TDLib callbacks arrive on
 * its own thread and are marshalled into StateFlows / Deferreds.
 */
class TdlibClient(
    context: Context,
    private val settings: SettingsStore,
    private val dao: FileDao
) {
    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var client: Client? = null

    @Volatile
    private var tdlibParametersSent = false

    @Volatile
    private var phoneAutoSent = false

    @Volatile
    private var recreateAfterClose = false

    private val _loginState = MutableStateFlow(LoginState())
    val loginState: StateFlow<LoginState> = _loginState.asStateFlow()

    private val _channelChatId = MutableStateFlow(0L)
    val channelChatId: StateFlow<Long> = _channelChatId.asStateFlow()

    private val channelMutex = Mutex()

    /** sendMessage completion, keyed by the (local) message id from the send response. */
    private val pendingSends = ConcurrentHashMap<Long, CompletableDeferred<TdApi.Message>>()

    /** Results that arrived before the awaiting coroutine registered its deferred. */
    private val earlySendResults = ConcurrentHashMap<Long, TdApi.Message>()
    private val earlySendErrors = ConcurrentHashMap<Long, TdException>()

    /** Progress listeners keyed by numeric TDLib file id. */
    private val fileProgressListeners = ConcurrentHashMap<Int, (doneBytes: Long, totalBytes: Long) -> Unit>()

    /** Download completion, keyed by numeric TDLib file id. */
    private val fileDoneDeferreds = ConcurrentHashMap<Int, CompletableDeferred<TdApi.File>>()

    // ------------------------------------------------------------------ setup

    /**
     * Starts the TDLib client if credentials exist. Safe to call repeatedly;
     * the persistent session in the files dir makes re-login unnecessary.
     */
    fun start() {
        if (client != null) return
        val s = settings.current
        if (!s.hasApiCredentials) {
            _loginState.value = LoginState(LoginPhase.NOT_CONFIGURED)
            return
        }
        if (s.channelChatId != 0L) _channelChatId.value = s.channelChatId
        _loginState.value = LoginState(LoginPhase.INITIALIZING, phoneNumber = s.phoneNumber)
        try {
            client = Client.create(updateHandler, null, null)
            // Keep TDLib's own log quiet (it can be very chatty).
            runCatching {
                Client.execute(TdApi.SetLogVerbosityLevel().apply { newVerbosityLevel = 1 })
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to create TDLib client", t)
            _loginState.value = LoginState(
                phase = LoginPhase.ERROR,
                message = "Could not start Telegram engine: ${t.message}",
                phoneNumber = s.phoneNumber
            )
        }
    }

    /** Starts the client if it is not running (e.g. after logout). */
    fun ensureStarted() {
        if (client == null) start()
    }

    /** (Re)starts the client after credentials were saved/changed. */
    fun restartWithCurrentSettings() {
        scope.launch {
            closeInternal(recreate = false)
            tdlibParametersSent = false
            phoneAutoSent = false
            start()
        }
    }

    // ------------------------------------------------------------ TDLib calls

    /** Sends a request and awaits the typed response (exception on TdApi.Error). */
    suspend fun <T : TdApi.Object> sendRequest(request: TdApi.Function<T>): T {
        val c = client ?: throw TdException(-1, "Telegram client is not started. Please log in again.")
        return suspendCancellableCoroutine { cont ->
            c.send(request, Client.ResultHandler { obj ->
                if (!cont.isActive) return@ResultHandler
                if (obj is TdApi.Error) {
                    cont.resumeWithException(TdException(obj.code, obj.message))
                } else {
                    @Suppress("UNCHECKED_CAST")
                    cont.resume(obj as T)
                }
            })
        }
    }

    private fun sendAsync(request: TdApi.Function<*>) {
        try {
            client?.send(request, null)
        } catch (t: Throwable) {
            Log.w(TAG, "sendAsync failed", t)
        }
    }

    private suspend fun closeInternal(recreate: Boolean) {
        recreateAfterClose = recreate
        val c = client ?: return
        runCatching { c.send(TdApi.Close(), null) }
        withTimeoutOrNull(10_000) {
            while (client != null) delay(100)
        }
    }

    // ------------------------------------------------------------- auth flow

    private val updateHandler = Client.ResultHandler { obj ->
        try {
            handleUpdate(obj)
        } catch (t: Throwable) {
            Log.e(TAG, "Update handler failed", t)
        }
    }

    private fun handleUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> onAuthorizationState(obj.authorizationState)
            is TdApi.UpdateMessageSendSucceeded -> {
                val deferred = pendingSends.remove(obj.oldMessageId)
                    ?: pendingSends.remove(obj.message.id)
                if (deferred != null) {
                    deferred.complete(obj.message)
                } else {
                    earlySendResults[obj.oldMessageId] = obj.message
                    earlySendResults[obj.message.id] = obj.message
                }
            }
            is TdApi.UpdateMessageSendFailed -> {
                val error = TdException(obj.error.code, obj.error.message)
                val deferred = pendingSends.remove(obj.oldMessageId)
                    ?: pendingSends.remove(obj.message.id)
                if (deferred != null) {
                    deferred.completeExceptionally(error)
                } else {
                    earlySendErrors[obj.oldMessageId] = error
                    earlySendErrors[obj.message.id] = error
                }
            }
            is TdApi.UpdateFile -> onFileUpdate(obj.file)
            is TdApi.UpdateNewMessage -> {
                // A file posted to our channel from another client (e.g. the PC
                // companion) shows up in the app too.
                val msg = obj.message
                val chatId = _channelChatId.value
                if (chatId != 0L && msg.chatId == chatId) {
                    messageToTeleFile(msg)?.let { teleFile ->
                        scope.launch { runCatching { dao.insert(teleFile) } }
                    }
                }
            }
            else -> Unit
        }
    }

    private fun onFileUpdate(file: TdApi.File) {
        val total = maxOf(file.size, file.expectedSize)
        val doneBytes = when {
            file.remote?.isUploadingCompleted == true -> total
            file.remote?.isUploadingActive == true -> file.remote.uploadedSize
            file.local?.isDownloadingCompleted == true -> total
            file.local?.isDownloadingActive == true -> file.local.downloadedSize
            else -> file.remote?.uploadedSize ?: 0L
        }
        fileProgressListeners[file.id]?.invoke(doneBytes, total)
        if (file.local?.isDownloadingCompleted == true && !file.local?.path.isNullOrBlank()) {
            fileDoneDeferreds.remove(file.id)?.complete(file)
        }
    }

    private fun onAuthorizationState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                _loginState.value = _loginState.value.copy(phase = LoginPhase.INITIALIZING)
                scope.launch { sendTdlibParameters() }
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                val phone = settings.current.phoneNumber
                _loginState.value = LoginState(LoginPhase.WAIT_PHONE, phoneNumber = phone)
                if (phone.isNotBlank() && !phoneAutoSent) {
                    phoneAutoSent = true
                    scope.launch {
                        runCatching {
                            sendRequest(TdApi.SetAuthenticationPhoneNumber().apply {
                                phoneNumber = phone
                                settings = null
                            })
                        }.onFailure { error ->
                            phoneAutoSent = false
                            setAuthError(error, LoginPhase.WAIT_PHONE)
                        }
                    }
                }
            }
            is TdApi.AuthorizationStateWaitCode -> {
                _loginState.value = LoginState(
                    phase = LoginPhase.WAIT_CODE,
                    phoneNumber = state.codeInfo.phoneNumber.ifBlank { settings.current.phoneNumber }
                )
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                _loginState.value = LoginState(
                    phase = LoginPhase.WAIT_PASSWORD,
                    phoneNumber = settings.current.phoneNumber,
                    passwordHint = state.passwordHint
                )
            }
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> {
                _loginState.value = LoginState(
                    phase = LoginPhase.WAIT_OTHER_DEVICE,
                    message = "Confirm this login from your Telegram app (assistant devices) if asked.",
                    deviceLink = state.link
                )
            }
            is TdApi.AuthorizationStateReady -> {
                _loginState.value = LoginState(
                    phase = LoginPhase.READY,
                    phoneNumber = settings.current.phoneNumber
                )
                scope.launch {
                    try {
                        val chatId = ensureChannel()
                        if (settings.current.historyScannedChatId != chatId) {
                            scanHistory()
                        }
                    } catch (t: Throwable) {
                        Log.e(TAG, "Channel setup/history scan failed", t)
                        _loginState.value = _loginState.value.copy(
                            message = "Logged in, but channel setup failed: ${humanError(t)}"
                        )
                    }
                }
            }
            is TdApi.AuthorizationStateLoggingOut -> {
                _loginState.value = LoginState(LoginPhase.LOGGING_OUT)
            }
            is TdApi.AuthorizationStateClosing -> {
                _loginState.value = LoginState(LoginPhase.CLOSED)
            }
            is TdApi.AuthorizationStateClosed -> {
                client = null
                tdlibParametersSent = false
                phoneAutoSent = false
                pendingSends.values.forEach {
                    it.completeExceptionally(TdException(-1, "Telegram client closed"))
                }
                pendingSends.clear()
                _loginState.value = LoginState(LoginPhase.CLOSED)
                if (recreateAfterClose) {
                    recreateAfterClose = false
                    start()
                }
            }
            is TdApi.AuthorizationStateWaitRegistration -> {
                _loginState.value = LoginState(
                    phase = LoginPhase.WAIT_PHONE,
                    message = "This phone number is not registered on Telegram. Register the number in the official Telegram app first, then log in here.",
                    phoneNumber = settings.current.phoneNumber
                )
            }
            else -> {
                Log.d(TAG, "Auth state: ${state.javaClass.simpleName}")
            }
        }
    }

    private suspend fun sendTdlibParameters() {
        if (tdlibParametersSent) return
        tdlibParametersSent = true
        val s = settings.current
        val dbDir = File(appContext.filesDir, "tdlib").apply { mkdirs() }
        val filesDir = File(appContext.filesDir, "tdlib-files").apply { mkdirs() }
        val request = TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = dbDir.absolutePath
            filesDirectory = filesDir.absolutePath
            databaseEncryptionKey = settings.tdlibDatabaseKey()
            useFileDatabase = true
            useChatInfoDatabase = true
            useMessageDatabase = true
            useSecretChats = false
            apiId = s.apiId
            apiHash = s.apiHash
            systemLanguageCode = "en"
            deviceModel = "MyTeleDrive Android"
            systemVersion = Build.VERSION.RELEASE ?: ""
            applicationVersion = "1.0.0"
        }
        try {
            sendRequest(request)
        } catch (t: Throwable) {
            tdlibParametersSent = false
            setAuthError(t, LoginPhase.INITIALIZING)
        }
    }

    /** Step 1 of login: phone number (with country code). */
    fun submitPhoneNumber(phone: String) {
        ensureStarted()
        val normalized = SettingsStore.normalizePhone(phone)
        if (normalized.isBlank()) {
            _loginState.value = _loginState.value.copy(
                phase = LoginPhase.WAIT_PHONE,
                message = "Enter your phone number with country code, e.g. +91 98765 43210."
            )
            return
        }
        settings.savePhoneNumber(normalized)
        phoneAutoSent = true
        scope.launch {
            runCatching {
                sendRequest(TdApi.SetAuthenticationPhoneNumber().apply {
                    phoneNumber = normalized
                    settings = null
                })
            }.onFailure { setAuthError(it, LoginPhase.WAIT_PHONE) }
        }
    }

    fun resendCode() = submitPhoneNumber(settings.current.phoneNumber)

    /** Step 2 of login: one-time code from Telegram. */
    fun submitCode(code: String) {
        ensureStarted()
        val trimmed = code.trim().replace(" ", "")
        if (trimmed.isBlank()) return
        scope.launch {
            runCatching {
                sendRequest(TdApi.CheckAuthenticationCode().apply { this.code = trimmed })
            }.onFailure { setAuthError(it, LoginPhase.WAIT_CODE) }
        }
    }

    /** Step 3 of login: two-step verification password, if enabled. */
    fun submitPassword(password: String) {
        ensureStarted()
        if (password.isEmpty()) return
        scope.launch {
            runCatching {
                sendRequest(TdApi.CheckAuthenticationPassword().apply { this.password = password })
            }.onFailure { setAuthError(it, LoginPhase.WAIT_PASSWORD) }
        }
    }

    private fun setAuthError(error: Throwable, phase: LoginPhase) {
        _loginState.value = _loginState.value.copy(
            phase = phase,
            message = humanError(error)
        )
    }

    /** Converts TDLib errors to messages a human can act on. */
    fun humanError(error: Throwable): String {
        if (error is TdException) {
            val flood = error.floodWaitSeconds
            if (error.isFloodWait && flood != null) {
                return "Telegram is rate-limiting login attempts. Please wait $flood seconds and try again."
            }
            val m = error.tdMessage
            return when {
                m.contains("PHONE_NUMBER_INVALID") -> "That phone number looks invalid. Use international format, e.g. +919876543210."
                m.contains("PHONE_CODE_INVALID") -> "Wrong code. Check the code Telegram sent you and try again."
                m.contains("PHONE_CODE_EXPIRED") -> "The code has expired. Tap \"Resend code\" to get a new one."
                m.contains("PASSWORD_HASH_INVALID") -> "Wrong two-step password. Try again."
                m.contains("API_ID_INVALID") || m.contains("API_HASH_INVALID") || m.contains("APP_ID_HASH_INVALID") ->
                    "api_id / api_hash were rejected by Telegram. Double-check them at my.telegram.org."
                m.contains("FLOOD_WAIT") -> "Telegram is rate-limiting requests ($m). Please wait a bit and retry."
                else -> "$m (error ${error.code})"
            }
        }
        return error.message ?: "Unknown error"
    }

    // ---------------------------------------------------------------- channel

    /**
     * Resolves the storage channel chat id:
     *  1. previously resolved id from settings;
     *  2. numeric id / public username from the user's channel reference;
     *  3. a chat titled like the reference (or "My TeleDrive") in the chat list;
     *  4. a brand-new private channel named "My TeleDrive".
     */
    suspend fun ensureChannel(): Long {
        channelMutex.withLock {
            val known = _channelChatId.value
            if (known != 0L) return known

            val stored = settings.current.channelChatId
            if (stored != 0L) {
                try {
                    val chat = sendRequest(TdApi.GetChat().apply { chatId = stored })
                    settings.saveChannel(chat.id, chat.title, "")
                    _channelChatId.value = chat.id
                    return chat.id
                } catch (t: Throwable) {
                    Log.w(TAG, "Stored channel $stored is unavailable, resolving again", t)
                    settings.clearSession()
                }
            }

            val ref = settings.current.channelRef.trim()

            // Numeric chat id, e.g. -1001234567890
            val numericId = ref.toLongOrNull()
            if (numericId != null && ref.length >= 9) {
                try {
                    val chat = sendRequest(TdApi.GetChat().apply { chatId = numericId })
                    settings.saveChannel(chat.id, chat.title, "")
                    _channelChatId.value = chat.id
                    return chat.id
                } catch (t: Throwable) {
                    Log.w(TAG, "Chat id $numericId not accessible", t)
                }
            }

            // Public username, e.g. @myteledrive_backup
            val username = ref.removePrefix("@")
            if (username.matches(Regex("[a-zA-Z0-9_]{5,32}")) &&
                !username.equals("My TeleDrive", ignoreCase = true)
            ) {
                try {
                    val chat = sendRequest(TdApi.SearchPublicChat().apply { this.username = username })
                    settings.saveChannel(chat.id, chat.title, username)
                    _channelChatId.value = chat.id
                    return chat.id
                } catch (t: Throwable) {
                    Log.w(TAG, "Public chat @$username not found", t)
                }
            }

            // Look for an existing chat with a matching title.
            val titles = listOfNotNull(
                ref.takeIf { it.isNotBlank() && !it.startsWith("-") },
                DEFAULT_CHANNEL_TITLE
            ).distinct()
            findChatByTitle(titles)?.let { chat ->
                settings.saveChannel(chat.id, chat.title, "")
                _channelChatId.value = chat.id
                return chat.id
            }

            // Create a new private channel.
            val created = sendRequest(
                TdApi.CreateNewSupergroupChat().apply {
                    title = DEFAULT_CHANNEL_TITLE
                    isForum = false
                    isChannel = true
                    description = "Personal cloud storage used by the MyTeleDrive Android app."
                    messageAutoDeleteTime = 0
                    forImport = false
                }
            )
            settings.saveChannel(created.id, created.title, "")
            _channelChatId.value = created.id
            return created.id
        }
    }

    private suspend fun findChatByTitle(titles: List<String>): TdApi.Chat? {
        // Load the main chat list first so getChats can see it.
        repeat(20) {
            try {
                sendRequest(TdApi.LoadChats().apply {
                    chatList = TdApi.ChatListMain()
                    limit = 100
                })
            } catch (_: Throwable) {
                return@repeat // 404 = everything loaded
            }
        }
        val chats = try {
            sendRequest(TdApi.GetChats().apply {
                chatList = TdApi.ChatListMain()
                limit = 100
            })
        } catch (t: Throwable) {
            Log.w(TAG, "getChats failed", t)
            return null
        }
        for (id in chats.chatIds) {
            val chat = try {
                sendRequest(TdApi.GetChat().apply { chatId = id })
            } catch (_: Throwable) {
                continue
            }
            if (titles.any { it.equals(chat.title, ignoreCase = true) }) return chat
        }
        return null
    }

    // ---------------------------------------------------------------- history

    /**
     * Scans channel history (newest first, up to [maxMessages]) and mirrors all
     * file messages into Room. Returns how many files were written.
     */
    suspend fun scanHistory(maxMessages: Int = 1000): Int {
        val chatId = ensureChannel()
        val collected = mutableListOf<TeleFile>()
        var fromMessageId = 0L
        while (collected.size < maxMessages) {
            val page = sendRequest(
                TdApi.GetChatHistory().apply {
                    this.chatId = chatId
                    this.fromMessageId = fromMessageId
                    offset = 0
                    limit = 100
                    onlyLocal = false
                }
            )
            val messages = page.messages ?: break
            if (messages.isEmpty()) break
            messages.forEach { msg ->
                messageToTeleFile(msg)?.let { if (collected.size < maxMessages) collected.add(it) }
            }
            val nextFrom = messages.last().id
            if (nextFrom == fromMessageId) break // no progress safeguard
            fromMessageId = nextFrom
            if (messages.size < 100) break
        }
        if (collected.isNotEmpty()) dao.insertAll(collected)
        settings.markHistoryScanned(chatId)
        return collected.size
    }

    // ----------------------------------------------------------------- upload

    /**
     * Uploads a local file as a document to the storage channel.
     * [onProgress] receives (uploadedBytes, totalBytes) from TDLib file updates.
     * Returns the final sent [TdApi.Message].
     */
    suspend fun uploadDocument(
        localPath: String,
        displayName: String,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): TdApi.Message {
        val chatId = ensureChannel()
        val request = TdApi.SendMessage().apply {
            this.chatId = chatId
            topicId = null
            replyTo = null
            options = null
            replyMarkup = null
            inputMessageContent = TdApi.InputMessageDocument().apply {
                document = TdApi.InputDocument().apply {
                    document = TdApi.InputFileLocal().apply { path = localPath }
                    thumbnail = null
                    disableContentTypeDetection = false
                }
                caption = TdApi.FormattedText().apply {
                    text = displayName
                    entities = null
                }
            }
        }
        val sent = sendRequest(request)
        val fileId = fileOf(sent.content)?.id

        val deferred = CompletableDeferred<TdApi.Message>()
        pendingSends[sent.id] = deferred
        earlySendResults.remove(sent.id)?.let { deferred.complete(it); return@let }
        earlySendErrors.remove(sent.id)?.let { deferred.completeExceptionally(it); return@let }
        if (fileId != null) fileProgressListeners[fileId] = onProgress
        return try {
            deferred.await()
        } finally {
            pendingSends.remove(sent.id)
            if (fileId != null) fileProgressListeners.remove(fileId)
            earlySendResults.remove(sent.id)
            earlySendErrors.remove(sent.id)
        }
    }

    // ---------------------------------------------------------------- download

    /**
     * Downloads the file attached to [messageId] using TDLib.
     * Returns the completed TDLib file (its local path is readable).
     */
    suspend fun downloadMessageFile(
        messageId: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): TdApi.File {
        val chatId = ensureChannel()
        val message = sendRequest(TdApi.GetMessage().apply {
            this.chatId = chatId
            this.messageId = messageId
        })
        val file = fileOf(message.content)
            ?: throw TdException(-1, "This message has no downloadable file.")

        if (file.local?.isDownloadingCompleted == true && !file.local?.path.isNullOrBlank()) {
            return file
        }

        val deferred = CompletableDeferred<TdApi.File>()
        fileDoneDeferreds[file.id] = deferred
        fileProgressListeners[file.id] = onProgress
        try {
            val started = sendRequest(
                TdApi.DownloadFile().apply {
                    fileId = file.id
                    priority = 32
                    offset = 0L
                    limit = 0L
                    synchronous = false
                }
            )
            if (started.local?.isDownloadingCompleted == true && !started.local?.path.isNullOrBlank()) {
                return started
            }
            return deferred.await()
        } catch (t: Throwable) {
            sendAsync(TdApi.CancelDownloadFile().apply {
                fileId = file.id
                onlyIfPending = false
            })
            throw t
        } finally {
            fileDoneDeferreds.remove(file.id)
            if (fileProgressListeners[file.id] === onProgress) fileProgressListeners.remove(file.id)
        }
    }

    /** Deletes a message (and its file) from the channel for everyone. */
    suspend fun deleteMessage(messageId: Long) {
        val chatId = ensureChannel()
        sendRequest(
            TdApi.DeleteMessages().apply {
                this.chatId = chatId
                messageIds = longArrayOf(messageId)
                revoke = true
            }
        )
        dao.deleteByMessageId(messageId)
    }

    // ------------------------------------------------------------------ logout

    /** Logs out, wipes the local TDLib database/session and the Room cache. */
    suspend fun logout() {
        runCatching { sendRequest(TdApi.LogOut()) }
        withTimeoutOrNull(15_000) {
            while (_loginState.value.phase != LoginPhase.CLOSED &&
                _loginState.value.phase != LoginPhase.NOT_CONFIGURED
            ) {
                delay(150)
            }
        }
        closeInternal(recreate = false)
        _channelChatId.value = 0L
        // Remove the encrypted TDLib database so the next login starts clean.
        File(appContext.filesDir, "tdlib").deleteRecursively()
        File(appContext.filesDir, "tdlib-files").deleteRecursively()
        settings.clearSession()
        dao.clearAll()
        _loginState.value = LoginState(LoginPhase.CLOSED)
    }

    /** Closes the client (used before changing stored credentials). */
    suspend fun closeForCredentialChange() {
        closeInternal(recreate = false)
        _channelChatId.value = 0L
    }

    fun shutdown() {
        scope.cancel()
    }

    // ----------------------------------------------------------------- mapping

    private fun resolvedSize(file: TdApi.File): Long =
        if (file.size > 0) file.size else file.expectedSize

    /** Extracts the underlying TDLib file from any supported message content. */
    fun fileOf(content: TdApi.MessageContent?): TdApi.File? {
        return when (content) {
            is TdApi.MessageDocument -> content.document?.document
            is TdApi.MessagePhoto -> content.photo?.sizes
                ?.maxByOrNull { it.photo?.size ?: 0L }?.photo
            is TdApi.MessageVideo -> content.video?.video
            is TdApi.MessageAudio -> content.audio?.audio
            is TdApi.MessageAnimation -> content.animation?.animation
            else -> null
        }
    }

    private fun messageToTeleFile(message: TdApi.Message): TeleFile? {
        val dateMs = message.date.toLong() * 1000L
        fun base(file: TdApi.File, name: String, mime: String) = TeleFile(
            messageId = message.id,
            fileId = file.remote?.id ?: "",
            fileName = name,
            fileSize = resolvedSize(file),
            mimeType = mime.ifBlank { "application/octet-stream" },
            uploadDate = if (dateMs > 0) dateMs else System.currentTimeMillis(),
            status = TeleStatus.DONE
        )
        return when (val content = message.content) {
            is TdApi.MessageDocument -> {
                val doc = content.document ?: return null
                val file = doc.document ?: return null
                base(file, doc.fileName.ifBlank { "file_${message.id}" }, doc.mimeType)
            }
            is TdApi.MessagePhoto -> {
                val file = fileOf(content) ?: return null
                base(file, "photo_${message.id}.jpg", "image/jpeg")
            }
            is TdApi.MessageVideo -> {
                val video = content.video ?: return null
                val file = video.video ?: return null
                base(file, video.fileName.ifBlank { "video_${message.id}.mp4" }, video.mimeType)
            }
            is TdApi.MessageAudio -> {
                val audio = content.audio ?: return null
                val file = audio.audio ?: return null
                base(file, audio.fileName.ifBlank { "audio_${message.id}.mp3" }, audio.mimeType)
            }
            is TdApi.MessageAnimation -> {
                val animation = content.animation ?: return null
                val file = animation.animation ?: return null
                base(file, animation.fileName.ifBlank { "animation_${message.id}.gif" }, animation.mimeType)
            }
            else -> null
        }
    }

    companion object {
        private const val TAG = "TdlibClient"
        const val DEFAULT_CHANNEL_TITLE = "My TeleDrive"
    }
}
