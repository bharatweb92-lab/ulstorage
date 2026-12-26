package com.teledrive.my.ui.login

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.teledrive.my.MyTeleDriveApp
import com.teledrive.my.data.AuthState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val apiIdInput: String = "",
    val apiHashInput: String = "",
    val channelInput: String = "",
    val phoneInput: String = "",
    val otpInput: String = "",
    val passwordInput: String = "",
    val emailInput: String = "",
    val showCredentialsEditor: Boolean = false,
    val isBusy: Boolean = false,
    val error: String? = null
)

class LoginViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyTeleDriveApp
    private val prefs = app.prefs
    private val telegram = app.telegramClient

    val authState: StateFlow<AuthState> = telegram.authState
    val floodWait = telegram.floodWait

    private val _uiState = MutableStateFlow(
        LoginUiState(
            apiIdInput = if (prefs.apiId > 0) prefs.apiId.toString() else "",
            apiHashInput = prefs.apiHash,
            channelInput = prefs.configuredChannel,
            phoneInput = prefs.phoneNumber,
            showCredentialsEditor = !prefs.hasCredentials()
        )
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        if (prefs.hasCredentials()) {
            telegram.ensureStarted()
        }
    }

    fun updateApiId(value: String) = _uiState.update { it.copy(apiIdInput = value.filter { c -> c.isDigit() }, error = null) }
    fun updateApiHash(value: String) = _uiState.update { it.copy(apiHashInput = value, error = null) }
    fun updateChannel(value: String) = _uiState.update { it.copy(channelInput = value, error = null) }
    fun updatePhone(value: String) = _uiState.update { it.copy(phoneInput = value, error = null) }
    fun updateOtp(value: String) = _uiState.update { it.copy(otpInput = value.filter { c -> c.isDigit() }, error = null) }
    fun updatePassword(value: String) = _uiState.update { it.copy(passwordInput = value, error = null) }
    fun updateEmail(value: String) = _uiState.update { it.copy(emailInput = value, error = null) }

    fun toggleCredentialsEditor() {
        _uiState.update { it.copy(showCredentialsEditor = !it.showCredentialsEditor, error = null) }
    }

    fun saveCredentials() {
        val state = _uiState.value
        val id = state.apiIdInput.toIntOrNull() ?: 0
        val hash = state.apiHashInput.trim()
        if (id <= 0 || hash.length < 16) {
            _uiState.update { it.copy(error = "Enter a valid Telegram api_id and api_hash from my.telegram.org") }
            return
        }
        _uiState.update { it.copy(showCredentialsEditor = false, error = null) }
        telegram.updateCredentialsAndRestart(id, hash, state.phoneInput, state.channelInput)
    }

    fun sendPhone() {
        val phone = _uiState.value.phoneInput.trim()
        if (phone.length < 8) {
            _uiState.update { it.copy(error = "Enter phone number with country code (e.g. +919876543210)") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching { telegram.sendPhoneNumber(phone) }
                .onFailure { e -> _uiState.update { it.copy(error = e.message ?: "Failed to send code") } }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun submitOtp() {
        val code = _uiState.value.otpInput.trim()
        if (code.length < 4) {
            _uiState.update { it.copy(error = "Enter the OTP code from Telegram") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching { telegram.submitOtpCode(code) }
                .onFailure { e -> _uiState.update { it.copy(error = e.message ?: "Invalid OTP code") } }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun submitPassword() {
        val pwd = _uiState.value.passwordInput
        if (pwd.isEmpty()) {
            _uiState.update { it.copy(error = "Enter your 2FA password") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching { telegram.submitPassword(pwd) }
                .onFailure { e -> _uiState.update { it.copy(error = e.message ?: "Wrong 2FA password") } }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun submitEmail() {
        val email = _uiState.value.emailInput.trim()
        if (!email.contains("@")) {
            _uiState.update { it.copy(error = "Enter a valid email address") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching { telegram.submitEmail(email) }
                .onFailure { e -> _uiState.update { it.copy(error = e.message ?: "Failed to submit email") } }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun submitEmailCode() {
        val code = _uiState.value.otpInput.trim()
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, error = null) }
            runCatching { telegram.submitEmailCode(code) }
                .onFailure { e -> _uiState.update { it.copy(error = e.message ?: "Invalid email code") } }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun retryConnection() {
        _uiState.update { it.copy(error = null) }
        telegram.ensureStarted(forceRestart = true)
    }
}
