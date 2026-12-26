package com.teledrive.my.ui.login

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.teledrive.my.data.AuthState
import com.teledrive.my.ui.theme.TgBackground
import com.teledrive.my.ui.theme.TgError
import com.teledrive.my.ui.theme.TgPrimary
import com.teledrive.my.ui.theme.TgSurface
import com.teledrive.my.ui.theme.TgTextPrimary
import com.teledrive.my.ui.theme.TgTextSecondary
import com.teledrive.my.ui.theme.TgWarning

@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    viewModel: LoginViewModel = viewModel()
) {
    val authState by viewModel.authState.collectAsState()
    val ui by viewModel.uiState.collectAsState()
    val floodWait by viewModel.floodWait.collectAsState()
    var showPassword by remember { mutableStateOf(false) }

    LaunchedEffect(authState) {
        if (authState is AuthState.Ready) {
            onLoggedIn()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TgBackground)
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(TgPrimary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudUpload,
                    contentDescription = "MyTeleDrive",
                    tint = TgPrimary,
                    modifier = Modifier.size(44.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "MyTeleDrive",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = TgTextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Your private Telegram channel, as a personal cloud drive.",
                style = MaterialTheme.typography.bodyMedium,
                color = TgTextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(28.dp))

            // FloodWait banner
            floodWait?.let { fw ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    colors = CardDefaults.cardColors(containerColor = TgWarning.copy(alpha = 0.15f))
                ) {
                    Text(
                        text = "Telegram rate limit (${fw.context}). Retrying in ${fw.secondsRemaining}s...",
                        color = TgWarning,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // API Credentials Card (shown automatically if missing or toggled)
            AnimatedVisibility(visible = ui.showCredentialsEditor || authState is AuthState.NeedsCredentials) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = TgSurface)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "Telegram API Credentials",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TgTextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "From my.telegram.org • Saved encrypted on this device only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TgTextSecondary
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedTextField(
                            value = ui.apiIdInput,
                            onValueChange = viewModel::updateApiId,
                            label = { Text("API ID") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = ui.apiHashInput,
                            onValueChange = viewModel::updateApiHash,
                            label = { Text("API Hash") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = ui.channelInput,
                            onValueChange = viewModel::updateChannel,
                            label = { Text("Channel (optional)") },
                            placeholder = { Text("Leave blank for \"My TeleDrive\"") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = viewModel::saveCredentials,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = TgPrimary),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Save & Connect")
                        }
                    }
                }
            }

            // Main Auth Step Card
            if (!ui.showCredentialsEditor && authState !is AuthState.NeedsCredentials) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = TgSurface)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        when (val state = authState) {
                            is AuthState.Initializing, is AuthState.LoggingOut, is AuthState.Closed -> {
                                CircularProgressIndicator(color = TgPrimary)
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = if (state is AuthState.LoggingOut) "Logging out..." else "Connecting to Telegram...",
                                    color = TgTextSecondary
                                )
                            }

                            is AuthState.Error -> {
                                Text(
                                    text = state.message,
                                    color = TgError,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Button(
                                    onClick = viewModel::retryConnection,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = TgPrimary),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Retry")
                                }
                            }

                            is AuthState.WaitPhoneNumber -> {
                                Text(
                                    text = "Sign in with Telegram",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TgTextPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Enter your phone number with country code.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TgTextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                OutlinedTextField(
                                    value = ui.phoneInput,
                                    onValueChange = viewModel::updatePhone,
                                    label = { Text("Phone number") },
                                    placeholder = { Text("+91 9876543210") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = viewModel::sendPhone,
                                    enabled = !ui.isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TgPrimary),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (ui.isBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = TgTextPrimary)
                                    } else {
                                        Text("Send OTP Code")
                                    }
                                }
                            }

                            is AuthState.WaitCode -> {
                                Text(
                                    text = "Enter Verification Code",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TgTextPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = state.codeInfo.ifBlank { "Check your Telegram app or SMS." },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TgTextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                OutlinedTextField(
                                    value = ui.otpInput,
                                    onValueChange = viewModel::updateOtp,
                                    label = { Text("OTP Code") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = viewModel::submitOtp,
                                    enabled = !ui.isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TgPrimary),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (ui.isBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = TgTextPrimary)
                                    } else {
                                        Text("Verify OTP")
                                    }
                                }
                            }

                            is AuthState.WaitPassword -> {
                                Text(
                                    text = "Two-Step Verification",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TgTextPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (state.hint.isNotBlank()) "Hint: ${state.hint}" else "Enter your Telegram 2FA cloud password.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TgTextSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                OutlinedTextField(
                                    value = ui.passwordInput,
                                    onValueChange = viewModel::updatePassword,
                                    label = { Text("2FA Password") },
                                    singleLine = true,
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showPassword = !showPassword }) {
                                            Icon(
                                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = "Toggle password"
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = viewModel::submitPassword,
                                    enabled = !ui.isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = TgPrimary),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    if (ui.isBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = TgTextPrimary)
                                    } else {
                                        Text("Unlock & Sign In")
                                    }
                                }
                            }

                            is AuthState.WaitEmailAddress -> {
                                Text(
                                    text = "Email Required",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TgTextPrimary
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = ui.emailInput,
                                    onValueChange = viewModel::updateEmail,
                                    label = { Text("Email address") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = viewModel::submitEmail,
                                    enabled = !ui.isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = TgPrimary),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Continue")
                                }
                            }

                            is AuthState.WaitEmailCode -> {
                                Text(
                                    text = "Verify Email Code",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TgTextPrimary
                                )
                                if (state.pattern.isNotBlank()) {
                                    Text(text = state.pattern, color = TgTextSecondary, style = MaterialTheme.typography.bodySmall)
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = ui.otpInput,
                                    onValueChange = viewModel::updateOtp,
                                    label = { Text("Code") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = viewModel::submitEmailCode,
                                    enabled = !ui.isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = TgPrimary),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Verify")
                                }
                            }

                            is AuthState.Ready -> {
                                CircularProgressIndicator(color = TgPrimary)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text("Opening your Drive...", color = TgTextSecondary)
                            }

                            AuthState.NeedsCredentials -> Unit
                        }

                        ui.error?.let { err ->
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = err,
                                color = TgError,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            if (authState !is AuthState.NeedsCredentials) {
                Spacer(modifier = Modifier.height(14.dp))
                if (ui.showCredentialsEditor) {
                    OutlinedButton(onClick = viewModel::toggleCredentialsEditor) {
                        Text("Cancel")
                    }
                } else {
                    TextButton(onClick = viewModel::toggleCredentialsEditor) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Edit API Credentials / Channel")
                    }
                }
            }
        }
    }
}
