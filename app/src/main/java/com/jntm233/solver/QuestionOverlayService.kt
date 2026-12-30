package com.jntm233.solver

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.jntm233.solver.MainActivity
import com.jntm233.solver.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 悬浮窗搜题（前台服务，mediaProjection 类型）。
 *
 * 三种界面形态（设置里用弹出选项卡选择，运行中实时生效）：
 *  - 普通：灰色半透明放大镜悬浮球；答案卡片（深色半透明，标题/状态 + 答案 + 重新截图/复制/关闭）。
 *  - 极简模式：更小更透明的灰色放大镜球；答案窗更小、灰色半透明，答案 + 重新截图/关闭两个图标（自动点击/复制结果以小字直接显示在卡片内）。
 *  - 隐藏模式：不显示悬浮球/答案卡片；状态栏区域透明接管，**长按状态栏**触发搜题；答案以屏幕底部半透明横幅显示，
 *    点横幅复制，点其他区域隐藏，长答案可滚动。
 *
 * 搜题流程（自动点击已合并）：点悬浮球 / 长按状态栏 → 隐藏自身 UI → 截屏 → DeepSeek →（选择题/判断题，支持多题）先模拟点击
 * → 点击完成后再显示答案窗/横幅。自动点击需要无障碍服务「悬浮窗搜题 · 选择题自动点击」。
 * 复制/自动点击等反馈全部直接写在悬浮窗里（状态行/横幅提示行），不弹 Toast。
 *
 * 截图只在内存中压缩后直接发给用户配置的 DeepSeek API，release 包不落盘。
 */
class QuestionOverlayService : Service() {

    companion object {
        const val ACTION_START = "com.jntm233.solver.action.START"
        const val ACTION_STOP = "com.jntm233.solver.action.STOP"
        const val ACTION_REFRESH_STYLE = "com.jntm233.solver.action.REFRESH_STYLE"
        const val ACTION_TRIGGER = "com.jntm233.solver.action.TRIGGER"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "result_data"

        private const val CHANNEL_ID = "quiz_overlay"
        private const val NOTIFICATION_ID = 7411

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var instance: QuestionOverlayService? = null
            private set

        // 由无障碍服务的状态栏触发条（TYPE_ACCESSIBILITY_OVERLAY，位于系统状态栏之上）回调：长按触发搜题
        fun notifyStealthLongPress() {
            instance?.triggerStealthSearch()
        }

        fun notifyStealthSwipeDown() {
            instance?.expandNotificationShade()
        }

        fun notifyStealthSwipeUp() {
            instance?.collapseNotificationShade()
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    // lazy：Service 构造时还未 attach，applicationInfo 要在 onCreate 之后才可用
    private val solverClient by lazy {
        SolverClient(debugMock = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0)
    }

    private lateinit var windowManager: WindowManager
    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0
    private var statusBarHeight = 0
    private var navBarHeight = 0

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    // 模式
    private var minimalMode = false
    private var stealthMode = false
    private var pendingStyleRefresh = false

    // 普通/极简：悬浮球
    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    // 隐藏模式：状态栏透明触发条
    private var statusStrip: View? = null
    private var statusStripParams: WindowManager.LayoutParams? = null
    private var stripDownX = 0f
    private var stripDownY = 0f
    private var stripMoved = false
    private var stripSwipeHandled = false
    private var stripLastTapMs = 0L
    private var stripLastTapX = 0f
    private var stripLastTapY = 0f

    // 普通/极简：答案卡片
    private var resultView: LinearLayout? = null
    private var resultParams: WindowManager.LayoutParams? = null
    private var resultScroll: MaxHeightScrollView? = null
    private var answerView: TextView? = null
    private var statusView: TextView? = null
    private var retryView: View? = null
    private var copyView: TextView? = null
    private var selectionBar: LinearLayout? = null
    private var selectionAnswer: SelectableAnswerTextView? = null
    private var selectedTextForCopy: String = ""
    private var resultVisible = false
    private var resultBaseStatus: String = ""
    private var statusFlashSeq = 0

    // 搜题中的小加载条（不弹 Toast，直接停留在屏幕上方）
    private var loadingView: View? = null
    private var loadingVisible = false

    // 隐藏模式：底部横幅 + 全屏触摸层
    private var bannerOverlay: FrameLayout? = null
    private var bannerView: LinearLayout? = null
    private var bannerParams: WindowManager.LayoutParams? = null
    private var bannerAnswer: TextView? = null
    private var bannerScroll: MaxHeightScrollView? = null
    private var bannerVisible = false
    private var bannerHint: TextView? = null
    private var bannerStatus: String = ""
    private var bannerFlashSeq = 0

    private var busy = false
    private var shuttingDown = false
    private var autoClickAbort = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        readScreenMetrics()
        ensureChannel()
        refreshModeFlags()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun refreshModeFlags() {
        stealthMode = SolverPrefs.isStealth(this)
        minimalMode = !stealthMode && SolverPrefs.isMinimal(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TRIGGER -> {
                // 外部触发入口（v1.6.4 起通知栏不再显示「立即搜题」按钮；保留 action 供调试/扩展）
                if (isRunning) triggerStealthSearch()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_STYLE -> {
                if (isRunning) {
                    refreshModeFlags()
                    if (!busy) serviceScope.launch { refreshStyle() } else pendingStyleRefresh = true
                }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (isRunning) return START_NOT_STICKY
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val resultData: Intent? = intent.getParcelableExtra(EXTRA_DATA)
                startAsForeground()
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    toast("截屏授权无效，请重新开启")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val projection = try {
                    val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    manager.getMediaProjection(resultCode, resultData)
                } catch (e: Exception) {
                    null
                }
                if (projection == null) {
                    toast("获取画面失败，请重新开启")
                    stopSelf()
                    return START_NOT_STICKY
                }
                mediaProjection = projection
                projection.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() {
                        // 用户从系统状态栏/系统设置停止录屏时，一并关闭悬浮窗
                        if (!shuttingDown) stopSelf()
                    }
                }, Handler(Looper.getMainLooper()))
                if (!startCapture()) {
                    toast("截屏初始化失败，请重新开启")
                    stopSelf()
                    return START_NOT_STICKY
                }
                refreshModeFlags()
                if (!installUi()) {
                    if (!stealthMode) toast("无法显示悬浮窗，请检查「显示在其他应用上层」权限")
                    stopSelf()
                    return START_NOT_STICKY
                }
                isRunning = true
            }
            else -> return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    // ------------------------------------------------------------------ 前台通知

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "悬浮窗搜题",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "保持悬浮窗搜题运行；可在通知栏添加快捷开关"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 1, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, QuestionOverlayService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 2, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title: String
        val text: String
        when {
            stealthMode -> {
                title = "悬浮窗搜题运行中（隐藏模式）"
                text = if (!QuizClickAccessibilityService.isEnabled(this)) {
                    "需先开启无障碍才能长按状态栏搜题"
                } else {
                    "长按状态栏搜题 · 通知栏快捷开关可添加"
                }
            }
            minimalMode -> {
                title = "悬浮窗搜题运行中（极简模式）"
                text = "点小灰球搜题 · 通知栏快捷开关可添加"
            }
            else -> {
                title = "悬浮窗搜题运行中"
                text = "点悬浮球搜题 · 通知栏快捷开关可添加"
            }
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(0, "关闭", stopPending)
        return builder.build()
    }

    private fun updateNotification() {
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun startAsForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ------------------------------------------------------------------ 屏幕尺寸 / 截屏

    private fun readScreenMetrics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            screenWidth = bounds.width()
            screenHeight = bounds.height()
            val bars = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())
            val nav = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
            statusBarHeight = bars.top
            navBarHeight = nav.bottom
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(dm)
            screenWidth = dm.widthPixels
            screenHeight = dm.heightPixels
        }
        if (screenWidth <= 0) screenWidth = resources.displayMetrics.widthPixels
        if (screenHeight <= 0) screenHeight = resources.displayMetrics.heightPixels
        if (statusBarHeight <= 0) {
            val id = resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) statusBarHeight = resources.getDimensionPixelSize(id)
        }
        if (statusBarHeight <= 0) statusBarHeight = dp(28f)
        if (navBarHeight <= 0) {
            val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
            if (id > 0) navBarHeight = resources.getDimensionPixelSize(id)
        }
        screenDensity = resources.displayMetrics.densityDpi.takeIf { it > 0 } ?: DisplayMetrics.DENSITY_DEVICE_STABLE
    }

