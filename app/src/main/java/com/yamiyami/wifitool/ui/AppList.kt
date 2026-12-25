package com.yamiyami.wifitool.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yamiyami.wifitool.data.AppUsage
import com.yamiyami.wifitool.util.AppInfoCache
import com.yamiyami.wifitool.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 软件用量列表（第3步和第4步共用）：
 * 按用量从大到小；小于 1 MB 的软件不单独显示，合并成最后一行“其他”并显示合计。
 */
@Composable
fun AppUsageList(apps: List<AppUsage>) {
    val big = apps.filter { it.total >= Format.MB }.sortedByDescending { it.total }
    val small = apps.filter { it.total in 1 until Format.MB }
    if (big.isEmpty() && small.isEmpty()) {
        Text("暂无流量记录", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        big.forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
            AppRow(a)
        }
        if (small.isNotEmpty()) {
            if (big.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
            }
            OtherRow(small.size, small.sumOf { it.rx }, small.sumOf { it.tx })
        }
    }
}

@Composable
private fun AppRow(a: AppUsage) {
    val ctx = LocalContext.current
    var info by remember(a.uid) { mutableStateOf(AppInfoCache.peek(a.uid)) }
    LaunchedEffect(a.uid) {
        if (info == null) info = withContext(Dispatchers.IO) { AppInfoCache.load(ctx, a.uid) }
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val icon = info?.icon
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp))
            )
        } else {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Android, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = info?.name ?: "…",
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.width(8.dp))
        UsageText(a.rx, a.tx)
    }
}

@Composable
private fun OtherRow(count: Int, rx: Long, tx: Long) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text("···", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("其他", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "$count 个软件，各不足 1 MB",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        UsageText(rx, tx)
    }
}

/** 右侧：总量 + 下载/上传 */
@Composable
fun UsageText(rx: Long, tx: Long) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            Format.bytes(rx + tx),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            "↓ " + Format.bytes(rx) + "   ↑ " + Format.bytes(tx),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
