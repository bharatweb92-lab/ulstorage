package com.teledrive.my.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val logoutBusy by viewModel.logoutBusy.collectAsState()
    val resetBusy by viewModel.resetBusy.collectAsState()
    val cacheSize by viewModel.cacheSizeBytes.collectAsState()
    val message by viewModel.message.collectAsState()

    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var showChannelDialog by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearMessage()
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            viewModel.setBackupFolder(uri.toString())
            Toast.makeText(context, "Backup folder saved", Toast.LENGTH_SHORT).show()
        }
    }

    val backupFolderName = remember(settings.backupFolderUri) {
        if (settings.backupFolderUri.isBlank()) null
        else runCatching {
            DocumentFile.fromTreeUri(context, Uri.parse(settings.backupFolderUri))?.name
        }.getOrNull()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentType = { 0 }
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = 18.dp, bottom = 14.dp)
            )
        }

        // ------------------------------------------------------- account card
        item {
            SettingsCard(title = "Telegram account") {
                InfoRow("Phone", settings.phoneNumber.ifBlank { "—" })
                InfoRow("API ID", settings.apiId.takeIf { it != 0 }?.let { "••••••${it.toString().takeLast(4)}" } ?: "—")
                InfoRow("API hash", settings.apiHash.takeIf { it.isNotBlank() }?.let { "••••••••${it.takeLast(2)}" } ?: "—")
                InfoRow(
                    "Channel",
                    when {
                        settings.channelTitle.isNotBlank() -> settings.channelTitle
                        settings.channelRef.isNotBlank() -> settings.channelRef
                        else -> "My TeleDrive (auto-created)"
                    }
                )
                settings.channelUsername.takeIf { it.isNotBlank() }?.let {
                    InfoRow("Channel username", "@$it")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showChannelDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Change channel") }
                Text(
                    text = "Leave the channel blank on setup to use a private channel named \"My TeleDrive\". You can also paste a channel username/id here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
        }

        // ------------------------------------------------------- auto backup
        item {
            SettingsCard(title = "Auto-backup") {
                SwitchRow(
                    label = "Auto-backup",
                    description = "Upload new files from the selected folder automatically",
                    checked = settings.autoBackupEnabled,
                    onCheckedChange = viewModel::setAutoBackupEnabled
                )
                SwitchRow(
                    label = "WiFi only",
                    description = "Only auto-backup on unmetered (Wi-Fi) networks",
                    checked = settings.wifiOnly,
                    onCheckedChange = viewModel::setWifiOnly
                )
                Spacer(Modifier.height(10.dp))
                InfoRow(
                    "Backup folder",
                    backupFolderName ?: if (settings.backupFolderUri.isBlank()) "No folder selected" else "Folder selected"
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { folderPicker.launch(null) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (settings.backupFolderUri.isBlank()) "Select backup folder" else "Change backup folder")
                }
                if (settings.backupFolderUri.isNotBlank()) {
                    TextButton(
                        onClick = viewModel::clearBackupFolder,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Remove folder") }
                }
                Text(
                    text = "Tip: choose e.g. DCIM/Camera or Download. Already-uploaded files (same name + size) are skipped. Files are checked every 15 minutes and whenever you open the app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
        }

        // ------------------------------------------------------------ storage
        item {
            SettingsCard(title = "Storage") {
                InfoRow("Cache size", formatFileSize(cacheSize))
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = viewModel::clearCache,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Clear cache") }
                Text(
                    text = "Clears temporary upload copies and image cache. Files in Telegram are not affected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
        }

        // ------------------------------------------------------------ session
        item {
            SettingsCard(title = "Session") {
                Button(
                    onClick = { showLogoutConfirm = true },
                    enabled = !logoutBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (logoutBusy) {
                        CircularProgressIndicator(modifier = Modifier.height(18.dp))
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(Icons.Filled.Logout, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Log out")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showResetConfirm = true },
                    enabled = !resetBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (resetBusy) {
                        CircularProgressIndicator(modifier = Modifier.height(18.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Reset credentials", color = MaterialTheme.colorScheme.error)
                }
                Text(
                    text = "Logout keeps your api_id/api_hash for a quick re-login, but deletes the Telegram session. Reset also forgets the credentials and returns to first-run setup.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("Log out?") },
            text = { Text("You will be logged out of Telegram on this phone. Your files stay safely in your private channel.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutConfirm = false
                        viewModel.logout()
                    }
                ) { Text("Log out", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Reset credentials?") },
            text = { Text("This logs you out and forgets the saved api_id, api_hash, phone and channel on this device. Files inside Telegram are NOT deleted.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        viewModel.resetAllCredentials()
                    }
                ) { Text("Reset", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showChannelDialog) {
        var channelText by remember { mutableStateOf(settings.channelRef) }
        AlertDialog(
            onDismissRequest = { showChannelDialog = false },
            title = { Text("Storage channel") },
            text = {
                Column {
                    Text(
                        "Paste a channel username (e.g. @my_backup), a numeric channel id (-100…), or leave empty to use/create \"My TeleDrive\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = channelText,
                        onValueChange = { channelText = it },
                        label = { Text("Channel username or id") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showChannelDialog = false
                        viewModel.updateChannelRef(channelText)
                    }
                ) { Text("Save & reconnect") }
            },
            dismissButton = {
                TextButton(onClick = { showChannelDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 10.dp)
            )
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(130.dp)
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
