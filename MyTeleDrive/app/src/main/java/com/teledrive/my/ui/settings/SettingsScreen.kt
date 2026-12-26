package com.teledrive.my.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.teledrive.my.data.FileUtils
import com.teledrive.my.ui.theme.TgBackground
import com.teledrive.my.ui.theme.TgDivider
import com.teledrive.my.ui.theme.TgError
import com.teledrive.my.ui.theme.TgPrimary
import com.teledrive.my.ui.theme.TgSuccess
import com.teledrive.my.ui.theme.TgSurface
import com.teledrive.my.ui.theme.TgSurfaceVariant
import com.teledrive.my.ui.theme.TgTextPrimary
import com.teledrive.my.ui.theme.TgTextSecondary
import com.teledrive.my.ui.theme.TgWarning

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLoggedOut: () -> Unit,
    viewModel: SettingsViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val ui by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    // Refresh permission state when returning from Android "All files access" Settings
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    var showLogoutDialog by remember { mutableStateOf(false) }
    var showCredentialsDialog by remember { mutableStateOf(false) }
    var showEncryptionDialog by remember { mutableStateOf(false) }
    var showChannelPicker by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.onBackupFolderSelected(uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        containerColor = TgBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TgSurface,
                    titleContentColor = TgTextPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = TgTextPrimary
                        )
                    }
                },
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Account & Channel Section
            SectionTitle("Telegram Storage")
            SettingsCard {
                SettingsRow(
                    icon = Icons.Rounded.CloudDone,
                    title = "Storage Channel",
                    subtitle = buildString {
                        append(ui.channelTitle)
                        if (ui.channelId != 0L) append(" (ID: ${ui.channelId})")
                        append("\nTap to switch or pick an existing channel")
                        if (ui.userLabel.isNotBlank()) append("\n${ui.userLabel}")
                    },
                    onClick = {
                        showChannelPicker = true
                        viewModel.loadAvailableChannels()
                    }
                )
                HorizontalDivider(color = TgDivider)
                SettingsRow(
                    icon = Icons.Rounded.CloudSync,
                    title = if (ui.isResyncing) "Restoring files..." else "Restore / Re-sync All Files",
                    subtitle = "Scans up to 5,000 messages from your channel",
                    onClick = { viewModel.resyncAllFromTelegram() }
                )
                HorizontalDivider(color = TgDivider)
                SettingsRow(
                    icon = Icons.Rounded.Key,
                    title = "API Credentials",
                    subtitle = "api_id: ${ui.maskedApiId}  •  Tap to edit",
                    onClick = { showCredentialsDialog = true }
                )
            }

            // Full-Phone Backup (v2.0) Section
            SectionTitle("Full-Phone Backup (All Folders)")
            SettingsCard {
                SettingsRow(
                    icon = Icons.Rounded.Security,
                    title = if (ui.hasAllFilesAccess) "All Files Access Granted" else "Grant All Files Access",
                    subtitle = if (ui.hasAllFilesAccess) {
                        "Can scan DCIM, Pictures, Movies, Download, Documents & WhatsApp"
                    } else {
                        "Required to back up every folder on your phone"
                    },
                    iconTint = if (ui.hasAllFilesAccess) TgSuccess else TgWarning,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching {
                                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                context.startActivity(intent)
                            }.onFailure {
                                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                            }
                        }
                    }
                )
                HorizontalDivider(color = TgDivider)
                SettingsSwitchRow(
                    icon = Icons.Rounded.PhoneAndroid,
                    title = "Enable Full-Phone Backup",
                    subtitle = "Last backup: ${ui.lastBackupLabel}",
                    checked = ui.fullBackupEnabled,
                    onCheckedChange = viewModel::setFullBackupEnabled
                )
                if (ui.fullBackupEnabled) {
                    HorizontalDivider(color = TgDivider)
                    SettingsRow(
                        icon = if (ui.fullBackupPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        title = if (ui.fullBackupPaused) "Resume Backup" else "Pause Backup",
                        subtitle = if (ui.fullBackupPaused) "Backup is paused" else "Runs in background when rules match",
                        iconTint = if (ui.fullBackupPaused) TgWarning else TgPrimary,
                        onClick = viewModel::toggleFullBackupPaused
                    )
                }
                HorizontalDivider(color = TgDivider)
                SettingsRow(
                    icon = Icons.Rounded.Search,
                    title = if (ui.isScanningPhone) "Scanning phone folders..." else "Scan Phone & Preview Backup",
                    subtitle = "Shows exact file count, size & folders before uploading",
                    onClick = { if (!ui.isScanningPhone) viewModel.scanPhonePreview() }
                )
                HorizontalDivider(color = TgDivider)
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        text = "Categories to Back Up",
                        style = MaterialTheme.typography.labelMedium,
                        color = TgTextSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CategoryChip("Photos", ui.backupPhotosEnabled) { viewModel.setCategoryEnabled("photos", it) }
                        CategoryChip("Videos", ui.backupVideosEnabled) { viewModel.setCategoryEnabled("videos", it) }
                        CategoryChip("WhatsApp", ui.backupWhatsappEnabled) { viewModel.setCategoryEnabled("whatsapp", it) }
                        CategoryChip("Downloads", ui.backupDownloadsEnabled) { viewModel.setCategoryEnabled("downloads", it) }
                        CategoryChip("Docs/Audio", ui.backupDocsEnabled) { viewModel.setCategoryEnabled("docs", it) }
                        CategoryChip("Other Folders", ui.backupCustomFoldersEnabled) { viewModel.setCategoryEnabled("custom", it) }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Max File Size Cap",
                        style = MaterialTheme.typography.labelMedium,
                        color = TgTextSecondary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0 to "No limit (2 GB)", 500 to "500 MB", 100 to "100 MB", 50 to "50 MB").forEach { (mb, label) ->
                            FilterChip(
                                selected = ui.maxBackupFileSizeMb == mb,
                                onClick = { viewModel.setMaxBackupFileSizeMb(mb) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TgPrimary.copy(alpha = 0.22f),
                                    selectedLabelColor = TgPrimary,
                                    containerColor = TgSurfaceVariant,
                                    labelColor = TgTextSecondary
                                )
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Schedule Interval",
                        style = MaterialTheme.typography.labelMedium,
                        color = TgTextSecondary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(15L to "15 min", 60L to "1 hr", 360L to "6 hr", 1440L to "Daily").forEach { (min, label) ->
                            FilterChip(
                                selected = ui.backupIntervalMinutes == min,
                                onClick = { viewModel.setBackupIntervalMinutes(min) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TgPrimary.copy(alpha = 0.22f),
                                    selectedLabelColor = TgPrimary,
                                    containerColor = TgSurfaceVariant,
                                    labelColor = TgTextSecondary
                                )
                            )
                        }
                    }
                }
                HorizontalDivider(color = TgDivider)
                SettingsSwitchRow(
                    icon = Icons.Rounded.Wifi,
                    title = "WiFi Only",
                    subtitle = "Avoid using mobile data for backup",
                    checked = ui.wifiOnly,
                    onCheckedChange = viewModel::setWifiOnly
                )
                HorizontalDivider(color = TgDivider)
                SettingsSwitchRow(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = "Charging Only",
                    subtitle = "Great for overnight first-time full backups",
                    checked = ui.chargingOnly,
                    onCheckedChange = viewModel::setChargingOnly
                )
            }

            // Single-Folder SAF Auto-Backup Section
            SectionTitle("Single Folder Backup (Optional)")
            SettingsCard {
                SettingsSwitchRow(
                    icon = Icons.Rounded.Sync,
                    title = "Auto-Backup Selected Folder",
                    subtitle = "Watch one folder using SAF picker",
                    checked = ui.autoBackupEnabled,
                    onCheckedChange = viewModel::setAutoBackupEnabled
                )
                HorizontalDivider(color = TgDivider)
                SettingsRow(
                    icon = Icons.Rounded.FolderOpen,
                    title = "Select Backup Folder",
                    subtitle = ui.backupFolderName,
                    onClick = { folderPicker.launch(null) }
                )
                if (ui.backupFolderName != "None selected") {
                    HorizontalDivider(color = TgDivider)
                    SettingsRow(
                        icon = Icons.Rounded.Sync,
                        title = "Backup Now",
                        subtitle = "Scan selected folder immediately",
                        onClick = viewModel::backupNow
                    )
                }
            }

            // Security / V2 Encryption Section
            SectionTitle("Security (V2)")
            SettingsCard {
                SettingsRow(
                    icon = Icons.Rounded.Lock,
                    title = "AES-256-GCM Encryption",
                    subtitle = if (ui.encryptionEnabled) {
                        "ON — New uploads are encrypted as .enc"
                    } else {
                        "OFF — Tap to configure password"
                    },
                    onClick = { showEncryptionDialog = true }
                )
            }

            // Storage & Account Actions
            SectionTitle("App")
            SettingsCard {
                SettingsRow(
                    icon = Icons.Rounded.CleaningServices,
                    title = "Clear Cache",
                    subtitle = "Current cache: ${ui.cacheSizeLabel}",
                    onClick = viewModel::clearCache
                )
                HorizontalDivider(color = TgDivider)
                SettingsRow(
                    icon = Icons.AutoMirrored.Rounded.Logout,
                    title = "Logout",
                    subtitle = "Clears Telegram session on this device",
                    titleColor = TgError,
                    iconTint = TgError,
                    onClick = { showLogoutDialog = true }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Adrive v2.0.0 • Personal use only • No ads, no analytics, no server.",
                style = MaterialTheme.typography.labelSmall,
                color = TgTextSecondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Made by Avinash Kumar",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TgPrimary
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // Dry-run Full-Phone Backup Scan Preview dialog
    ui.scanResult?.let { result ->
        val selectedItems = result.items.filter { it.relativeFolder !in ui.excludedFolders }
        val selectedBytes = selectedItems.sumOf { it.size }
        AlertDialog(
            onDismissRequest = viewModel::clearScanPreview,
            containerColor = TgSurface,
            title = { Text("Backup Preview", color = TgTextPrimary) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (result.items.isEmpty()) {
                            "Everything in your selected categories is already backed up!"
                        } else {
                            "Found ${selectedItems.size} new files (${FileUtils.formatSize(selectedBytes)}) across ${result.folderSummaries.size} folders."
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = TgPrimary
                    )
                    if (result.folderSummaries.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Uncheck any folder to exclude it:",
                            style = MaterialTheme.typography.labelSmall,
                            color = TgTextSecondary
                        )
                        result.folderSummaries.forEach { summary ->
                            val included = summary.folderName !in ui.excludedFolders
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.toggleFolderExcluded(summary.folderName) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = included,
                                    onCheckedChange = { viewModel.toggleFolderExcluded(summary.folderName) }
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = summary.folderName,
                                        color = TgTextPrimary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "${summary.fileCount} files • ${FileUtils.formatSize(summary.totalBytes)}",
                                        color = TgTextSecondary,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (selectedItems.isNotEmpty()) {
                    Button(
                        onClick = viewModel::startFullBackupFromPreview,
                        colors = ButtonDefaults.buttonColors(containerColor = TgPrimary)
                    ) {
                        Text("Start Full Backup")
                    }
                } else {
                    TextButton(onClick = viewModel::clearScanPreview) {
                        Text("Done", color = TgPrimary)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::clearScanPreview) {
                    Text("Cancel", color = TgTextSecondary)
                }
            }
        )
    }

    if (showChannelPicker) {
        AlertDialog(
            onDismissRequest = { showChannelPicker = false },
            containerColor = TgSurface,
            title = { Text("Pick Storage Channel", color = TgTextPrimary) },
            text = {
                when {
                    ui.isLoadingChannels -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                color = TgPrimary,
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.padding(horizontal = 8.dp))
                            Text("Loading your Telegram channels...", color = TgTextSecondary)
                        }
                    }
                    ui.availableChannels.isEmpty() -> {
                        Text(
                            "No channels found yet. Upload a file or tap Refresh to auto-create \"My TeleDrive\".",
                            color = TgTextSecondary
                        )
                    }
                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            ui.availableChannels.forEach { option ->
                                val isCurrent = option.chatId == ui.channelId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showChannelPicker = false
                                            viewModel.selectChannel(option)
                                        }
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = option.title,
                                            color = if (isCurrent) TgPrimary else TgTextPrimary,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                        Text(
                                            text = buildString {
                                                append("ID: ${option.chatId}")
                                                if (option.isArchived) append("  •  Archived")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TgTextSecondary
                                        )
                                    }
                                    if (isCurrent) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected",
                                            tint = TgPrimary
                                        )
                                    }
                                }
                                HorizontalDivider(color = TgDivider)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChannelPicker = false }) {
                    Text("Close", color = TgTextSecondary)
                }
            }
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            containerColor = TgSurface,
            title = { Text("Logout?", color = TgTextPrimary) },
            text = {
                Text(
                    "Your saved Telegram session and local file index on this phone will be cleared. Files inside your Telegram channel stay safe.",
                    color = TgTextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutDialog = false
                    viewModel.logout(onLoggedOut)
                }) {
                    Text("Logout", color = TgError, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text("Cancel", color = TgTextSecondary)
                }
            }
        )
    }

    if (showCredentialsDialog) {
        var apiIdInput by remember { mutableStateOf(ui.apiIdRaw) }
        var apiHashInput by remember { mutableStateOf(ui.apiHashRaw) }
        var channelInput by remember { mutableStateOf(ui.configuredChannel) }

        AlertDialog(
            onDismissRequest = { showCredentialsDialog = false },
            containerColor = TgSurface,
            title = { Text("Edit Telegram API", color = TgTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = apiIdInput,
                        onValueChange = { apiIdInput = it.filter { c -> c.isDigit() } },
                        label = { Text("API ID") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = apiHashInput,
                        onValueChange = { apiHashInput = it },
                        label = { Text("API Hash") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = channelInput,
                        onValueChange = { channelInput = it },
                        label = { Text("Channel (optional)") },
                        placeholder = { Text("My TeleDrive") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showCredentialsDialog = false
                    viewModel.saveCredentials(apiIdInput, apiHashInput, channelInput)
                }) {
                    Text("Save", color = TgPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCredentialsDialog = false }) {
                    Text("Cancel", color = TgTextSecondary)
                }
            }
        )
    }

    if (showEncryptionDialog) {
        var enabled by remember { mutableStateOf(ui.encryptionEnabled) }
        var password by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showEncryptionDialog = false },
            containerColor = TgSurface,
            title = { Text("AES-256-GCM Encryption", color = TgTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Encrypt new uploads", color = TgTextPrimary)
                        Switch(
                            checked = enabled,
                            onCheckedChange = { enabled = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = TgPrimary)
                        )
                    }
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = {
                            Text(if (ui.hasEncryptionPassword) "New password (leave blank to keep)" else "Encryption password")
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    Text(
                        text = "Keep this password safe! Encrypted .enc files cannot be recovered without it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TgTextSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showEncryptionDialog = false
                    viewModel.saveEncryption(enabled, password)
                }) {
                    Text("Save", color = TgPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEncryptionDialog = false }) {
                    Text("Cancel", color = TgTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun CategoryChip(
    label: String,
    selected: Boolean,
    onToggle: (Boolean) -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = { onToggle(!selected) },
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = TgPrimary.copy(alpha = 0.22f),
            selectedLabelColor = TgPrimary,
            containerColor = TgSurfaceVariant,
            labelColor = TgTextSecondary
        )
    )
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = TgPrimary,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = TgSurface)
    ) {
        Column(content = { content() })
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    titleColor: Color = TgTextPrimary,
    iconTint: Color = TgPrimary,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = iconTint)
        Spacer(modifier = Modifier.padding(horizontal = 8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TgTextSecondary)
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = TgPrimary)
        Spacer(modifier = Modifier.padding(horizontal = 8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = TgTextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TgTextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = TgPrimary)
        )
    }
}
