package com.yamiyami.wifitool.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.asAndroidBitmap
import com.yamiyami.wifitool.Prefs
import com.yamiyami.wifitool.util.AppInfoCache
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 悬浮窗：无边框、透明背景、可拖动。
 * 顶部：总上传 / 总下载；下面最多 3 行：当前网速最快的软件（图标、名称、上传、下载）。
 * 把窗口拖到屏幕最左边再向上一划 -> 收成贴左边的小竖条；点竖条恢复。
 * 用普通安卓 View 画（不用 Compose），在服务里最稳。
 *
 * 所有界面操作都在主线程；采样在自己的后台线程，每秒一次。
 */
class FloatController(context: Context) {

    private class Row(
        val view: LinearLayout,
        val icon: ImageView,
        val name: TextView,
        val up: TextView,
        val down: TextView,
        var slot: Int
    )

    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val sampler = SpeedSampler(ctx)
    private val loader = Executors.newSingleThreadExecutor()

    private var fullView: FrameLayout? = null
    private var fullLp: WindowManager.LayoutParams? = null
    private var barView: FrameLayout? = null
    private var barLp: WindowManager.LayoutParams? = null
    private var listArea: FrameLayout? = null
    private var topUp: TextView? = null
    private var topDown: TextView? = null
    private val rows = LinkedHashMap<Int, Row>()

    private var screenOn = true
    private var destroyed = false

    @Volatile private var sampling = false
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null

    private val loop = object : Runnable {
        override fun run() {
            if (!sampling) return
            val t0 = SystemClock.uptimeMillis()
            val snap = try {
                sampler.sample()
            } catch (t: Throwable) {
                Log.w(TAG, "sample failed: $t")
                null
            }
            if (snap != null) main.post { applySnapshot(snap) }
            val wait = 1000L - (SystemClock.uptimeMillis() - t0)
            workerHandler?.postDelayed(this, if (wait < 200L) 200L else wait)
        }
    }

    // ------------------------------------------------------------------ 对外接口（任何线程都可调用）

    /** 设置变了（开关/隐藏状态/权限）后调用，会按最新设置显示或移除悬浮窗 */
    fun refresh() = runMain { applyNow() }

    fun setScreenOn(on: Boolean) = runMain {
        screenOn = on
        updateSampling()
    }

    /** 折叠屏开合、转屏后：把窗口位置拉回屏幕范围内 */
    fun onConfigChanged() = runMain { clampAll() }

    fun destroy() = runMain { destroyNow() }

    private fun runMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    // ------------------------------------------------------------------ 显示/移除

    private fun applyNow() {
        if (destroyed) return
        val enabled = Prefs.isFloatEnabled(ctx) && Settings.canDrawOverlays(ctx)
        if (!enabled) {
            removeFull()
            removeBar()
            updateSampling()
            return
        }
        if (Prefs.isFloatHidden(ctx)) {
            removeFull()
            if (barView == null) addBar()
        } else {
            removeBar()
            if (fullView == null) addFull()
        }
        updateSampling()
    }

    private fun destroyNow() {
        destroyed = true
        sampling = false
        workerHandler?.removeCallbacksAndMessages(null)
        worker?.quitSafely()
        worker = null
        workerHandler = null
        removeFull()
        removeBar()
        loader.shutdownNow()
    }

    private fun updateSampling() {
        val should = !destroyed && fullView != null && screenOn
        if (should && !sampling) {
            if (worker == null) {
                worker = HandlerThread("wifitool-speed").also { it.start() }
                workerHandler = Handler(worker!!.looper)
            }
            sampler.reset()
            sampling = true
            workerHandler?.post(loop)
        } else if (!should && sampling) {
            sampling = false
            workerHandler?.removeCallbacks(loop)
        }
    }

    // ------------------------------------------------------------------ 完整悬浮窗

    private fun addFull() {
        try {
            val root = FrameLayout(ctx)
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
            }

            // 顶部：总上传 / 总下载
            val top = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val tu = tv(13f, UP_COLOR, true)
            val td = tv(13f, DOWN_COLOR, true)
            tu.text = "↑ 0 k/s"
            td.text = "↓ 0 k/s"
            top.addView(tu, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            top.addView(td, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            col.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22f)))

