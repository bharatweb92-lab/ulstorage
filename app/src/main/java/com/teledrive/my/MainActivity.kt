package com.teledrive.my

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.teledrive.my.telegram.LoginPhase
import com.teledrive.my.ui.HomeScreen
import com.teledrive.my.ui.HomeViewModel
import com.teledrive.my.ui.LoginScreen
import com.teledrive.my.ui.LoginViewModel
import com.teledrive.my.ui.MyTeleDriveTheme
import com.teledrive.my.ui.SettingsScreen
import com.teledrive.my.ui.SettingsViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MyTeleDriveTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppRoot()
                }
            }
        }
    }
}

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as MyTeleDriveApp }

    val loginViewModel = remember(app) { LoginViewModel(app) }
    val homeViewModel = remember(app) { HomeViewModel(app) }
    val settingsViewModel = remember(app) { SettingsViewModel(app) }

    val settings by loginViewModel.settings.collectAsState()
    val loginState by loginViewModel.loginState.collectAsState()
    val isReady = loginState.phase == LoginPhase.READY

    // Ask for the notification permission once (Android 13+).
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* granted or not, uploads still work; notifications just stay silent */ }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Scan the auto-backup folder when the app comes to the foreground ready state.
    LaunchedEffect(isReady) {
        if (isReady) homeViewModel.scanBackupOnOpen()
    }

    if (!isReady) {
        LoginScreen(
            settings = settings,
            loginState = loginState,
            onSaveCredentials = loginViewModel::saveCredentials,
            onSubmitPhone = loginViewModel::submitPhone,
            onSubmitCode = loginViewModel::submitCode,
            onSubmitPassword = loginViewModel::submitPassword,
            onResendCode = loginViewModel::resendCode,
            onRetryConnection = loginViewModel::retryConnection,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        )
        return
    }

    var tab by rememberSaveable { mutableStateOf(0) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Filled.Folder, contentDescription = "Files") },
                    label = { Text("Files") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (tab) {
                0 -> HomeScreen(viewModel = homeViewModel)
                else -> SettingsScreen(viewModel = settingsViewModel)
            }
        }
    }
}