    private fun startCapture(): Boolean {
        return try {
            val w = screenWidth
            val h = screenHeight
            val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
            imageReader = reader
            virtualDisplay = mediaProjection?.createVirtualDisplay(
                "kcb-quiz-capture",
                w, h, screenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                Handler(Looper.getMainLooper())
            )
            virtualDisplay != null
        } catch (e: Exception) {
            false
        }
    }

    /** 从 ImageReader 拿最新一帧并转 Bitmap（在 IO 线程调用）。 */
    private suspend fun captureScreenBitmap(): Bitmap? = withContext(Dispatchers.IO) {
        val reader = imageReader ?: return@withContext null
        // 丢弃隐藏悬浮球/横幅之前的旧帧
        try {
            while (true) {
                val old = reader.acquireLatestImage() ?: break
                old.close()
            }
        } catch (_: Exception) {
        }
        delay(140)
        var image: Image? = null
        for (i in 0 until 25) {
            image = try {
                reader.acquireLatestImage()
            } catch (_: Exception) {
                null
            }
            if (image != null) break
            delay(40)
        }
        val img = image ?: return@withContext null
        try {
            val plane = img.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * img.width
            val paddedWidth = img.width + rowPadding / pixelStride
            val padded = Bitmap.createBitmap(paddedWidth, img.height, Bitmap.Config.ARGB_8888)
            buffer.rewind()
            padded.copyPixelsFromBuffer(buffer)
            var bmp = if (paddedWidth != img.width) {
                Bitmap.createBitmap(padded, 0, 0, img.width, img.height).also { padded.recycle() }
            } else padded
            // 长边限制在 2000px 内，降低上传体积同时保留清晰文字
            val longest = max(bmp.width, bmp.height)
            if (longest > 2000) {
                val ratio = 2000f / longest
                val nw = (bmp.width * ratio).roundToInt().coerceAtLeast(1)
                val nh = (bmp.height * ratio).roundToInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }
            bmp
        } catch (e: Exception) {
            null
        } finally {
            runCatching { img.close() }
        }
    }

    private fun compressToJpeg(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
        return out.toByteArray()
    }

    // ------------------------------------------------------------------ 公共小工具

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun toast(text: String) {
        runCatching { Toast.makeText(this, text, Toast.LENGTH_SHORT).show() }
    }

    // 搜题期间的小加载条：直接显示在屏幕上方（不是 Toast，不抢焦点、不可点击），自动点击前会隐藏。
    private fun showLoadingIndicator() {
        if (stealthMode || loadingVisible) return
        try {
            val pill = TextView(this).apply {
                text = "正在搜题…"
                setTextColor(0xFFF2F5FF.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
                background = roundedGrayBackground(
                    dp(16f).toFloat(),
                    0xE03A3A3E.toInt(),
                    0x38FFFFFF,
                    dp(1f)
                )
            }
            val lp = WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = 0
                y = statusBarHeight + dp(10f)
            }
            windowManager.addView(pill, lp)
            loadingView = pill
            loadingVisible = true
        } catch (_: Exception) {
            loadingView = null
            loadingVisible = false
        }
    }

