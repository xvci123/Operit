package com.ai.assistance.operit.ui.hermes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.ai.assistance.operit.core.application.OperitApplication
import com.ai.assistance.operit.core.plugins.node.HermesConfig
import com.ai.assistance.operit.core.plugins.node.HermesEngine
import com.ai.assistance.operit.core.plugins.node.HermesNodeRuntime
import com.ai.assistance.operit.core.plugins.node.HermesSessionClient
import com.ai.assistance.operit.core.plugins.node.HermesSettingsStore
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HermesShellActivity : ComponentActivity() {

    private val chat = HermesChat("hermes-main")

    private var engineAlive by mutableStateOf(false)
    private var channelReady by mutableStateOf(false)
    private var showSettings by mutableStateOf(false)
    private var settings by mutableStateOf(readSettings())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        AppLogger.i(TAG, "Hermes 外壳启动")

        setContent {
            LaunchedEffect(Unit) {
                while (true) {
                    engineAlive = HermesEngine.isRunning()
                    channelReady = HermesSessionClient.isReady()
                    delay(700)
                }
            }

            if (showSettings) {
                HermesSettingsScreen(
                    state = settings,
                    engineAlive = engineAlive,
                    onSaveKey = { k ->
                        HermesSettingsStore.setKey(this, k)
                        settings = readSettings()
                    },
                    onSaveModel = { m ->
                        HermesSettingsStore.setModel(this, m)
                        settings = readSettings()
                    },
                    onSavePermission = { p ->
                        HermesSettingsStore.setPermission(this, p)
                        settings = readSettings()
                    },
                    onSaveMode = { m ->
                        HermesSettingsStore.setMode(this, m)
                        settings = readSettings()
                    },
                    onRestart = { restartEngine() },
                    onBack = { showSettings = false }
                )
            } else {
                HermesMainScreen(
                    chat = chat,
                    engineAlive = engineAlive,
                    channelReady = channelReady,
                    onRestart = { restartEngine() },
                    onOpenSettings = {
                        settings = readSettings()
                        showSettings = true
                    }
                )
            }
        }

        lifecycleScope.launch {
            try {
                withContext(Dispatchers.Default) {
                    (application as OperitApplication).initializeMainApplication()
                }
            } catch (t: Throwable) {
                AppLogger.e(TAG, "基础初始化失败", t)
            }
            HermesNodeRuntime.startAsync(this@HermesShellActivity)
        }
    }

    private fun readSettings(): HermesSettingsState {
        val v = HermesConfig.load(this)
        return HermesSettingsState(
            apiKey = v.apiKey,
            model = v.model,
            permission = v.androidPermission.ifEmpty { "STANDARD" },
            mode = v.dshMode.ifEmpty { "danger-full-access" }
        )
    }

    private fun restartEngine() {
        AppLogger.i(TAG, "手动重启引擎")
        chat.note("正在重启引擎…")
        HermesSessionClient.detach()
        HermesEngine.restart(this)
    }

    companion object {
        private const val TAG = "HermesShell"
    }
}
