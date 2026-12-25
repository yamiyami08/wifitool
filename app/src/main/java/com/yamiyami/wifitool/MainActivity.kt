package com.yamiyami.wifitool

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.yamiyami.wifitool.service.MonitorService
import com.yamiyami.wifitool.ui.MainScreen
import com.yamiyami.wifitool.ui.theme.WifiToolTheme

class MainActivity : ComponentActivity() {

    // 每次回到本软件（比如从系统设置授权回来）就加1，让界面重新检查权限
    private var resumeTick by mutableIntStateOf(0)

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WifiToolTheme {
                MainScreen(resumeTick)
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && !Permissions.hasNotification(this)) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Prefs.isMonitorEnabled(this)) MonitorService.start(this)
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }
}