    private fun hideLoadingIndicator() {
        if (loadingVisible || loadingView != null) {
            loadingView?.let { runCatching { windowManager.removeView(it) } }
        }
        loadingView = null
        loadingVisible = false
    }

    private fun vibrateTap(view: View?) {
        runCatching { view?.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) }
    }

    // ------------------------------------------------------------------ 安装 / 移除 UI

    private fun installUi(): Boolean {
        if (stealthMode) {
            // 状态栏顶部会被系统状态栏窗口吃掉触摸，只有无障碍的 TYPE_ACCESSIBILITY_OVERLAY 能盖在它上面；
            // 所以隐藏模式的长按状态栏触发条放在 QuizClickAccessibilityService 里（需要开启无障碍）。
            // 不再弹 Toast：提示写在设置页说明与通知栏文案里；通知栏不提供「立即搜题」按钮。
            val ok = QuizClickAccessibilityService.showStealthStrip()
            if (!ok) {
                toast("隐藏模式需先开启无障碍服务，请重新开启后重试")
                return false
            }
            return true
        }
        return addBubble()
    }

    private fun removeBubble() {
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
        bubbleParams = null
    }

    private fun removeStatusStrip() {
        QuizClickAccessibilityService.hideStealthStrip()
        statusStrip?.let { runCatching { windowManager.removeView(it) } }
        statusStrip = null
        statusStripParams = null
    }

    private fun resetResultRefs() {
        resultView = null
        resultParams = null
        resultScroll = null
        answerView = null
        statusView = null
        retryView = null
        copyView = null
        selectionBar = null
        selectionAnswer = null
        selectedTextForCopy = ""
        resultBaseStatus = ""
        statusFlashSeq++
    }

    // ------------------------------------------------------------------ 自绘复制菜单（系统 ActionMode 在 Service 悬浮窗里不显示）

    private fun setupSelectionMenu(answer: SelectableAnswerTextView, card: LinearLayout, accentColor: Int) {
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
            background = roundedGrayBackground(dp(9f).toFloat(), 0x38FFFFFF, 0x00000000, 0)
            visibility = View.GONE
        }
        val copySelected = TextView(this).apply {
            text = "复制选中"
            setTextColor(accentColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(4f), dp(6f), dp(12f), dp(6f))
            isFocusable = false
            setOnClickListener { copySelectedText() }
        }
        val copyAll = TextView(this).apply {
            text = "复制全部"
            setTextColor(accentColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(4f), dp(6f), dp(6f), dp(6f))
            isFocusable = false
            setOnClickListener {
                copyAnswer()
                hideSelectionMenu()
            }
        }
        menu.addView(copySelected)
        menu.addView(copyAll)
        card.addView(menu, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(1f) })

        selectionBar = menu
        selectionAnswer = answer
        answer.onSelectionChangedListener = { hasSelection, selected ->
            if (hasSelection && selected.isNotEmpty()) {
                selectedTextForCopy = selected
                if (menu.visibility != View.VISIBLE) {
                    menu.visibility = View.VISIBLE
                }
            } else {
                selectedTextForCopy = ""
                if (menu.visibility == View.VISIBLE) menu.visibility = View.GONE
            }
        }
    }

    private fun copySelectedText() {
        val text = selectedTextForCopy
        if (text.isNotBlank()) {
            copyTextToClipboard(text, "搜题答案")
        } else {
            copyAnswer()
            hideSelectionMenu()
            return
        }
        flashResultStatus("已复制到剪贴板")
        hideSelectionMenu()
    }

    private fun hideSelectionMenu() {
        selectionBar?.visibility = View.GONE
        selectedTextForCopy = ""
    }

    private fun resetBannerRefs() {
        bannerOverlay = null
        bannerView = null
        bannerParams = null
        bannerAnswer = null
        bannerScroll = null
        bannerHint = null
        bannerStatus = ""
        bannerFlashSeq++
    }

    /** 设置变更（极简/隐藏模式切换）时实时重建界面；若正在搜题则结束后再重建。 */
    private suspend fun refreshStyle() {
        if (busy) {
            pendingStyleRefresh = true
            return
        }
        hideResultView()
        hideBannerInternal()
        hideLoadingIndicator()
        removeBubble()
        removeStatusStrip()
        resetResultRefs()
        resetBannerRefs()
        refreshModeFlags()
        installUi()
        updateNotification()
    }

    // ------------------------------------------------------------------ 悬浮球（普通/极简）

    @SuppressLint("ClickableViewAccessibility")
    private fun dragListener(
        view: View,
        params: WindowManager.LayoutParams,
        moveTarget: View = view
    ): View.OnTouchListener {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        return View.OnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) {
                        val maxX = (screenWidth - moveTarget.width).coerceAtLeast(0)
                        val maxY = (screenHeight - moveTarget.height).coerceAtLeast(0)
                        params.x = (startX + dx).roundToInt().coerceIn(0, maxX)
                        params.y = (startY + dy).roundToInt().coerceIn(0, maxY)
                        runCatching { windowManager.updateViewLayout(moveTarget, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) v.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    /**
     * 悬浮球专用触摸处理：拖动 / 单击搜题 / 长按（500ms）关闭悬浮窗搜题。
     * 与卡片标题栏的 [dragListener] 分开，避免默认参数与捕获变量在 R8 下被错误合并。
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun bubbleDragListener(
        view: View,
        params: WindowManager.LayoutParams
    ): View.OnTouchListener {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var longPressed = false
        var longPressRunnable: Runnable? = null
        val handler = Handler(Looper.getMainLooper())
        return View.OnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    longPressed = false
                    val r = Runnable {
                        if (!moved && !longPressed && !shuttingDown) {
                            longPressed = true
                            vibrateTap(bubbleView)
                            stopSelf()
                        }
                    }
                    longPressRunnable = r
                    handler.postDelayed(r, 500L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) {
                        longPressRunnable?.let { handler.removeCallbacks(it) }
                        val maxX = (screenWidth - view.width).coerceAtLeast(0)
                        val maxY = (screenHeight - view.height).coerceAtLeast(0)
                        params.x = (startX + dx).roundToInt().coerceIn(0, maxX)
                        params.y = (startY + dy).roundToInt().coerceIn(0, maxY)
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    longPressRunnable?.let { handler.removeCallbacks(it) }
                    if (!moved && !longPressed) v.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    longPressRunnable?.let { handler.removeCallbacks(it) }
                    true
                }
                else -> false
            }
        }
    }

    private fun addBubble(): Boolean {
        val size = dp(if (minimalMode) 32f else 44f)
        val bubble = MagnifierBubbleView(this, minimalMode)
        val params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth - size - dp(8f)).coerceAtLeast(0)
            y = (screenHeight * 0.34f).roundToInt()
        }
        bubble.setOnClickListener { onBubbleTapped() }
        bubble.setOnTouchListener(bubbleDragListener(bubble, params))
        return try {
            windowManager.addView(bubble, params)
            bubbleView = bubble
            bubbleParams = params
            true
        } catch (e: Exception) {
            false
        }
    }

    internal fun triggerStealthSearch() {
        if (busy || shuttingDown) return
        if (SolverPrefs.getApiKey(this).isBlank()) {
            serviceScope.launch {
                showBanner("未填写 DeepSeek API Key。\n请打开「悬浮窗搜题」填写后重试。")
            }
            return
        }
        serviceScope.launch { captureAndSolve() }
    }

    // ------------------------------------------------------------------ 答案窗（普通）

    private fun buildNormalResultView() {
        val cardWidth = min(screenWidth - dp(24f), dp(354f)).coerceAtLeast(dp(220f))
        val params = WindowManager.LayoutParams(
            cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // 去掉 NOT_FOCUSABLE：可聚焦的悬浮窗才能弹出系统的文字选中/复制 ActionMode
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth - cardWidth) / 2
            y = dp(86f)
        }
        resultParams = params

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15f), dp(11f), dp(15f), dp(10f))
            background = GradientDrawable().apply {
                cornerRadius = dp(20f).toFloat()
                // 普通模式答案窗：略微透明（约 80% 不透明），可透出下方页面
                setColor(0xCC1A2133.toInt())
                setStroke(dp(1f), 0x38FFFFFF)
            }
            elevation = dp(10f).toFloat()
            isFocusable = true
            isFocusableInTouchMode = true
        }

        // 标题栏（可拖动卡片）
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(2f))
        }
        val dot = TextView(this).apply {
            text = "●"
            setTextColor(0xFF9DBBFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            setPadding(0, 0, dp(6f), 0)
        }
        val title = TextView(this).apply {
            text = "搜题"
            setTextColor(0xFFF2F5FF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val status = TextView(this).apply {
            text = "准备中…"
            setTextColor(0xFFAAB6D3.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 2
            setPadding(dp(8f), 0, dp(6f), 0)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
        val close = TextView(this).apply {
            text = "✕"
            setTextColor(0xFFD6DEF5.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(2f), dp(4f), dp(6f))
            contentDescription = "关闭答案，回到悬浮球"
            setOnClickListener { closeResult() }
        }
        header.addView(dot)
        header.addView(title)
        header.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(close)
        // 标题栏负责拖动，但移动的必须是根卡片（不能把 WindowManager.LayoutParams 设到子 View）
        header.setOnTouchListener(dragListener(header, params, card))
        card.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 答案区（可滚动，最高约 300dp；可选中复制）
        val scroll = MaxHeightScrollView(this, dp(300f)).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4f) }
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val answer = SelectableAnswerTextView(this).apply {
            setTextColor(0xFFF2F5FF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setLineSpacing(dp(3f).toFloat(), 1f)
            setTextIsSelectable(true)
            isFocusable = true
            isFocusableInTouchMode = true
            setText("正在准备…", TextView.BufferType.SPANNABLE)
            // 预留左右/底部空间画选区两端手柄（圆点挂在文字行底下方）
            setPadding(dp(9f), dp(6f), dp(9f), dp(24f))
            handleColor = 0xFFAFC6FF.toInt()
        }
        scroll.addView(answer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(scroll)

        // 底部操作
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2f), 0, 0)
        }
        val retry = TextView(this).apply {
            text = "↻ 重拍"
            setTextColor(0xFFAFC6FF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(9f), dp(14f), dp(5f))
            setOnClickListener { retryCapture() }
        }
        val copy = TextView(this).apply {
            text = "复制答案"
            setTextColor(0xFFAFC6FF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(9f), dp(10f), dp(5f))
            setOnClickListener { copyAnswer() }
        }
        val hint = TextView(this).apply {
            text = "长按选字"
            setTextColor(0xFF7E8AA8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            gravity = Gravity.END
        }
        footer.addView(retry)
        footer.addView(copy)
        footer.addView(hint, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setupSelectionMenu(answer, card, 0xFFAFC6FF.toInt())

        answerView = answer
        statusView = status
        resultScroll = scroll
        retryView = retry
        copyView = copy
        resultView = card
    }

    // ------------------------------------------------------------------ 答案窗（极简模式）

    private fun buildMinimalResultView() {
        val maxWidth = dp(286f)
        val params = WindowManager.LayoutParams(
            dp(200f), ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth - dp(200f)) / 2
            y = dp(84f)
        }
        resultParams = params

        // 外层竖向：第一行是「答案 + 重拍/关闭图标」，长按选中后下面出现「复制选中/复制全部」菜单
        val card = MinimalCardLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13f), dp(10f), dp(4f), dp(9f))
            background = roundedGrayBackground(
                dp(18f).toFloat(),
                0xCC3A3A3E.toInt(),
                0x40FFFFFF,
                dp(1f)
            )
            elevation = dp(6f).toFloat()
            isFocusable = true
            isFocusableInTouchMode = true
        }
        // 边距区域可拖动；答案文字/图标子 View 的触摸不被抢走（长按选中由 SelectableAnswerTextView 处理）
        val drag = dragListener(card, params, card)
        card.touchHandler = { ev -> drag.onTouch(card, ev) }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val scroll = MaxHeightScrollView(this, dp(176f)).apply {
            // 固定一个较窄的文本区宽度（130dp）：既让极简卡片保持小巧，又让 TextView 像普通窗一样有足够布局宽度，
            // 避免 wrap_content 恰好等于文字宽度时长按选词不生效（实测安卓 TextView 的选区问题）。
            layoutParams = LinearLayout.LayoutParams(dp(130f), ViewGroup.LayoutParams.WRAP_CONTENT)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val answer = SelectableAnswerTextView(this).apply {
            setTextColor(0xFFF7F7F8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setLineSpacing(dp(2.5f).toFloat(), 1f)
            setTextIsSelectable(true)
            isFocusable = true
            isFocusableInTouchMode = true
            setText("…", TextView.BufferType.SPANNABLE)
            // 预留空间画选区两端手柄
            setPadding(dp(9f), dp(6f), dp(9f), dp(24f))
            handleColor = 0xFFE8E8EA.toInt()
        }
        scroll.addView(answer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val iconCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val retake = GlyphIconView(this, GlyphIconView.Glyph.REFRESH, glyphSizeDp = 16f, touchSizeDp = 28f).apply {
            contentDescription = "重拍"
            setOnClickListener { retryCapture() }
        }
        val close = GlyphIconView(this, GlyphIconView.Glyph.CLOSE, glyphSizeDp = 16f, touchSizeDp = 28f).apply {
            contentDescription = "关闭"
            setOnClickListener { closeResult() }
        }
        iconCol.addView(retake)
        iconCol.addView(close)
        row.addView(scroll)
        // 用 WRAP_CONTENT（不能用 MATCH_PARENT：父 row 是 wrap_content，会导致图标被裁切）
        row.addView(iconCol, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(2f)
        })
        card.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setupSelectionMenu(answer, card, 0xFFE8E8EA.toInt())

        // 极简模式也不弹 Toast：自动点击结果 / 复制成功等提示直接显示在卡片底部（有内容时才显示，不占位）
        val minStatus = TextView(this).apply {
            setTextColor(0xE0FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setLineSpacing(dp(1.5f).toFloat(), 1f)
            setPadding(dp(2f), dp(3f), dp(4f), dp(1f))
            maxLines = 4
            visibility = View.GONE
        }
        card.addView(minStatus, LinearLayout.LayoutParams(dp(160f), ViewGroup.LayoutParams.WRAP_CONTENT))

        answerView = answer
        statusView = minStatus
        resultScroll = scroll
        retryView = retake
        copyView = null
        resultView = card
    }

    private fun ensureResultView() {
        if (resultView != null) return
        if (minimalMode) buildMinimalResultView() else buildNormalResultView()
    }

    /** 极简卡片宽度按答案文本 wrap（最大 286dp），让短答案的窗口尽可能小。 */
    private fun applyMinimalSize() {
        val view = resultView ?: return
        val params = resultParams ?: return
        val maxW = dp(286f)
        try {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val w = view.measuredWidth.coerceIn(dp(96f), maxW)
            val h = view.measuredHeight
            params.width = w
            params.x = params.x.coerceIn(0, (screenWidth - w).coerceAtLeast(0))
            params.y = params.y.coerceIn(0, (screenHeight - h).coerceAtLeast(0))
            if (resultVisible) runCatching { windowManager.updateViewLayout(view, params) }
        } catch (_: Exception) {
        }
    }

    private fun showResultView() {
        ensureResultView()
        val view = resultView ?: return
        if (minimalMode) applyMinimalSize()
        if (!resultVisible) {
            try {
                windowManager.addView(view, resultParams)
                resultVisible = true
            } catch (e: Exception) {
                toast("显示答案悬浮窗失败")
                return
            }
        }
        bubbleView?.visibility = View.GONE
        runCatching { view.requestFocus() }
    }

    private fun hideResultView() {
        hideSelectionMenu()
        if (resultVisible) {
            runCatching { windowManager.removeView(resultView) }
            resultVisible = false
        }
    }

    private fun setResult(status: String, answer: String) {
        ensureResultView()
        hideSelectionMenu()
        resultBaseStatus = status
        statusFlashSeq++
        applyResultStatus(status)
        answerView?.text = answer
        resultScroll?.scrollTo(0, 0)
        showResultView()
    }

    private fun applyResultStatus(text: String) {
        val view = statusView ?: return
        if (text.isBlank()) {
            view.text = ""
            view.visibility = View.GONE
        } else {
            view.text = text
            view.visibility = View.VISIBLE
        }
    }

    /** 复制成功等临时提示直接显示在悬浮窗状态位置，1.8 秒后恢复自动点击状态；不弹 Toast。 */
    private fun flashResultStatus(text: String) {
        if (statusView == null) return
        val seq = ++statusFlashSeq
        applyResultStatus(text)
        serviceScope.launch {
            delay(1800)
            if (seq == statusFlashSeq) applyResultStatus(resultBaseStatus)
        }
    }

    private fun closeResult() {
        autoClickAbort = true
        hideResultView()
        if (!stealthMode) {
            bubbleView?.visibility = View.VISIBLE
            bubbleView?.alpha = 1f
        }
    }

    private fun copyAnswer() {
        val text = answerView?.text?.toString().orEmpty()
        if (text.isBlank()) return
        if (copyTextToClipboard(text, "搜题答案")) {
            flashResultStatus("已复制到剪贴板")
        } else {
            flashResultStatus("复制失败，请重试")
        }
    }

    private fun copyTextToClipboard(text: String, label: String): Boolean {
        return runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        }.getOrDefault(false)
    }

    private fun retryCapture() {
        if (busy) return
        serviceScope.launch { captureAndSolve() }
    }

    // ------------------------------------------------------------------ 隐藏模式：底部横幅

    private fun ensureBanner() {
        if (bannerOverlay != null) return
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            // 点击横幅以外区域 → 隐藏横幅
            setOnClickListener { hideBanner() }
        }
        val params = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        bannerParams = params

        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(11f), dp(16f), dp(8f))
            background = roundedGrayBackground(
                dp(18f).toFloat(),
                0xD83A3A3E.toInt(),
                0x42FFFFFF,
                dp(1f)
            )
            elevation = dp(8f).toFloat()
            isClickable = true
            setOnClickListener { copyBannerAnswer() }
        }
        val scroll = MaxHeightScrollView(this, dp(176f)).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        // 横幅内轻点（未滑动）→ 复制；上下滑动 → 正常滚动，不触发复制
        val bannerSlop = ViewConfiguration.get(this).scaledTouchSlop
        var bannerDownX = 0f
        var bannerDownY = 0f
        var bannerMoved = false
        scroll.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bannerDownX = ev.rawX
                    bannerDownY = ev.rawY
                    bannerMoved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(ev.rawX - bannerDownX) > bannerSlop || abs(ev.rawY - bannerDownY) > bannerSlop) {
                        bannerMoved = true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!bannerMoved) copyBannerAnswer()
                }
                MotionEvent.ACTION_CANCEL -> bannerMoved = true
            }
            false // 交给 ScrollView 自己处理滚动
        }
        val answer = TextView(this).apply {
            setTextColor(0xFFF7F7F8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setLineSpacing(dp(2.5f).toFloat(), 1f)
            text = "…"
            setPadding(0, 0, 0, dp(3f))
        }
        scroll.addView(answer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val hint = TextView(this).apply {
            text = "轻点复制 · 点其他区域隐藏"
            setTextColor(0xA8FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            gravity = Gravity.END
        }
        banner.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        banner.addView(hint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            leftMargin = dp(12f)
            rightMargin = dp(12f)
            // 横幅放在最底下（避开手势导航条一点）
            bottomMargin = navBarHeight + dp(10f)
        }
        root.addView(banner, lp)
        bannerOverlay = root
        bannerView = banner
        bannerAnswer = answer
        bannerScroll = scroll
        bannerHint = hint
    }

    private fun showBanner(text: String, status: String = "") {
        ensureBanner()
        val overlay = bannerOverlay ?: return
        bannerAnswer?.text = text
        bannerScroll?.scrollTo(0, 0)
        bannerStatus = status.removePrefix("答案如下 · ")
        bannerFlashSeq++
        updateBannerHint()
        if (!bannerVisible) {
            try {
                windowManager.addView(overlay, bannerParams)
                bannerVisible = true
            } catch (e: Exception) {
                toast("显示答案横幅失败")
                return
            }
        }
        QuizClickAccessibilityService.setStealthStripVisible(false)
        bubbleView?.visibility = View.GONE
    }

    /** 横幅底部提示行：「自动点击状态 · 轻点复制 · 点其他区域隐藏」；复制反馈临时显示后恢复。 */
    private fun updateBannerHint(flash: String? = null) {
        val hint = bannerHint ?: return
        val tail = "轻点复制 · 点其他区域隐藏"
        hint.text = when {
            flash != null -> "$flash · $tail"
            bannerStatus.isNotBlank() -> "$bannerStatus · $tail"
            else -> tail
        }
    }

    private fun flashBannerStatus(text: String) {
        if (bannerHint == null) return
        val seq = ++bannerFlashSeq
        updateBannerHint(text)
        serviceScope.launch {
            delay(1800)
            if (seq == bannerFlashSeq && bannerVisible) updateBannerHint()
        }
    }

    private fun hideBannerInternal() {
        if (bannerVisible) {
            runCatching { windowManager.removeView(bannerOverlay) }
            bannerVisible = false
        }
    }

    private fun hideBanner() {
        hideBannerInternal()
        if (stealthMode && isRunning && !busy && !shuttingDown) {
            QuizClickAccessibilityService.setStealthStripVisible(true)
        }
    }

    private fun copyBannerAnswer() {
        val text = bannerAnswer?.text?.toString().orEmpty()
        if (text.isBlank()) return
        if (copyTextToClipboard(text, "搜题答案")) {
            flashBannerStatus("已复制到剪贴板")
        } else {
            flashBannerStatus("复制失败，请重试")
        }
    }

    // ------------------------------------------------------------------ 搜题主流程

    private fun onBubbleTapped() {
        if (busy) return
        vibrateTap(bubbleView)
        val key = SolverPrefs.getApiKey(this)
        if (key.isBlank()) {
            setResult(
                "需要 API 密钥",
                "未填写 DeepSeek API Key。\n请在 App 设置中填写后再试。"
            )
            return
        }
        serviceScope.launch { captureAndSolve() }
    }

    private data class ClickOutcome(
        val attempted: Boolean,
        val groups: List<List<String>>,
        val clickedCount: Int,
        val totalCount: Int,
        val failureDetail: String?,
        val reason: String
    )

    private suspend fun captureAndSolve() {
        if (busy) return
        busy = true
        autoClickAbort = false
        try {
            // 先把自己所有可见 UI 藏起来（横幅/答案窗/悬浮球/触发条），保证截图干净
            hideLoadingIndicator()
            hideBannerInternal()
            hideResultView()
            bubbleView?.visibility = View.GONE
            QuizClickAccessibilityService.setStealthStripVisible(false)
            delay(260)

            val bitmap = captureScreenBitmap()
            if (bitmap == null) {
                showFailure("未取到屏幕画面，请重试。")
                return
            }
            val shotW = bitmap.width
            val shotH = bitmap.height
            val jpeg = withContext(Dispatchers.IO) { compressToJpeg(bitmap) }
            runCatching { bitmap.recycle() }
            android.util.Log.i("KcbSolver", "capture ${shotW}x${shotH}, jpeg=${jpeg.size} bytes")
            // 仅 debug 包保留最近一张截图到 cache，便于核对截屏内容；release 包不落盘。
            if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                runCatching { java.io.File(cacheDir, "solver_last_capture.jpg").writeBytes(jpeg) }
            }
            if (jpeg.isEmpty()) {
                showFailure("截图处理失败，请重试。")
                return
            }

            // 搜题过程中不显示答案窗；只在屏幕上方显示一个小加载条（隐藏模式不显示任何悬浮窗）
            showLoadingIndicator()
            val key = SolverPrefs.getApiKey(this)
            val thinking = SolverPrefs.getThinking(this)
            val webSearch = SolverPrefs.isWebSearch(this)
            val detailed = SolverPrefs.isDetailed(this)
            val answer = solverClient.solve(jpeg, key, thinking, webSearch, detailed) { stage ->
                runOnMain { if (loadingVisible) (loadingView as? TextView)?.text = stage }
            }

            // 自动点击已与搜题合并：拿到答案 →（若没有可用点击目标，第二次轻量判断）→ 立即点击 → 再显示答案。
            // 支持多题 + 混合题型：clickGroups 只列选择/判断题；clickNumbers 给出对应题号。
            var groups = answer.clickGroups
            var clickNumbers = if (answer.clickNumbers.size == groups.size) answer.clickNumbers else emptyList()
            val autoWanted = SolverPrefs.isAutoClick(this) &&
                QuizClickAccessibilityService.isEnabled(this) &&
                QuizClickAccessibilityService.instance != null
            if (groups.isEmpty() && autoWanted) {
                val detected = try {
                    solverClient.detectClickTargets(jpeg, key, answer.display)
                } catch (e: Exception) {
                    ClickAnswer()
                }
                groups = detected.groups
                clickNumbers = detected.numbers
            }
            hideLoadingIndicator()
            // 多题时优先用 groups 里显式给的题号 q；没有就从答案文本提取题号（如 "9.D 11.BCD 12.ACD"，
            // 混合题型会跳过填空/简答的题号），让无障碍按题号锚点精确映射到对应题块。
            val questionNumbers = when {
                clickNumbers.size == groups.size && clickNumbers.any { it.isNotBlank() } -> clickNumbers
                groups.isEmpty() -> emptyList()
                else -> SolverResponseParser.answerQuestionNumbers(answer.display, groups.size)
            }
            val outcome = performAutoClick(groups, questionNumbers)
            showFinalAnswer(answer.display, outcome)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SolverException) {
            hideLoadingIndicator()
            showFailure(e.message ?: "请求失败，请重试")
        } catch (e: Exception) {
            hideLoadingIndicator()
            showFailure("搜索失败：${e.message?.take(60) ?: "请重试"}")
        } finally {
            hideLoadingIndicator()
            busy = false
            if (pendingStyleRefresh && !shuttingDown) {
                pendingStyleRefresh = false
                serviceScope.launch { refreshStyle() }
            }
        }
    }

    /**
     * 按题分组立即模拟点击：
     *  - 单题：直接点（单选/多选/判断）；
     *  - 多题：按屏幕从上到下的题目顺序，一题一组逐个点击（支持多选）；
     *  - 某个目标找不到时其余仍会点，并在状态里说明失败的是第几题/哪个选项。
     */
    private suspend fun performAutoClick(
        groups: List<List<String>>,
        questionNumbers: List<String> = emptyList()
    ): ClickOutcome {
        val expected = groups.sumOf { it.size }
        if (groups.isEmpty()) {
            val reason = when {
                !SolverPrefs.isAutoClick(this) -> "disabled"
                !QuizClickAccessibilityService.isEnabled(this) || QuizClickAccessibilityService.instance == null -> "no_a11y"
                else -> "none"
            }
            return ClickOutcome(false, emptyList(), 0, 0, null, reason)
        }
        if (!SolverPrefs.isAutoClick(this)) return ClickOutcome(false, groups, 0, expected, null, "disabled")
        if (!QuizClickAccessibilityService.isEnabled(this) || QuizClickAccessibilityService.instance == null) {
            return ClickOutcome(false, groups, 0, expected, null, "no_a11y")
        }
        delay(110)
        val plan = QuizClickAccessibilityService.planGroupClicks(groups, questionNumbers)
        var clicked = 0
        val details = ArrayList<String>()
        val multi = groups.size > 1
        for (gi in plan.indices) {
            val row = plan[gi]
            if (row.isNotEmpty() && row.all { it.bounds == null }) {
                // 整组都找不到（常见于多选/多题某题选项被屏幕裁掉、或题号对不上）：
                // 跳过整题而不是只点一部分、更不回退点上一题；提示明确说明，避免被误认为已点。
                details.add(
                    when {
                        multi -> "第${gi + 1}题选项不完整或未找到，已跳过（避免误点）"
                        row.size > 1 -> "选项不完整或未找到，已跳过（避免误点）"
                        else -> "未找到 ${row[0].token}"
                    }
                )
                continue
            }
            for (item in row) {
                if (autoClickAbort || shuttingDown) break
                val b = item.bounds
                if (b == null) {
                    details.add(if (multi) "第${gi + 1}题未找到 ${item.token}" else "未找到 ${item.token}")
                    continue
                }
                val ok = try {
                    QuizClickAccessibilityService.dispatchClickAt(b.centerX().toFloat(), b.centerY().toFloat())
                } catch (e: Exception) {
                    false
                }
                if (ok) clicked++ else details.add(if (multi) "第${gi + 1}题点击 ${item.token} 失败" else "点击 ${item.token} 失败")
                delay(420)
            }
            if (autoClickAbort || shuttingDown) break
            if (gi < plan.size - 1) delay(120)
        }
        if ((autoClickAbort || shuttingDown) && clicked < expected) details.add("已取消点击")
        val detail = when {
            details.isEmpty() -> null
            else -> details.distinct().joinToString("；")
        }
        return ClickOutcome(true, groups, clicked, expected, detail, "clicked")
    }

    private fun groupLabel(group: List<String>): String =
        if (group.size <= 1) group.joinToString("") else group.joinToString("、")

    private fun autoClickStatusText(groups: List<List<String>>, outcome: ClickOutcome): String {
        val total = outcome.totalCount
        val multi = groups.size > 1
        return when {
            outcome.attempted -> when {
                outcome.clickedCount >= total && outcome.failureDetail == null -> {
                    if (multi) {
                        "已自动选择 ${groups.size} 题：" + groups.joinToString(" / ") { groupLabel(it) }
                    } else {
                        "已自动选择 " + groupLabel(groups.firstOrNull().orEmpty())
                    }
                }
                outcome.clickedCount > 0 -> {
                    val extra = outcome.failureDetail?.let { "；$it" } ?: ""
                    "已自动选择 ${outcome.clickedCount}/$total 个选项$extra，其余请手动点击"
                }
                else -> {
                    val miss = outcome.failureDetail ?: if (multi) "未找到选项" else "未找到选项 ${groupLabel(groups.firstOrNull().orEmpty())}"
                    "$miss，请手动点击"
                }
            }
            outcome.reason == "disabled" -> "答案如下 · 自动点击已关闭"
            outcome.reason == "no_a11y" -> "答案如下 · 未开启无障碍，未自动选择"
            else -> "答案如下 · 未识别为可自动点击的选择题"
        }
    }

    private suspend fun showFinalAnswer(display: String, outcome: ClickOutcome) {
        val status = autoClickStatusText(outcome.groups, outcome)
        if (stealthMode) {
            // 隐藏模式：不显示任何悬浮窗/卡片，只在屏幕底部弹半透明横幅；自动点击结果写在横幅底部提示行里（不弹 Toast）
            showBanner(display, status)
            return
        }
        ensureResultView()
        hideSelectionMenu()
        resultBaseStatus = status
        statusFlashSeq++
        answerView?.text = display
        applyResultStatus(status)
        resultScroll?.scrollTo(0, 0)
        showResultView()
    }

    private fun showFailure(message: String) {
        hideLoadingIndicator()
        if (stealthMode) {
            showBanner("搜题失败：$message\n长按状态栏可重试", "")
            return
        }
        setResult(
            "请求失败",
            "$message\n\n点「重拍」重试；极简模式点左侧 ↻ 重拍，右侧 × 关闭。"
        )
    }

    /**
     * 隐藏模式的状态栏触发条接管了状态栏触摸，需要自己把「下拉」转发成展开通知栏：
     * 先尝试 StatusBarManager 的隐藏方法（EXPAND_STATUS_BAR 权限），失败且无障碍可用时用全局动作。
     */
    internal fun expandNotificationShade() {
        var ok = false
        try {
            val sbm: Any? = getSystemService(Context.STATUS_BAR_SERVICE)
            if (sbm != null) {
                val m = sbm.javaClass.getMethod("expandNotificationsPanel")
                m.invoke(sbm)
                ok = true
            }
        } catch (_: Exception) {
        }
        if (!ok) {
            val svc = QuizClickAccessibilityService.instance
            if (svc != null) {
                runCatching {
                    svc.performGlobal(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                }
            }
        }
    }

    internal fun collapseNotificationShade() {
        try {
            val sbm: Any? = getSystemService(Context.STATUS_BAR_SERVICE)
            if (sbm != null) {
                val m = sbm.javaClass.getMethod("collapsePanels")
                m.invoke(sbm)
            }
        } catch (_: Exception) {
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else Handler(Looper.getMainLooper()).post(block)
    }

    override fun onDestroy() {
        shuttingDown = true
        isRunning = false
        if (instance === this) instance = null
        serviceScope.cancel()
        hideLoadingIndicator()
        hideResultView()
        hideBannerInternal()
        removeBubble()
        removeStatusStrip()
        resetResultRefs()
        resetBannerRefs()
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        val projection = mediaProjection
        mediaProjection = null
        runCatching { projection?.stop() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { stopForeground(true) }
        }
        super.onDestroy()
    }
}
