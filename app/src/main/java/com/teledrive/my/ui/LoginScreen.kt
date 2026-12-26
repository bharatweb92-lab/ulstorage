package com.teledrive.my.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.teledrive.my.data.TeleSettings
import com.teledrive.my.telegram.LoginPhase
import com.teledrive.my.telegram.LoginState

@Composable
fun LoginScreen(
    settings: TeleSettings,
    loginState: LoginState,
    onSaveCredentials: (apiId: String, apiHash: String, phone: String, channelRef: String) -> Unit,
    onSubmitPhone: (String) -> Unit,
    onSubmitCode: (String) -> Unit,
    onSubmitPassword: (String) -> Unit,
    onResendCode: () -> Unit,
    onRetryConnection: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(84.dp)
        ) {
            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.CloudUpload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "MyTeleDrive",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Your private Telegram channel, as your personal cloud drive.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )

        Spacer(Modifier.height(28.dp))

        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
        ) {
            if (!settings.hasApiCredentials) {
                SetupForm(
                    initialPhone = settings.phoneNumber,
                    onSave = onSaveCredentials
                )
            } else {
                when (loginState.phase) {
                    LoginPhase.WAIT_PHONE, LoginPhase.CLOSED -> {
                        var phone by remember(loginState.phoneNumber) {
                            mutableStateOf(loginState.phoneNumber.ifBlank { settings.phoneNumber })
                        }
                        Text("Log in with your Telegram account", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "We will send a sign-in code to this number in the official Telegram app style (chat/SMS).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Phone number (with country code)") },
                            placeholder = { Text("+91 98765 43210") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { onSubmitPhone(phone) },
                            enabled = phone.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Send code") }
                    }

                    LoginPhase.WAIT_CODE -> {
                        var code by remember { mutableStateOf("") }
                        Text("Enter the sign-in code", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Telegram sent a code ${if (loginState.phoneNumber.isNotBlank()) "to ${loginState.phoneNumber}" else "to your phone"}. It appears in your Telegram chats (or SMS).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it },
                            label = { Text("Code") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { onSubmitCode(code) },
                            enabled = code.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Verify code") }
                        TextButton(onClick = onResendCode, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text("Resend code")
                        }
                    }

                    LoginPhase.WAIT_PASSWORD -> {
                        var password by remember { mutableStateOf("") }
                        Text("Two-step verification", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Your account has a two-step password${if (loginState.passwordHint.isNotBlank()) " (hint: ${loginState.passwordHint})" else ""}. Enter it to finish logging in.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Two-step password") },
                            visualTransformation = PasswordVisualTransformation(),
                            leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { onSubmitPassword(password) },
                            enabled = password.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Unlock") }
                    }

                    LoginPhase.WAIT_OTHER_DEVICE -> {
                        Text("Confirm on another device", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Open Telegram on your phone/other device and confirm this login if prompted. Link: ${loginState.deviceLink}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    LoginPhase.READY -> {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Logged in. Opening your drive…")
                    }

                    else -> {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (loginState.phase == LoginPhase.ERROR) "Connection problem"
                            else "Connecting to Telegram…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (loginState.phase == LoginPhase.ERROR) {
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = onRetryConnection, modifier = Modifier.fillMaxWidth()) {
                                Text("Retry connection")
                            }
                        }
                    }
                }
            }

            loginState.message?.let { msg ->
                if (loginState.phase != LoginPhase.READY) {
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                text = "Your api_id/api_hash stay encrypted on this phone only. Get them at my.telegram.org → API development tools. The app talks directly to Telegram — no server, no ads, no tracking.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SetupForm(
    initialPhone: String,
    onSave: (apiId: String, apiHash: String, phone: String, channelRef: String) -> Unit
) {
    var apiId by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    var phone by remember(initialPhone) { mutableStateOf(initialPhone) }
    var channelRef by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    Text("One-time setup", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(6.dp))
    Text(
        "Enter the Telegram API credentials for YOUR account (from my.telegram.org). You only do this once per phone.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(14.dp))

    OutlinedTextField(
        value = apiId,
        onValueChange = { apiId = it.filter { c -> c.isDigit() } },
        label = { Text("api_id") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = apiHash,
        onValueChange = { apiHash = it },
        label = { Text("api_hash") },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = phone,
        onValueChange = { phone = it },
        label = { Text("Phone number (with country code)") },
        placeholder = { Text("+91 98765 43210") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = channelRef,
        onValueChange = { channelRef = it },
        label = { Text("Private channel username or id (optional)") },
        placeholder = { Text("@my_channel — leave blank to auto-create \"My TeleDrive\"") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    localError?.let {
        Spacer(Modifier.height(10.dp))
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    Spacer(Modifier.height(16.dp))
    Button(
        onClick = {
            val id = apiId.trim().toIntOrNull()
            when {
                id == null || id <= 0 -> localError = "Enter a valid numeric api_id from my.telegram.org."
                apiHash.trim().length < 8 -> localError = "Enter the full api_hash from my.telegram.org."
                phone.isBlank() -> localError = "Enter your phone number with country code."
                else -> {
                    localError = null
                    onSave(apiId, apiHash, phone, channelRef)
                }
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) { Text("Save & continue") }
}
