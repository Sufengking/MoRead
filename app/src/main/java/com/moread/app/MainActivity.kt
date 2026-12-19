package com.moread.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.moread.app.ui.navigation.MoReadNavGraph
import com.moread.app.ui.theme.MoReadTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val container get() = (application as MoReadApplication).container
    private val volumePageEvent = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    private val pendingOpenBookId = mutableStateOf<Long?>(null)
    private var isReaderActive: Boolean = false
    private var volumeTurnEnabled: Boolean = true

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 用户拒绝通知权限仍可正常朗读 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Android 13+ 提前轻柔申请通知权限以便展示后台朗读控制栏
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        lifecycleScope.launch {
            container.preferences.settingsFlow.collect { prefs ->
                volumeTurnEnabled = prefs.volumeKeyPageTurn
            }
        }

        handleIncomingViewIntent(intent)

        setContent {
            val settings by container.preferences.settingsFlow.collectAsState(
                initial = com.moread.app.core.model.ReaderSettings()
            )
            MoReadTheme(darkTheme = settings.themePreset.isDark) {
                MoReadNavGraph(
                    container = container,
                    volumePageEvent = volumePageEvent,
                    pendingOpenBookId = pendingOpenBookId.value,
                    onConsumePendingBook = { pendingOpenBookId.value = null },
                    onReaderActiveChanged = { active -> isReaderActive = active }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingViewIntent(intent)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isReaderActive && volumeTurnEnabled && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    volumePageEvent.tryEmit(1)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    volumePageEvent.tryEmit(-1)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleIncomingViewIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri: Uri = intent.data ?: return
        lifecycleScope.launch {
            val mime = intent.type ?: contentResolver.getType(uri)
            val result = container.libraryRepository.importBook(uri, mime)
            result.onSuccess { book ->
                pendingOpenBookId.value = book.id
            }
        }
    }
}
