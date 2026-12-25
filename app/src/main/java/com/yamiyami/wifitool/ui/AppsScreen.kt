package com.yamiyami.wifitool.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yamiyami.wifitool.data.AppUsage
import com.yamiyami.wifitool.data.Repo
import com.yamiyami.wifitool.util.TimeFmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_BACK_DAYS_APPS = 34

/**
 * 功能3：按软件排行。
 * 默认显示今天（本地 0 点起）各软件的 WiFi 流量，从大到小；
 * 小于 1 MB 的软件合并成最后一行“其他”（由 AppUsageList 负责）。
 * 额外送一个前一天/后一天按钮，可以翻看最近几天。
 */
@Composable
fun AppsScreen(resumeTick: Int) {
    val ctx = LocalContext.current
    val tick = rememberTicker()
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val today = remember(tick, resumeTick) { Repo.currentDay(ctx) }
    val day = TimeFmt.shift(today, -offset)

    var apps by remember { mutableStateOf<List<AppUsage>>(emptyList()) }
    var total by remember { mutableStateOf(Pair(0L, 0L)) }

    LaunchedEffect(day, tick, resumeTick) {
        val r = withContext(Dispatchers.IO) {
            Pair(Repo.dayApps(ctx, day), Repo.dayTotal(ctx, day))
        }
        apps = r.first
        total = r.second
    }

    PageScaffold("软件") {
        UsageBanner(resumeTick)
        DayHeader(
            day, today, total,
            canPrev = offset < MAX_BACK_DAYS_APPS,
            canNext = offset > 0,
            onPrev = { offset++ },
            onNext = { offset-- }
        )
        if (apps.isEmpty()) {
            EmptyCard(offset == 0)
        } else {
            IosCard {
                Text(
                    "各软件 WiFi 流量排行",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                AppUsageList(apps)
            }
        }
    }
}
