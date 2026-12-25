package com.yamiyami.wifitool.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yamiyami.wifitool.Permissions
import com.yamiyami.wifitool.Prefs
import com.yamiyami.wifitool.data.Recorder
import com.yamiyami.wifitool.data.Repo
import com.yamiyami.wifitool.overlay.ShizukuBridge
import com.yamiyami.wifitool.service.MonitorService
import com.yamiyami.wifitool.util.Format
import kotlinx.coroutines.delay

@Composable
fun FloatScreen(resumeTick: Int) {
    val ctx = LocalContext.current
    val overlay = remember(resumeTick) { Permissions.hasOverlay(ctx) }
    var mode by remember { mutableIntStateOf(Prefs.getSpeedMode(ctx)) }
    var floatOn by remember(resumeTick) {
        mutableStateOf(Prefs.isFloatEnabled(ctx) && Permissions.hasOverlay(ctx))
    }
    var hidden by remember { mutableStateOf(Prefs.isFloatHidden(ctx)) }
    var sz by remember { mutableIntStateOf(ShizukuBridge.status()) }
    // 停留在本页时，每 2 秒检查一次 Shizuku 状态和“是否被收成小竖条”
    LaunchedEffect(Unit) {
        while (true) {
            sz = ShizukuBridge.status()
            hidden = Prefs.isFloatHidden(ctx)
            delay(2000)
        }
    }
    PageScaffold("悬浮窗") {
        if (!overlay) {
            PermissionBanner(
                "需要“显示在其他应用上层”权限才能显示悬浮窗。",
                "去授权"
            ) { Permissions.openOverlay(ctx) }
        }
        IosCard {
            Row(
                Modifier.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "显示悬浮窗",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "顶部显示总上传/下载网速，下面 3 行是当前网速最快的软件，每秒刷新",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = floatOn, onCheckedChange = { want ->
                    if (want && !Permissions.hasOverlay(ctx)) {
                        Toast.makeText(ctx, "请先授权“显示在其他应用上层”", Toast.LENGTH_SHORT).show()
                        Permissions.openOverlay(ctx)
                    } else {
                        floatOn = want
                        Prefs.setFloatEnabled(ctx, want)
                        if (want) {
                            Prefs.setFloatHidden(ctx, false)
                            hidden = false
                            // 悬浮窗依赖后台服务，所以顺便确保服务是开着的
                            Prefs.setMonitorEnabled(ctx, true)
                        }
                        MonitorService.applyFloat(ctx)
                    }
                })
            }
            if (floatOn && hidden) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))
                Text(
                    "悬浮窗现在收成了屏幕左边的小竖条，点竖条也可以恢复。",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = {
                    Prefs.setFloatHidden(ctx, false)
                    hidden = false
                    MonitorService.applyFloat(ctx)
                }, shape = RoundedCornerShape(10.dp)) { Text("恢复显示") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))
            Text(
                "用法：按住悬浮窗可以拖动；拖到屏幕最左边再向上一划，会收成贴左边的小竖条；点小竖条恢复。",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                Prefs.setFloatPos(ctx, -1, -1)
                Prefs.setFloatHidden(ctx, false)
                hidden = false
                MonitorService.applyFloat(ctx)
                // 位置只在创建窗口时读取，所以先关再开，让它回到默认位置
                if (floatOn) {
                    Prefs.setFloatEnabled(ctx, false)
                    MonitorService.applyFloat(ctx)
                    Prefs.setFloatEnabled(ctx, true)
                    MonitorService.applyFloat(ctx)
                }
            }, shape = RoundedCornerShape(10.dp)) { Text("重置悬浮窗位置") }
        }
        IosCard {
            Text("实时网速的获取方式", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(8.dp))
            SegmentedControl(listOf("近似版（无需 Shizuku）", "Shizuku 精确版"), mode) {
                mode = it
                Prefs.setSpeedMode(ctx, it)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (mode == 0) "不需要额外安装软件，网速可能有 1 到几秒的延迟。"
                else "需要安装并启动 Shizuku，读数更及时。没有就绪时会自动使用近似版，悬浮窗不会中断。",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (mode == 1) {
                Spacer(Modifier.height(10.dp))
                Text(
                    when (sz) {
                        2 -> "Shizuku 状态：已就绪"
                        1 -> "Shizuku 状态：已运行，但还没授权给本软件"
                        else -> "Shizuku 状态：没有检测到运行中的 Shizuku"
                    },
                    fontSize = 15.sp,
                    color = if (sz == 2) IosGreen else MaterialTheme.colorScheme.onSurface
                )
                if (sz == 1) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { ShizukuBridge.requestPermission() }, shape = RoundedCornerShape(10.dp)) {
                        Text("授权 Shizuku")
                    }
                }
                if (sz == 0) {
                    Spacer(Modifier.height(8.dp))
                    val launch = remember(resumeTick) { ctx.packageManager.getLaunchIntentForPackage(ShizukuBridge.PKG) }
                    if (launch != null) {
                        Button(onClick = {
                            launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            ctx.startActivity(launch)
                        }, shape = RoundedCornerShape(10.dp)) { Text("打开 Shizuku 去启动") }
                    } else {
                        Text(
                            "手机里没有安装 Shizuku。需要的话先安装 Shizuku 并按它的说明启动（无线调试方式即可），再回来授权。不想折腾就用近似版。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(resumeTick: Int) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    // 停留在本页时每 5 秒刷新一次显示
    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            refresh++
        }
    }
    val usage = remember(resumeTick) { Permissions.hasUsageAccess(ctx) }
    val overlay = remember(resumeTick) { Permissions.hasOverlay(ctx) }
    val notif = remember(resumeTick) { Permissions.hasNotification(ctx) }
    val battery = remember(resumeTick) { Permissions.hasBatteryExemption(ctx) }
    val autoRevokeOk = remember(resumeTick) { Permissions.isAutoRevokeExempt(ctx) }
    val running = remember(resumeTick, refresh) { MonitorService.instance != null }
    val lastFlush = remember(resumeTick, refresh) { Recorder.prefs(ctx).getLong("last_flush", 0L) }
    var enabled by remember { mutableStateOf(Prefs.isMonitorEnabled(ctx)) }
    val connected = remember(resumeTick, refresh) { Recorder.isConnected(ctx) }
    val today = remember(resumeTick, refresh) { Repo.dayTotal(ctx, Repo.currentDay(ctx)) }

    PageScaffold("设置") {
        IosCard {
            Text("统计服务", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                Modifier.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "后台统计 WiFi 流量",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "监听 WiFi 连接/断开并持续记录，关闭后不再统计",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = enabled, onCheckedChange = {
                    enabled = it
                    Prefs.setMonitorEnabled(ctx, it)
                    if (it) {
                        MonitorService.start(ctx)
                    } else {
                        // 悬浮窗依赖后台服务，服务关了悬浮窗也一起关
                        Prefs.setFloatEnabled(ctx, false)
                        MonitorService.stop(ctx)
                    }
                })
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))
            Text(
                if (connected) "当前：已连接 WiFi" else "当前：未连接 WiFi",
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                "今日 WiFi 下载 " + Format.bytes(today.first) + "，上传 " + Format.bytes(today.second),
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = {
                val text = Repo.diagnostics(ctx)
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("wifitool", text))
                Toast.makeText(ctx, "已复制，可直接粘贴给我", Toast.LENGTH_SHORT).show()
            }, shape = RoundedCornerShape(10.dp)) { Text("复制诊断信息") }
        }
        IosCard {
            Text("权限", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PermissionRow(
                "使用情况访问权限",
                "统计各软件 WiFi 流量必需",
                usage
            ) { Permissions.openUsageAccess(ctx) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PermissionRow(
                "显示在其他应用上层",
                "悬浮窗必需",
                overlay
            ) { Permissions.openOverlay(ctx) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PermissionRow(
                "通知权限",
                "后台持续统计流量需要常驻通知",
                notif
            ) { Permissions.openNotification(ctx) }
        }
        IosCard {
            Text("后台保活（让统计和悬浮窗一直活着）", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text(
                if (running) "后台服务：运行中" else "后台服务：未运行",
                fontSize = 15.sp,
                color = if (running) IosGreen else IosOrange,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "上次统计刷新：" + agoText(lastFlush),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PermissionRow(
                "不受电池优化限制",
                "点“去授权”后在弹窗里选“允许”，系统就不会为了省电把后台统计杀掉",
                battery
            ) { Permissions.requestBatteryExemption(ctx) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PermissionRow(
                "关闭“长期不用自动休眠”",
                "系统会把很久没打开的软件“暂停活动”并收回权限；进入后关掉“暂停应用活动”（或“移除权限”）开关",
                autoRevokeOk
            ) { Permissions.openAutoRevoke(ctx) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))
            Text("三星手机还建议再做这三件事（菜单名称可能因系统版本略有不同）：", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(
                "1. 设置 → 电池 → 后台使用限制：把“将未使用的应用置于休眠状态”关掉，或把本软件加入“永不自动休眠的应用”。\n" +
                    "2. 设置 → 应用 → WiFi流量 → 电池：选“不受限制”。\n" +
                    "3. 打开最近任务（多任务）界面，点本软件图标，选“保持打开状态”（锁定），这样一键清理时不会被杀。",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Button(onClick = { Permissions.openAppDetails(ctx) }, shape = RoundedCornerShape(10.dp)) {
                Text("打开本软件的系统设置页")
            }
        }
        IosCard {
            Text("关于", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text("WiFi 流量  v1.0.0", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

private fun agoText(ms: Long): String {
    if (ms <= 0L) return "无"
    val sec = (System.currentTimeMillis() - ms) / 1000L
    return when {
        sec < 0L -> "无法判断（系统时间被调整过）"
        sec < 60L -> "$sec 秒前"
        sec < 3600L -> "${sec / 60L} 分钟前"
        else -> "${sec / 3600L} 小时前"
    }
}