            // 下面：3 行软件
            val list = FrameLayout(ctx)
            col.addView(
                list,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ROW_H) * 3)
            )
            root.addView(
                col,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )

            val lp = newLp(dp(WIN_W), ViewGroup.LayoutParams.WRAP_CONTENT)
            val (sw, sh) = screenSize()
            val x = Prefs.getFloatX(ctx).let { if (it < 0) dp(12f) else it }
            val y = Prefs.getFloatY(ctx).let { if (it < 0) dp(160f) else it }
            lp.x = x.coerceIn(0, maxOf(0, sw - lp.width))
            lp.y = y.coerceIn(0, maxOf(0, sh - dp(FULL_H_EST)))

            attachDrag(root, lp)
            wm.addView(root, lp)
            fullView = root
            fullLp = lp
            listArea = list
            topUp = tu
            topDown = td
        } catch (t: Throwable) {
            Log.w(TAG, "addFull failed: $t")
            removeFull()
        }
    }

    private fun removeFull() {
        fullView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        fullView = null
        fullLp = null
        listArea = null
        topUp = null
        topDown = null
        rows.clear()
    }

    // ------------------------------------------------------------------ 贴左边的小竖条

    private fun addBar() {
        try {
            val v = FrameLayout(ctx)
            val inner = View(ctx).apply {
                background = GradientDrawable().apply {
                    setColor(0xCC007AFF.toInt())
                    cornerRadius = dp(3f).toFloat()
                }
            }
            v.addView(
                inner,
                FrameLayout.LayoutParams(dp(6f), dp(48f), Gravity.START or Gravity.CENTER_VERTICAL)
            )
            v.setOnClickListener { restoreFromBar() }

            val lp = newLp(dp(26f), dp(64f))
            val (_, sh) = screenSize()
            val y = Prefs.getFloatY(ctx).let { if (it < 0) dp(160f) else it }
            lp.x = 0
            lp.y = y.coerceIn(0, maxOf(0, sh - lp.height))
            wm.addView(v, lp)
            barView = v
            barLp = lp
        } catch (t: Throwable) {
            Log.w(TAG, "addBar failed: $t")
            removeBar()
        }
    }

    private fun removeBar() {
        barView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        barView = null
        barLp = null
    }

    private fun hideToBar() {
        val y = fullLp?.y ?: dp(160f)
        Prefs.setFloatPos(ctx, 0, y)
        Prefs.setFloatHidden(ctx, true)
        applyNow()
    }

    private fun restoreFromBar() {
        Prefs.setFloatHidden(ctx, false)
        applyNow()
    }

    // ------------------------------------------------------------------ 拖动

    private fun attachDrag(root: View, lp: WindowManager.LayoutParams) {
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var vt: VelocityTracker? = null

        root.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    vt?.recycle()
                    vt = VelocityTracker.obtain()
                    vt?.addMovement(e)
                    downX = e.rawX
                    downY = e.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && hypot(dx, dy) < slop) return@setOnTouchListener true
                    moved = true
                    val (sw, sh) = screenSize()
                    val w = if (root.width > 0) root.width else lp.width
                    val h = if (root.height > 0) root.height else dp(FULL_H_EST)
                    lp.x = (startX + dx).toInt().coerceIn(0, maxOf(0, sw - w))
                    lp.y = (startY + dy).toInt().coerceIn(0, maxOf(0, sh - h))
                    try {
                        wm.updateViewLayout(root, lp)
                    } catch (_: Exception) {
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    vt?.addMovement(e)
                    vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val vy = vt?.yVelocity ?: 0f
                    vt?.recycle()
                    vt = null
                    if (moved && e.actionMasked == MotionEvent.ACTION_UP) {
                        val totalDx = e.rawX - downX
                        val totalDy = e.rawY - downY
                        val nearLeft = lp.x <= dp(24f)
                        val flingUp = vy < -dp(500f) && abs(vy) > abs(vx)
                        val dragUp = totalDy < -dp(60f) && abs(totalDy) > 1.5f * abs(totalDx)
                        if (nearLeft && (flingUp || dragUp)) {
                            hideToBar()
                        } else {
                            Prefs.setFloatPos(ctx, lp.x, lp.y)
                        }
                    }
                    true
                }
                else -> true
            }
        }
    }

    // ------------------------------------------------------------------ 刷新内容 + 排序动画

    private fun applySnapshot(s: SpeedSampler.Snapshot) {
        val list = listArea ?: return
        topUp?.text = "↑ " + speed(s.tx)
        topDown?.text = "↓ " + speed(s.rx)

        val top = s.apps
            .filter { it.rx + it.tx > 0L }
            .sortedByDescending { it.rx + it.tx }
            .take(3)
        val keep = HashSet<Int>()
        for (a in top) keep.add(a.uid)

        // 不在前三的行：淡出后移除
        val it = rows.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key !in keep) {
                val v = e.value.view
                it.remove()
                v.animate().alpha(0f).setDuration(200L).withEndAction {
                    try {
                        list.removeView(v)
                    } catch (_: Exception) {
                    }
                }.start()
            }
        }

        val rowH = dp(ROW_H)
        top.forEachIndexed { i, a ->
            var row = rows[a.uid]
            if (row == null) {
                row = createRow(a.uid)
                rows[a.uid] = row
                list.addView(
                    row.view,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH)
                )
                row.view.alpha = 0f
                row.view.translationY = (i * rowH + rowH / 2).toFloat()
                row.view.animate().alpha(1f).translationY((i * rowH).toFloat()).setDuration(250L).start()
            } else if (row.slot != i) {
                row.view.animate().translationY((i * rowH).toFloat()).setDuration(300L).start()
            }
            row.slot = i
            row.up.text = "↑" + speed(a.tx)
            row.down.text = "↓" + speed(a.rx)
        }
    }

    private fun createRow(uid: Int): Row {
        val v = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        v.addView(icon, LinearLayout.LayoutParams(dp(20f), dp(20f)))

        val name = tv(11f, Color.WHITE, false).apply {
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isFocusable = false
            isFocusableInTouchMode = false
            text = "…"
        }
        v.addView(
            name,
            LinearLayout.LayoutParams(dp(56f), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(4f)
            }
        )
        val up = tv(11f, UP_COLOR, false).apply { gravity = Gravity.END }
        val down = tv(11f, DOWN_COLOR, false).apply { gravity = Gravity.END }
        v.addView(up, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        v.addView(down, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val row = Row(v, icon, name, up, down, -1)
        bindAppInfo(row, uid)
        return row
    }

    /** 名称和图标：缓存里有就直接用；没有就后台线程加载，加载完回到主线程填上 */
    private fun bindAppInfo(row: Row, uid: Int) {
        val cached = AppInfoCache.peek(uid)
        if (cached != null) {
            fillInfo(row, cached)
            return
        }
        try {
            loader.execute {
                val info = try {
                    AppInfoCache.load(ctx, uid)
                } catch (t: Throwable) {
                    null
                }
                if (info != null) main.post { fillInfo(row, info) }
            }
        } catch (_: Exception) {
        }
    }

    private fun fillInfo(row: Row, info: AppInfoCache.Info) {
        row.name.text = info.name
        val bmp = info.icon?.asAndroidBitmap()
        if (bmp != null) row.icon.setImageBitmap(bmp) else row.icon.setImageResource(android.R.drawable.sym_def_app_icon)
        // 名称太长时滚动显示：重新触发一次“选中”才会开始滚动
        row.name.isSelected = false
        row.name.post { row.name.isSelected = true }
    }

    // ------------------------------------------------------------------ 折叠屏/转屏

    private fun clampAll() {
        if (destroyed) return
        val (sw, sh) = screenSize()
        fullView?.let { v ->
            fullLp?.let { lp ->
                val w = if (v.width > 0) v.width else lp.width
                val h = if (v.height > 0) v.height else dp(FULL_H_EST)
                lp.x = lp.x.coerceIn(0, maxOf(0, sw - w))
                lp.y = lp.y.coerceIn(0, maxOf(0, sh - h))
                try {
                    wm.updateViewLayout(v, lp)
                } catch (_: Exception) {
                }
                Prefs.setFloatPos(ctx, lp.x, lp.y)
            }
        }
        barView?.let { v ->
            barLp?.let { lp ->
                lp.x = 0
                lp.y = lp.y.coerceIn(0, maxOf(0, sh - lp.height))
                try {
                    wm.updateViewLayout(v, lp)
                } catch (_: Exception) {
                }
            }
        }
    }

    // ------------------------------------------------------------------ 小工具

    private fun newLp(w: Int, h: Int): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return lp
    }

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Pair(b.width(), b.height())
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Pair(dm.widthPixels, dm.heightPixels)
        }
    }

    private fun dp(v: Float): Int =
        (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    /** 白字 + 深色阴影：背景透明，不管后面是什么颜色都能看清 */
    private fun tv(sizeSp: Float, color: Int, bold: Boolean): TextView = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        includeFontPadding = false
        setShadowLayer(dp(2f).toFloat(), 0f, dp(1f).toFloat(), 0xCC000000.toInt())
        if (bold) typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
    }

    /** 速度文字：k/s 与 m/s 自动切换（1024 进制，和系统/软件里的流量单位一致） */
    private fun speed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 k/s"
        val k = bytesPerSec / 1024.0
        if (k < 1000.0) {
            return if (k < 10.0) String.format(Locale.US, "%.1f k/s", k)
            else String.format(Locale.US, "%.0f k/s", k)
        }
        val m = k / 1024.0
        return if (m < 10.0) String.format(Locale.US, "%.2f m/s", m)
        else String.format(Locale.US, "%.1f m/s", m)
    }

    companion object {
        private const val TAG = "WifiToolFloat"
        private const val WIN_W = 224f      // 悬浮窗宽度 dp
        private const val ROW_H = 26f       // 每行软件高度 dp
        private const val FULL_H_EST = 112f // 悬浮窗总高度估计 dp（还没量出来时用）
        private val UP_COLOR = 0xFFFFB340.toInt()
        private val DOWN_COLOR = 0xFF64D2FF.toInt()
    }
}
