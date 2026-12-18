package com.ai.assistance.operit.ui.hermes

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.ai.assistance.operit.core.application.OperitApplication
import com.ai.assistance.operit.core.hermes.HermesNotifier
import com.ai.assistance.operit.core.hermes.HermesOnboardingStore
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
    private var settings by mutableStateOf(
        HermesSettingsState(apiKey = "", model = "", permission = "STANDARD", mode = "danger-full-access")
    )

    /** 0 欢迎页 · 1 首次引导 · 2 主界面 */
    private var stage by mutableStateOf(0)

    private var foreground by mutableStateOf(false)

    private val askNotification = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        settings = readSettings()

        stage = when {
            HermesOnboardingStore.isDone(this) -> 2
            HermesOnboardingStore.isWelcomeSeen(this) -> 1
            else -> 0
        }

        chat.onTurnEnd = { reason ->
            if (!foreground) HermesNotifier.turnDone(this, reason)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { askNotification.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }

        AppLogger.i(TAG, "Hermes 外壳启动")

        setContent {
            LaunchedEffect(Unit) {
                while (true) {
                    engineAlive = HermesEngine.isRunning()
                    channelReady = HermesSessionClient.isReady()
                    delay(700)
                }
            }

            when {
                stage == 0 -> HermesWelcomeScreen(
                    onStart = {
                        HermesOnboardingStore.markWelcomeSeen(this)
                        stage = 1
                    }
                )

                stage == 1 -> HermesOnboardingScreen(
                    onSetPermission = { HermesSettingsStore.setPermission(this, it) },
                    onSaveKey = { HermesSettingsStore.setKey(this, it) },
                    onFinish = {
                        HermesOnboardingStore.markDone(this)
                        stage = 2
                    }
                )

                showSettings -> HermesSettingsScreen(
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
                    onSaveBaseUrl = { u ->
                        HermesSettingsStore.setBaseUrl(this, u)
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

                else -> HermesMainScreen(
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

    override fun onResume() {
        super.onResume()
        foreground = true
        HermesNotifier.clear(this)
    }

    override fun onPause() {
        foreground = false
        super.onPause()
    }

    private fun readSettings(): HermesSettingsState {
        val v = HermesConfig.load(this)
        return HermesSettingsState(
            apiKey = v.apiKey,
            model = v.model,
            permission = v.androidPermission.ifEmpty { "STANDARD" },
            mode = v.dshMode.ifEmpty { "danger-full-access" },
            baseUrl = v.baseUrl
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
