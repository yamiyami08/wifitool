package com.yamiyami.wifitool.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yamiyami.wifitool.Permissions
import com.yamiyami.wifitool.data.AppUsage
import com.yamiyami.wifitool.data.PieceRow
import com.yamiyami.wifitool.data.Recorder
import com.yamiyami.wifitool.data.Repo
import com.yamiyami.wifitool.data.SegmentRow
import com.yamiyami.wifitool.util.Format
import com.yamiyami.wifitool.util.TimeFmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val MAX_BACK_DAYS = 34

/** 停留在页面时每 5 秒让数据重新读取一次 */
@Composable
internal fun rememberTicker(): Int {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            tick++
        }
    }
    return tick
}

/** 顶部卡片：前一天/后一天 + 当天总量 */
@Composable
internal fun DayHeader(
    day: Int,
    today: Int,
    total: Pair<Long, Long>,
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    IosCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrev, enabled = canPrev) {
                Icon(Icons.Filled.ChevronLeft, contentDescription = "前一天")
            }
            Text(
                TimeFmt.dayTitle(day, today),
                modifier = Modifier.weight(1f),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            IconButton(onClick = onNext, enabled = canNext) {
                Icon(Icons.Filled.ChevronRight, contentDescription = "后一天")
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("WiFi 总流量", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    Format.bytes(total.first + total.second),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("↓ 下载", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(Format.bytes(total.first), fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("↑ 上传", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(Format.bytes(total.second), fontSize = 17.sp, color = IosOrange)
            }
        }
    }
}

@Composable
internal fun EmptyCard(isToday: Boolean) {
    IosCard {
        Text(
            if (isToday) "今天还没有记录" else "这一天没有记录",
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "连接 WiFi 后会自动开始统计；没连 WiFi 的时段不会显示。安装本软件之前的流量无法统计。",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun UsageBanner(resumeTick: Int) {
    val ctx = LocalContext.current
    val usage = remember(resumeTick) { Permissions.hasUsageAccess(ctx) }
    if (!usage) {
        PermissionBanner(
            "需要“使用情况访问权限”才能统计各软件的 WiFi 流量。",
            "去授权"
        ) { Permissions.openUsageAccess(ctx) }
    }
}

/** 一张可点开的记录卡片：标题行 + 展开后显示各软件 */
@Composable
private fun RecordCard(
    timeText: String,
    subText: String,
    live: Boolean,
    rx: Long,
    tx: Long,
    expanded: Boolean,
    onToggle: () -> Unit,
    apps: List<AppUsage>
) {
    IosCard {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { onToggle() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        timeText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (live) {
                        Spacer(Modifier.width(8.dp))
                        Text("进行中", fontSize = 12.sp, color = IosGreen, fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(subText, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            UsageText(rx, tx)
            Spacer(Modifier.width(4.dp))
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
            AppUsageList(apps)
        }
    }
}

/** 展开状态：记住哪几张卡片被点开了 */
private fun Set<Long>.toggled(id: Long): Set<Long> = if (contains(id)) this - id else this + id

// ---------------------------------------------------------------------------------------
// 功能1：分时段（每一段 WiFi 连接）
// ---------------------------------------------------------------------------------------
@Composable
fun SegmentsScreen(resumeTick: Int) {
    val ctx = LocalContext.current
    val tick = rememberTicker()
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val today = remember(tick, resumeTick) { Repo.currentDay(ctx) }
    val day = TimeFmt.shift(today, -offset)

    var segs by remember { mutableStateOf<List<SegmentRow>>(emptyList()) }
    var total by remember { mutableStateOf(Pair(0L, 0L)) }
    var expanded by remember { mutableStateOf(setOf<Long>()) }
    var apps by remember { mutableStateOf<Map<Long, List<AppUsage>>>(emptyMap()) }

    LaunchedEffect(day, tick, resumeTick, expanded) {
        val r = withContext(Dispatchers.IO) {
            val s = Repo.segments(ctx, day)
            val t = Repo.dayTotal(ctx, day)
            val m = HashMap<Long, List<AppUsage>>()
            for (id in expanded) m[id] = Repo.segmentApps(ctx, id)
            Triple(s, t, m)
        }
        segs = r.first
        total = r.second
        apps = r.third
    }

    val connected = Recorder.isConnected(ctx)
    PageScaffold("时段") {
        UsageBanner(resumeTick)
        DayHeader(
            day, today, total,
            canPrev = offset < MAX_BACK_DAYS,
            canNext = offset > 0,
            onPrev = { offset++ },
            onNext = { offset-- }
        )
        if (segs.isEmpty()) {
            EmptyCard(offset == 0)
        } else {
            // 最新的连接段放最上面
            val lastId = segs.last().id
            for (seg in segs.asReversed()) {
                val live = connected && offset == 0 && seg.id == lastId
                RecordCard(
                    timeText = TimeFmt.range(seg.startMs, seg.endMs, day),
                    subText = "连接时长 " + TimeFmt.duration(seg.endMs - seg.startMs),
                    live = live,
                    rx = seg.rx,
                    tx = seg.tx,
                    expanded = expanded.contains(seg.id),
                    onToggle = { expanded = expanded.toggled(seg.id) },
                    apps = apps[seg.id] ?: emptyList()
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// 功能2：按小时（1-2、2-3、3-3.5 这样逐段列出，没连 WiFi 的时段没有）
// ---------------------------------------------------------------------------------------
@Composable
fun HoursScreen(resumeTick: Int) {
    val ctx = LocalContext.current
    val tick = rememberTicker()
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val today = remember(tick, resumeTick) { Repo.currentDay(ctx) }
    val day = TimeFmt.shift(today, -offset)

    var pieces by remember { mutableStateOf<List<PieceRow>>(emptyList()) }
    var total by remember { mutableStateOf(Pair(0L, 0L)) }
    var expanded by remember { mutableStateOf(setOf<Long>()) }
    var apps by remember { mutableStateOf<Map<Long, List<AppUsage>>>(emptyMap()) }

    LaunchedEffect(day, tick, resumeTick, expanded) {
        val r = withContext(Dispatchers.IO) {
            val p = Repo.pieces(ctx, day)
            val t = Repo.dayTotal(ctx, day)
            val m = HashMap<Long, List<AppUsage>>()
            for (id in expanded) m[id] = Repo.pieceApps(ctx, id)
            Triple(p, t, m)
        }
        pieces = r.first
        total = r.second
        apps = r.third
    }

    val connected = Recorder.isConnected(ctx)
    PageScaffold("小时") {
        UsageBanner(resumeTick)
        DayHeader(
            day, today, total,
            canPrev = offset < MAX_BACK_DAYS,
            canNext = offset > 0,
            onPrev = { offset++ },
            onNext = { offset-- }
        )
        if (pieces.isEmpty()) {
            EmptyCard(offset == 0)
        } else {
            val lastId = pieces.last().id
            for (p in pieces.asReversed()) {
                val live = connected && offset == 0 && p.id == lastId
                RecordCard(
                    timeText = TimeFmt.range(p.startMs, p.endMs, day),
                    subText = "连接时长 " + TimeFmt.duration(p.endMs - p.startMs),
                    live = live,
                    rx = p.rx,
                    tx = p.tx,
                    expanded = expanded.contains(p.id),
                    onToggle = { expanded = expanded.toggled(p.id) },
                    apps = apps[p.id] ?: emptyList()
                )
            }
        }
    }
}
