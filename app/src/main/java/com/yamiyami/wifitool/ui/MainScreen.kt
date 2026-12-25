package com.yamiyami.wifitool.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class AppTab(val label: String, val icon: ImageVector) {
    Segments("时段", Icons.Filled.Schedule),
    Hours("小时", Icons.Filled.BarChart),
    Apps("软件", Icons.Filled.Apps),
    FloatWin("悬浮窗", Icons.Filled.Speed),
    Settings("设置", Icons.Filled.Settings)
}

@Composable
fun MainScreen(resumeTick: Int) {
    var current by rememberSaveable { mutableIntStateOf(0) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 折叠屏展开（内屏）时宽度大于 600dp，用左侧竖栏；合上（外屏）用底部标签栏
        val wide = maxWidth >= 600.dp
        if (wide) {
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                SideRail(current) { current = it }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    TabContent(current, resumeTick)
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                        )
                ) {
                    TabContent(current, resumeTick)
                }
                BottomBar(current) { current = it }
            }
        }
    }
}

@Composable
private fun TabContent(index: Int, resumeTick: Int) {
    when (AppTab.entries[index]) {
        AppTab.Segments -> SegmentsScreen(resumeTick)
        AppTab.Hours -> HoursScreen(resumeTick)
        AppTab.Apps -> AppsScreen(resumeTick)
        AppTab.FloatWin -> FloatScreen(resumeTick)
        AppTab.Settings -> SettingsScreen(resumeTick)
    }
}

@Composable
private fun BottomBar(current: Int, onSelect: (Int) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
                AppTab.entries.forEachIndexed { i, tab ->
                    TabItem(tab, i == current, Modifier.weight(1f)) { onSelect(i) }
                }
            }
        }
    }
}

@Composable
private fun SideRail(current: Int, onSelect: (Int) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.width(88.dp).fillMaxHeight().padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AppTab.entries.forEachIndexed { i, tab ->
                TabItem(tab, i == current, Modifier.fillMaxWidth()) { onSelect(i) }
            }
        }
    }
}

@Composable
private fun TabItem(tab: AppTab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(tab.icon, contentDescription = tab.label, tint = color)
        Text(tab.label, fontSize = 11.sp, color = color)
    }
}
