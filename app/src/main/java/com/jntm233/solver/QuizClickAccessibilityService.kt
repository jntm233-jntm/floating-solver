package com.jntm233.solver

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * 「选择题自动点击」无障碍服务：
 *  - 搜题完成后，根据 AI 给出的点击目标（A-F 选项字母，或判断题的「对/错」），
 *    在本机当前窗口的节点树里找到对应选项并模拟一次点击；
 *  - 支持 WebView/H5 常见的 DOM 节点、React Native/原生列表；会扫描当前活动窗口及其他可交互窗口；
 *  - 只做按需查询 + 单点手势，不保存/上传页面内容；用户可在系统无障碍设置随时关闭。
 */
class QuizClickAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: QuizClickAccessibilityService? = null
            private set

        /** 检查系统无障碍里是否已开启本服务。 */
        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, QuizClickAccessibilityService::class.java)
            val enabled = try {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                )
            } catch (e: Exception) {
                null
            } ?: return false
            // 系统设置里仍勾选但服务未真正连接时（升级/强制停止后常见），不能算可用
            val listed = enabled.split(':').any { item ->
                val cn = ComponentName.unflattenFromString(item.trim())
                cn != null && cn.packageName == expected.packageName && cn.className == expected.className
            }
            return listed && instance != null
        }

        /** 模拟点击目标：A-F 或 对/错；成功派发手势返回 true。需在主线程调用。 */
        fun tapTarget(target: String): Boolean = instance?.tapTargetInternal(target) ?: false

        /** 兼容旧调用名。 */
        fun tapOption(letter: String): Boolean = tapTarget(letter)

        // ----- 隐藏模式：状态栏透明触发条（TYPE_ACCESSIBILITY_OVERLAY 才能盖在系统状态栏之上收到触摸）-----
        fun showStealthStrip(): Boolean = instance?.showStripInternal() ?: false
        fun hideStealthStrip() { instance?.hideStripInternal() }
        fun setStealthStripVisible(visible: Boolean) { instance?.setStripVisibleInternal(visible) }

        /**
         * 多题自动点击规划：按题分组（groups）把每个目标（A-F / 对 / 错）解析为要点击的屏幕坐标。
         * 返回与 groups 同形状的计划；某目标找不到时 bounds=null（其余仍会点）。
         */
        fun planGroupClicks(
            groups: List<List<String>>,
            questionNumbers: List<String> = emptyList()
        ): List<List<ClickPlanItem>> {
            val svc = instance
            if (svc == null) {
                return groups.map { g -> g.map { ClickPlanItem(it, null) } }
            }
            return try {
                svc.planGroupClicksInternal(groups, questionNumbers)
            } catch (e: Exception) {
                android.util.Log.e("KcbSolver", "auto-click plan failed", e)
                groups.map { g -> g.map { ClickPlanItem(it, null) } }
            }
        }

        fun dispatchClickAt(x: Float, y: Float): Boolean = instance?.dispatchTap(x, y) ?: false
    }

    private var stealthStrip: View? = null
    private var stripDownX = 0f
    private var stripDownY = 0f
    private var stripMoved = false
    private var stripSwipeHandled = false
    private var stripLongPressed = false
    private var stripLongPressRunnable: Runnable? = null
    private val stripHandler = Handler(Looper.getMainLooper())

    /** 供隐藏模式使用：无障碍可用时通过全局动作展开通知栏/收起（不依赖隐藏 API）。 */
    fun performGlobal(action: Int): Boolean = try {
        performGlobalAction(action)
    } catch (e: Exception) {
        false
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 只按需查询当前窗口，不记录任何事件内容
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        hideStripInternal()
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 隐藏模式：状态栏透明触发条

    private fun statusBarHeightPx(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        var h = if (id > 0) resources.getDimensionPixelSize(id) else 0
        if (h <= 0) {
            val dm = resources.displayMetrics
            h = (dm.density * 28f).toInt()
        }
        return h
    }

    private fun showStripInternal(): Boolean {
        if (stealthStrip != null) {
            setStripVisibleInternal(true)
            return true
        }
        return try {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val density = resources.displayMetrics.density
            val h = statusBarHeightPx() + (4f * density).toInt()
            val strip = FrameLayout(this).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                isClickable = true
                contentDescription = "隐藏模式：长按状态栏搜题"
                setOnTouchListener { _, ev -> handleStripTouch(ev) }
            }
            val params = WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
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
            wm.addView(strip, params)
            stealthStrip = strip
            true
        } catch (e: Exception) {
            android.util.Log.w("KcbSolver", "stealth strip add failed: ${e.message}")
            false
        }
    }

    private fun hideStripInternal() {
        stripHandler.removeCallbacksAndMessages(null)
        stealthStrip?.let { v ->
            runCatching { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(v) }
        }
        stealthStrip = null
    }

    private fun setStripVisibleInternal(visible: Boolean) {
        val v = stealthStrip ?: return
        v.visibility = if (visible) View.VISIBLE else View.GONE
    }

    /**
     * 隐藏模式状态栏透明触发条：
     *  - 长按（约 0.5 秒）状态栏顶部 → 触发搜题（取代旧的双击）；
     *  - 下拉 → 展开通知栏 / 快捷设置，上滑 → 收起；
     *  - 短按/轻点不做任何事（不会误触发，也不会展开通知）。
     */
    private fun handleStripTouch(ev: MotionEvent): Boolean {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stripDownX = ev.rawX
                stripDownY = ev.rawY
                stripMoved = false
                stripSwipeHandled = false
                stripLongPressed = false
                stripLongPressRunnable?.let { stripHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    if (!stripMoved && !stripSwipeHandled && !stripLongPressed && stealthStrip != null) {
                        stripLongPressed = true
                        android.util.Log.i("KcbSolver", "a11y strip long press -> trigger search")
                        QuestionOverlayService.notifyStealthLongPress()
                    }
                }
                stripLongPressRunnable = runnable
                stripHandler.postDelayed(runnable, ViewConfiguration.getLongPressTimeout() + 40L)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - stripDownX
                val dy = ev.rawY - stripDownY
                if (!stripMoved && (abs(dx) > slop || abs(dy) > slop)) {
                    stripMoved = true
                    stripLongPressRunnable?.let { stripHandler.removeCallbacks(it) }
                }
                if (stripMoved && !stripSwipeHandled) {
                    if (dy > slop) {
                        // 下拉 → 展开通知栏（保持状态栏下拉可用）
                        stripSwipeHandled = true
                        QuestionOverlayService.notifyStealthSwipeDown()
                        setStripVisibleInternal(false)
                        stripHandler.postDelayed({
                            val running = QuestionOverlayService.isRunning &&
                                SolverPrefs.isStealth(this@QuizClickAccessibilityService)
                            if (running) setStripVisibleInternal(true)
                        }, 1400)
                    } else if (dy < -slop) {
                        // 上滑 → 收起通知栏
                        stripSwipeHandled = true
                        QuestionOverlayService.notifyStealthSwipeUp()
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                stripLongPressRunnable?.let { stripHandler.removeCallbacks(it) }
                // 到抬起时还没到长按阈值、且没有滑动：只算轻点，不触发任何动作
                stripLongPressed = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                stripLongPressRunnable?.let { stripHandler.removeCallbacks(it) }
                stripMoved = true
                stripLongPressed = false
                return true
            }
            else -> return false
        }
    }

    /**
     * 选项候选：
     *  - bounds：最像整行选项的点击区域（可点击父容器 / 行级容器）；
     *  - own：实际匹配到文字的节点自身边界（如选项字母圆点 "A" 的小框，或整行文字框）。
     * 点击时优先点 own 的中心（字母圆点 / 选项文字本身一定在选项可点击区域内），
     * 避免父容器中心落在两行之间的空隙或别的选项上——真机「有时点击位置错误」主要来自这里。
     */
    private data class Candidate(
        val bounds: Rect,
        val own: Rect,
        val score: Int,
        val rootPkg: String,
        val token: String,
        /** 横向同一行多选项（例如便签里 "A.对    B.错"）时，按字符位置估算出的精确点击点。 */
        val tap: Rect? = null
    )

    /** 题号锚点：屏幕上可见的「9.[单选题]」「11. [多选题]」等题目标题的位置。 */
    private data class QAnchor(val number: String, val top: Int)

    /** 横向同一行里识别 A. / B. / C. / D. 等选项标记（如便签里的 "A.对    B.错"）。 */
    private data class InlineTap(val tap: Rect, val lineRect: Rect)

    private val INLINE_OPTION_MARKER = Regex(
        "(?:^|(?<=[\\s；;|｜]))[（(]?([A-Fa-f])\\s*[.、．:：)）]"
    )

    /** 一行里只有两个判断选项词（如 "对    错" / "✓    x" / "正确  错误"）；用于便签式横向判断题。 */
    private val INLINE_JUDGE_TOKEN = Regex("(?:^|(?<=[\\s/|｜、，,]))(对|错|正确|错误|不正确|√|✓|✔|×|✗|✘|[xX])(?=$|[\\s/|｜、，,])")

    // 题号只接受「15. / 15、/ 15) / 第15题」这类，不接受 22:31 这样的时间，避免把状态栏/计时器当题号
    private val QUESTION_NUMBER = Regex("^\\s*(?:第\\s*)?(\\d{1,3})\\s*(?:题\\s*[.、．:：]?|[.、．)）])(?!\\d)")

    private fun tapTargetInternal(targetRaw: String): Boolean {
        val target = normalizeTarget(targetRaw)
        if (target.isEmpty()) return false
        val isLetter = target.length == 1 && target[0] in 'A'..'F'
        val isJudge = target == "对" || target == "错"
        if (!isLetter && !isJudge) return false

        val roots = collectRoots()
        if (roots.isEmpty()) {
            android.util.Log.w("KcbSolver", "auto-click[$target]: no accessible window root")
            return false
        }
        val candidates = mutableListOf<Candidate>()
        for ((pkg, root) in roots) {
            try {
                collect(root, target, isLetter, 0, pkg, candidates)
            } catch (e: Exception) {
                android.util.Log.w("KcbSolver", "auto-click[$target]: collect failed ${e.message}")
            }
        }
        val best = candidates.maxByOrNull { it.score }
        if (best == null) {
            val sample = roots.joinToString("|") { (pkg, root) -> "$pkg:${safeTexts(root).take(40)}" }
            android.util.Log.i("KcbSolver", "auto-click[$target]: no option node; roots=${roots.size} sample=$sample")
            return false
        }
        val tap = tapRect(best)
        val x = tap.centerX().toFloat()
        val y = tap.centerY().toFloat()
        if (x <= 0f || y <= 0f) return false
        val ok = dispatchTap(x, y)
        android.util.Log.i(
            "KcbSolver",
            "auto-click[$target]: tap at ($x,$y) own=${best.own.toShortString()} row=${best.bounds.toShortString()} score=${best.score} root=${best.rootPkg} ok=$ok"
        )
        return ok
    }

    private fun normalizeTarget(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        val low = t.lowercase()
        return when (low) {
            "对", "正确", "√", "✓", "是", "true", "yes" -> "对"
            "错", "错误", "×", "✗", "否", "false", "no", "不对", "不正确" -> "错"
            else -> {
                // 全角字母转半角
                val sb = StringBuilder()
                for (ch in t) {
                    val c = when (ch) {
                        in 'Ａ'..'Ｚ' -> 'A' + (ch - 'Ａ')
                        in 'ａ'..'ｚ' -> 'a' + (ch - 'ａ')
                        else -> ch
                    }
                    if (c in 'A'..'F' || c in 'a'..'f') sb.append(c.uppercaseChar())
                }
                sb.toString().take(1)
            }
        }
    }

    /** 当前屏幕的完整像素范围（物理屏幕，含状态栏/导航栏），用于过滤屏幕外候选与校验点击点。 */
    private fun displayBounds(): Rect {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                Rect(wm.maximumWindowMetrics.bounds)
            } else {
                Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
            }
        } catch (_: Exception) {
            Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        }
    }

    /**
     * 实际点击点：优先用「文字节点自身边界」的中心（例如选项字母圆点 A/B/C/D 的小方框、整行选项文字），
     * 只有自身边界过小 / 不在屏幕内时才退回整行容器中心。
     * 这样不会因为整行祖先包含了多个选项或行间空隙而点到别的选项。
     */
    private fun tapRect(c: Candidate): Rect {
        val screen = displayBounds()
        val custom = c.tap
        if (custom != null && custom.width() > 0 && custom.height() > 0 &&
            custom.centerX() in screen.left..screen.right && custom.centerY() in screen.top..screen.bottom
        ) {
            return Rect(custom)
        }
        val minOwn = 16f * resources.displayMetrics.density
        val own = c.own
        val ownOk = own.width() >= minOwn && own.height() >= minOwn &&
            own.centerX() in screen.left..screen.right && own.centerY() in screen.top..screen.bottom
        return if (ownOk) Rect(own) else Rect(c.bounds)
    }

    /** 当前活动窗口优先，再扫描其他可交互窗口（WebView 弹层/多窗口应用）；排除本应用自己的悬浮窗。 */
    private fun collectRoots(): List<Pair<String, AccessibilityNodeInfo>> {
        val out = ArrayList<Pair<String, AccessibilityNodeInfo>>()
        val seen = HashSet<String>()
        fun add(root: AccessibilityNodeInfo?) {
            if (root == null) return
            val pkg = try {
                root.packageName?.toString() ?: ""
            } catch (e: Exception) {
                ""
            }
            // 注意：不能按包名排除本应用——debug 演示页/本应用内 WebView 题目也属于同包名；
            // 自动点击时我们已把自家悬浮窗全部隐藏，不会误点自己的 UI。
            val key = pkg + "#" + System.identityHashCode(root)
            if (seen.add(key)) out.add(pkg to root)
        }
        try {
            add(rootInActiveWindow)
        } catch (_: Exception) {
        }
        try {
            for (w in windows) {
                try {
                    add(w.root)
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        // 若上面拿到的 root 去重后过少，重新尝试一次 active root
        if (out.isEmpty()) {
            try {
                add(rootInActiveWindow)
            } catch (_: Exception) {
            }
        }
        return out
    }

    private fun safeTexts(node: AccessibilityNodeInfo): String {
        return try {
            (node.text?.toString() ?: "") + " " + (node.contentDescription?.toString() ?: "")
        } catch (e: Exception) {
            ""
        }
    }

    /**
     * 处理「横向同一行多个选项」的情况（便签/富文本里常见：`A. 1    B.2`、`A.对    B.错`）。
     * 这类页面整行往往只有一个全宽文本节点，不能直接点节点中心（会点到 B 后面/空白）。
     * 这里在一行里找出 ≥2 个选项标记，按字符在行里的位置 + Paint 估算宽度，计算目标选项的精确点击点；
     * 单元格/选项行正常的页面不会命中（只有 1 个标记，走原来的逻辑）。
     */
    private fun findInlineHorizontalTap(
        texts: List<String>,
        own: Rect,
        target: String,
        isLetter: Boolean
    ): InlineTap? {
        if (own.width() <= 0 || own.height() <= 0) return null
        val screen = displayBounds()
        if (own.centerX() !in screen.left..screen.right || own.centerY() !in screen.top..screen.bottom) return null
        val density = resources.displayMetrics.density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (raw in texts) {
            if (raw.isBlank() || raw.length > 3000) continue
            val norm = normalizeFullWidth(raw)
            val lines = norm.trimEnd('\n').split('\n')
            if (lines.size > 40) continue
            val lineCount = lines.size.coerceAtLeast(1)
            val lineH = own.height().toFloat() / lineCount
            if (lineH <= 0f) continue
            val textSize = (lineH * 0.68f).coerceIn(18f * density, 84f * density)
            paint.textSize = textSize
            // 整个节点里至少有两个不同选项标记才当作「选项文本」：可以是一行横向 A.对 B.错，
            // 也可以是多行纵向（每行一个 A. / B.）
            val lineMarkers = lines.map { line -> INLINE_OPTION_MARKER.findAll(line).toList() }
            val totalDistinct = lineMarkers.flatten().map { it.groupValues[1].uppercase() }.distinct()
            if (totalDistinct.size < 2) continue
            for ((idx, line) in lines.withIndex()) {
                if (line.isBlank()) continue
                val markers = lineMarkers[idx]
                if (markers.isEmpty()) continue
                for ((mi, m) in markers.withIndex()) {
                    val letter = m.groupValues[1].uppercase()
                    val contentEnd = if (mi + 1 < markers.size) markers[mi + 1].range.first else line.length
                    val content = line.substring(m.range.last + 1, contentEnd)
                        .trim().trim('。', '.', '；', ';', '，', ',', '！', '!')
                    val hit = if (isLetter) {
                        letter == target
                    } else {
                        judgeValue(content) == target
                    }
                    if (!hit) continue
                    val letterStart = m.groups[1]?.range?.first ?: continue
                    val trimmedLine = line.trimEnd()
                    if (letterStart >= trimmedLine.length) continue
                    val fullW = paint.measureText(trimmedLine)
                    if (fullW <= 0f) continue
                    val prefixW = paint.measureText(trimmedLine.substring(0, letterStart))
                    val tokenEnd = minOf(trimmedLine.length, m.range.last + 1)
                    val tokenW = paint.measureText(trimmedLine.substring(letterStart, tokenEnd))
                    val availW = own.width().toFloat()
                    val scale = if (fullW > availW) availW / fullW else 1f
                    val leftPad = ((availW - fullW).coerceAtLeast(0f) * 0.03f).coerceAtMost(8f * density)
                    val x = own.left + leftPad + (prefixW + tokenW * 0.5f) * scale
                    val y = own.top + (idx + 0.5f) * lineH
                    val px = x.toInt().coerceIn(own.left + 1, (own.right - 2).coerceAtLeast(own.left + 1))
                    val py = y.toInt().coerceIn(own.top + 1, (own.bottom - 2).coerceAtLeast(own.top + 1))
                    if (px !in screen.left..screen.right || py !in screen.top..screen.bottom) continue
                    val lineTop = (y - lineH / 2f).toInt()
                    val lineBottom = (y + lineH / 2f).toInt()
                    val lineRect = Rect(own.left, lineTop, own.right, lineBottom)
                    if (!lineRect.intersect(screen) || lineRect.isEmpty) continue
                    return InlineTap(Rect(px - 2, py - 2, px + 2, py + 2), lineRect)
                }
            }
        }
        return null
    }

    /**
     * 处理便签里「只有 对/错 两个文字或 √/× 两个符号写在同一行」的判断题：
     * 例如 `对    错`、`✓    x`、`正确   错误`。整行/整节点只有一个节点且不以 A-F 开头，
     * 原 judge 匹配会把整行当一串文字（对不上），这里按 token 位置计算左/右选项的精确点击点。
     */
    private fun findInlineJudgeTap(texts: List<String>, own: Rect, target: String): InlineTap? {
        if (own.width() <= 0 || own.height() <= 0) return null
        val screen = displayBounds()
        if (own.centerX() !in screen.left..screen.right || own.centerY() !in screen.top..screen.bottom) return null
        val density = resources.displayMetrics.density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (raw in texts) {
            if (raw.isBlank() || raw.length > 3000) continue
            val norm = normalizeFullWidth(raw)
            val lines = norm.trimEnd('\n').split('\n')
            if (lines.size > 40) continue
            val lineCount = lines.size.coerceAtLeast(1)
            val lineH = own.height().toFloat() / lineCount
            if (lineH <= 0f) continue
            paint.textSize = (lineH * 0.68f).coerceIn(18f * density, 84f * density)
            for ((idx, line) in lines.withIndex()) {
                if (line.isBlank()) continue
                val matches = INLINE_JUDGE_TOKEN.findAll(line).toList()
                if (matches.size != 2) continue
                // 整行必须只由这两个判断词 + 空白/分隔符组成，避免把普通句子里出现的「对/错」当选项
                val rest = INLINE_JUDGE_TOKEN.replace(line, "").replace(Regex("[\\s/|｜、，,]+"), "")
                if (rest.isNotEmpty()) continue
                val v0 = judgeValue(matches[0].groupValues[1]) ?: continue
                val v1 = judgeValue(matches[1].groupValues[1]) ?: continue
                if (v0 == v1) continue
                val pick = when (target) {
                    "对" -> if (v0 == "对") matches[0] else if (v1 == "对") matches[1] else continue
                    "错" -> if (v0 == "错") matches[0] else if (v1 == "错") matches[1] else continue
                    else -> continue
                }
                val tokenStart = pick.groups[1]?.range?.first ?: continue
                val trimmedLine = line.trimEnd()
                if (tokenStart >= trimmedLine.length) continue
                val fullW = paint.measureText(trimmedLine)
                if (fullW <= 0f) continue
                val prefixW = paint.measureText(trimmedLine.substring(0, tokenStart))
                val tokenEnd = minOf(trimmedLine.length, pick.range.last + 1)
                val tokenW = paint.measureText(trimmedLine.substring(tokenStart, tokenEnd))
                val availW = own.width().toFloat()
                val scale = if (fullW > availW) availW / fullW else 1f
                val leftPad = ((availW - fullW).coerceAtLeast(0f) * 0.03f).coerceAtMost(8f * density)
                val x = own.left + leftPad + (prefixW + tokenW * 0.5f) * scale
                val y = own.top + (idx + 0.5f) * lineH
                val px = x.toInt().coerceIn(own.left + 1, (own.right - 2).coerceAtLeast(own.left + 1))
                val py = y.toInt().coerceIn(own.top + 1, (own.bottom - 2).coerceAtLeast(own.top + 1))
                if (px !in screen.left..screen.right || py !in screen.top..screen.bottom) continue
                val lineRect = Rect(own.left, (y - lineH / 2f).toInt(), own.right, (y + lineH / 2f).toInt())
                if (!lineRect.intersect(screen) || lineRect.isEmpty) continue
                return InlineTap(Rect(px - 2, py - 2, px + 2, py + 2), lineRect)
            }
        }
        return null
    }

    /**
     * 兜底识别「只有 √/✓ 和 ×/✗ 两个圆形图标按钮、没有文字/字母/无障碍描述」的判断题。
     * 结构特征：同一水平线上两个可点击的小方形/圆形按钮（无 text、无 contentDescription），
     * 按通用布局约定「左 = 对(√/✓)，右 = 错(×/✗)」生成 对/错 候选；有文字/描述时优先走文本匹配。
     */
    private fun collectJudgeSymbolPairs(roots: List<Pair<String, AccessibilityNodeInfo>>): List<Candidate> {
        val screen = displayBounds()
        val density = resources.displayMetrics.density
        data class PN(val r: Rect, val pkg: String, val clickable: Boolean)
        val nodes = ArrayList<PN>()
        val seen = HashSet<String>()
        fun walk(node: AccessibilityNodeInfo?, depth: Int, pkg: String) {
            if (node == null || depth > 32) return
            val clickable = try {
                node.isClickable
            } catch (_: Exception) {
                false
            }
            val r = Rect()
            try {
                node.getBoundsInScreen(r)
            } catch (_: Exception) {
                r.setEmpty()
            }
            val visible = try {
                node.isVisibleToUser
            } catch (_: Exception) {
                true
            }
            val t = try {
                node.text?.toString().orEmpty().trim()
            } catch (_: Exception) {
                ""
            }
            val cd = try {
                node.contentDescription?.toString().orEmpty().trim()
            } catch (_: Exception) {
                ""
            }
            val w = r.width()
            val h = r.height()
            val minS = 22f * density
            val maxS = 140f * density
            // 圆形/方形按钮：允许带短文字/短描述（"未选中"、"选项"、"✓" 等）；也允许可点击的宽按钮（两半热区）
            val squareish = abs(w - h) <= maxOf(w, h) * 0.55f
            val wideClickable = clickable && w >= 32f * density && h >= 24f * density && h <= 130f * density &&
                w <= screen.width() * 0.48f
            val labelOk = t.length <= 16 && cd.length <= 20 &&
                !t.contains('?') && !t.contains('？') && !cd.contains('?') && !cd.contains('？')
            if (visible && labelOk && (squareish || wideClickable) &&
                w >= minS && h >= minS && w <= screen.width() * 0.8f && h <= maxS &&
                r.centerX() in screen.left..screen.right && r.centerY() in screen.top..screen.bottom
            ) {
                val key = "${r.left},${r.top},${r.right},${r.bottom}"
                if (seen.add(key)) nodes.add(PN(Rect(r), pkg, clickable))
            }
            val count = try {
                node.childCount
            } catch (_: Exception) {
                0
            }
            for (i in 0 until count) {
                val child = try {
                    node.getChild(i)
                } catch (_: Exception) {
                    null
                }
                if (child != null) walk(child, depth + 1, pkg)
            }
        }
        for ((pkg, root) in roots) walk(root, 0, pkg)
        if (nodes.size < 2) {
            android.util.Log.i("KcbSolver", "auto-click-judge-pairs nodes=${nodes.size} leaves=0 pairs=0")
            return emptyList()
        }
        // 去掉包含更小可点击节点的外层容器（保留真正的圆形按钮）
        val leaves = nodes.filter { n ->
            nodes.none { o ->
                o !== n && o.r.contains(n.r) &&
                    o.r.width().toLong() * o.r.height() > n.r.width().toLong() * n.r.height() * 12 / 10
            }
        }
        if (leaves.size < 2) {
            android.util.Log.i("KcbSolver", "auto-click-judge-pairs nodes=${nodes.size} leaves=${leaves.size} pairs=0")
            return emptyList()
        }
        val sorted = leaves.sortedWith(compareBy<PN> { it.r.centerY() }.thenBy { it.r.left })
        val out = ArrayList<Candidate>()
        var i = 0
        while (i < sorted.size) {
            var j = i + 1
            while (j < sorted.size && abs(sorted[j].r.centerY() - sorted[i].r.centerY()) <= 24f * density) j++
            val cluster = sorted.subList(i, j).sortedBy { it.r.left }
            if (cluster.size == 2) {
                val a = cluster[0]
                val b = cluster[1]
                val centerDist = b.r.centerX() - a.r.centerX()
                val wr = a.r.width().toFloat() / b.r.width().coerceAtLeast(1)
                val hr = a.r.height().toFloat() / b.r.height().coerceAtLeast(1)
                if (centerDist >= 26f * density && centerDist <= screen.width() * 0.7f &&
                    wr in 0.45f..2.2f && hr in 0.5f..2.0f
                ) {
                    val midX = (a.r.centerX() + b.r.centerX()) / 2
                    val clickBonus = if (a.clickable || b.clickable) 20 else -10
                    val score = 300 - (abs(midX - screen.centerX()) / (6f * density)).toInt().coerceIn(0, 140) + clickBonus
                    out.add(Candidate(Rect(a.r), Rect(a.r), score, a.pkg, "对"))
                    out.add(Candidate(Rect(b.r), Rect(b.r), score, b.pkg, "错"))
                }
            }
            i = j
        }
        android.util.Log.i(
            "KcbSolver",
            "auto-click-judge-pairs nodes=${nodes.size} leaves=${leaves.size} pairs=${out.size / 2}" +
                out.chunked(2).joinToString("") { p ->
                    " [${p.getOrNull(0)?.bounds?.centerX()},${p.getOrNull(0)?.bounds?.centerY()} / " +
                        "${p.getOrNull(1)?.bounds?.centerX()},${p.getOrNull(1)?.bounds?.centerY()}]"
                }
        )
        return out
    }

    private fun collect(
        node: AccessibilityNodeInfo?,
        target: String,
        isLetter: Boolean,
        depth: Int,
        rootPkg: String,
        out: MutableList<Candidate>
    ) {
        if (node == null || depth > 32) return
        val texts = ArrayList<String>(2)
        try {
            node.text?.toString()?.let { texts.add(it) }
            node.contentDescription?.toString()?.let { texts.add(it) }
        } catch (_: Exception) {
        }
        val own = Rect()
        try {
            node.getBoundsInScreen(own)
        } catch (_: Exception) {
            own.setEmpty()
        }
        // 横向同一行多选项（A.对   B.错）优先：按字符位置算精确点击点，不点整行中心
        val inline = try {
            findInlineHorizontalTap(texts, own, target, isLetter)
                ?: if (!isLetter) findInlineJudgeTap(texts, own, target) else null
        } catch (_: Exception) {
            null
        }
        if (inline != null) {
            val visible = try {
                node.isVisibleToUser
            } catch (_: Exception) {
                true
            }
            if (visible) {
                out.add(Candidate(inline.lineRect, Rect(own), 620, rootPkg, target, inline.tap))
            }
        }
        var matched: String? = null
        for (t in texts) {
            if (isLetter) {
                if (looksLikeLetterOption(t, target)) {
                    matched = t
                    break
                }
            } else {
                if (looksLikeJudgeOption(t, target)) {
                    matched = t
                    break
                }
            }
        }
        if (matched != null && inline == null) {
            val bounds = bestRowBounds(node)
            if (bounds != null) {
                val w = bounds.width()
                val h = bounds.height()
                val screen = displayBounds()
                val screenW = screen.width()
                val screenH = screen.height()
                // 关键：只接受真正位于当前屏幕内的候选。
                // 学习通等长页面/WebView 可能把屏幕外的题目节点也挂在无障碍树里；不过滤会让
                // 多题映射（第 i 题取第 i 个候选）整体错位，出现点到别的题 / 点不到的现象。
                val ownCx = own.centerX()
                val ownCy = own.centerY()
                val rowCx = bounds.centerX()
                val rowCy = bounds.centerY()
                val screenInside = own.width() > 0 && own.height() > 0 &&
                    ownCx in screen.left..screen.right && ownCy in screen.top..screen.bottom &&
                    rowCx in screen.left..screen.right && rowCy in screen.top..screen.bottom
                if (screenInside && w > 8 && h > 8 && w <= screenW && h < screenH * 0.42f) {
                    var score = (w.toLong() * h / 30).coerceAtMost(500L).toInt()
                    // 带标点的选项内容比纯字母更可信
                    if (isLetter) {
                        if (hasLetterSeparator(matched, target)) score += 300
                        if (matched.trim().equals(target, ignoreCase = true)) score -= 60
                    } else {
                        score += 250
                    }
                    // 整行宽度选项更像答案行
                    if (w >= screenW * 0.35f) score += 40
                    // 靠近树根/浅层的优先（更少误匹配到装饰文本）
                    score += (30 - depth).coerceAtLeast(0)
                    // 可见节点优先（屏幕外/被折叠的节点降权）
                    val visible = try {
                        node.isVisibleToUser
                    } catch (_: Exception) {
                        true
                    }
                    score += if (visible) 35 else -15
                    out.add(Candidate(Rect(bounds), Rect(own), score, rootPkg, target))
                }
            }
        }
        val count = try {
            node.childCount
        } catch (e: Exception) {
            0
        }
        for (i in 0 until count) {
            val child = try {
                node.getChild(i)
            } catch (e: Exception) {
                null
            }
            if (child != null) collect(child, target, isLetter, depth + 1, rootPkg, out)
        }
    }

    private fun looksLikeLetterOption(text: String, target: String): Boolean {
        val t = normalizeFullWidth(text).trim()
        if (t.isEmpty() || t.length > 500) return false
        if (t.equals(target, ignoreCase = true)) return true
        // A. / A、 / A． / A) / A） / A: / A： / (A) / A 选项内容
        val re = Regex("^[（(]?" + target + "[)）.、．:：\\s]", RegexOption.IGNORE_CASE)
        return re.containsMatchIn(t)
    }

    private fun hasLetterSeparator(text: String, target: String): Boolean {
        val t = normalizeFullWidth(text).trim()
        if (t.equals(target, ignoreCase = true)) return false
        val re = Regex("^[（(]?" + target + "[)）.、．:：]", RegexOption.IGNORE_CASE)
        return re.containsMatchIn(t)
    }

    private fun normalizeFullWidth(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(
                when (ch) {
                    in 'Ａ'..'Ｚ' -> 'A' + (ch - 'Ａ')
                    in 'ａ'..'ｚ' -> 'a' + (ch - 'ａ')
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    /** 判断题选项：选项文本可能被选项字母/序号包住（如 "A. 正确"、"A、错误"），也支持裸「对/错/正确/错误/√/×」。 */
    private fun looksLikeJudgeOption(text: String, target: String): Boolean {
        val raw = normalizeFullWidth(text).trim()
        if (raw.isEmpty() || raw.length > 80) return false
        // 去掉开头的选项字母/序号：A. / A、 / A) / (A) / A 空格 / ① 等
        var content = raw
            .replace(Regex("^[（(]?[A-Fa-f][)）.、．:：\\s]+"), "")
            .replace(Regex("^[（(]?[a-fA-F]\\s*[)）]\\s*"), "")
            .replace(Regex("^[①②③④⑤⑥⑦⑧⑨⑩]\\s*"), "")
            .replace(Regex("^\\d{1,2}\\s*[.、．:：)）]\\s*"), "")
            .trim()
        if (content.isEmpty()) content = raw
        val value = judgeValue(content) ?: return false
        return value == target
    }

    private fun judgeValue(contentRaw: String): String? {
        val c = contentRaw.trim().trim('。', '.', '；', ';', '，', ',', '！', '!', '：', ':')
        if (c.isEmpty() || c.length > 16) return null
        if (c.contains('?') || c.contains('？')) return null
        val low = c.lowercase()
        return when {
            low in setOf("对", "正确", "√", "✓", "是", "true", "yes") -> "对"
            low in setOf("错", "错误", "×", "✗", "✘", "x", "否", "false", "no") -> "错"
            low.startsWith("不正确") || low.startsWith("不对") || low.startsWith("错误") || low.startsWith("错") -> "错"
            low.startsWith("正确") || low.startsWith("对") -> "对"
            low == "对。" -> "对"
            else -> null
        }
    }

    /**
     * 找「最像整行选项」的边界：
     *  - 优先最近的可点击父容器（整行点击区域）；
     *  - 如果可点击父容器是整页/超大容器（如 WebView 根），则不采用，改用文本节点自身/行级容器中心；
     *  - 支持可点击性在祖先或文本节点自身的情况（不同 App/WebView 结构差异）。
     */
    private fun bestRowBounds(node: AccessibilityNodeInfo): Rect? {
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        var best: Rect? = null
        var bestRank = Int.MIN_VALUE
        var cur: AccessibilityNodeInfo? = node
        var steps = 0
        while (cur != null && steps < 7) {
            val r = Rect()
            try {
                cur.getBoundsInScreen(r)
            } catch (_: Exception) {
                break
            }
            val w = r.width()
            val h = r.height()
            val reasonable = w > 8 && h > 8 && w <= screenW && h < screenH * 0.38f &&
                (w.toLong() * h) < (screenW.toLong() * screenH * 52 / 100)
            if (reasonable) {
                var rank = -steps
                try {
                    if (cur.isClickable) rank += 100
                } catch (_: Exception) {
                }
                if (w >= screenW * 0.35f) rank += 30
                if (steps == 0) rank += 5
                if (!cur.isClickable && steps in 1..3 && w >= screenW * 0.25f && h in 24..(screenH * 22 / 100)) {
                    // 行级容器（不可点击，点击由内部元素/父级处理）：比纯文字节点更适合当点击中心
                    rank += 22
                }
                if (rank > bestRank) {
                    bestRank = rank
                    best = Rect(r)
                }
            }
            cur = try {
                cur.parent
            } catch (_: Exception) {
                null
            }
            steps++
        }
        return best
    }

    // ------------------------------------------------------------------ 多题自动点击规划

    /** 收集当前屏幕内可见的题目标题锚点（按节点文字以 "9." / "第9题" 等题号开头）。 */
    private fun collectQuestionAnchors(roots: List<Pair<String, AccessibilityNodeInfo>>): List<QAnchor> {
        val out = ArrayList<QAnchor>()
        val seen = HashSet<String>()
        val screen = displayBounds()
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 32) return
            val texts = ArrayList<String>(2)
            try {
                node.text?.toString()?.let { texts.add(it) }
                node.contentDescription?.toString()?.let { texts.add(it) }
            } catch (_: Exception) {
            }
            for (t in texts) {
                val m = QUESTION_NUMBER.find(t.trim()) ?: continue
                val n = (m.groupValues[1].toIntOrNull() ?: continue).toString()
                val r = Rect()
                try {
                    node.getBoundsInScreen(r)
                } catch (_: Exception) {
                    continue
                }
                val visible = try {
                    node.isVisibleToUser
                } catch (_: Exception) {
                    true
                }
                if (!visible) continue
                if (r.width() <= 0 || r.height() <= 0) continue
                if (r.centerX() !in screen.left..screen.right || r.centerY() !in screen.top..screen.bottom) continue
                val key = "$n@${r.top}@${r.left}"
                if (seen.add(key)) out.add(QAnchor(n, r.top))
            }
            val count = try {
                node.childCount
            } catch (_: Exception) {
                0
            }
            for (i in 0 until count) {
                val child = try {
                    node.getChild(i)
                } catch (_: Exception) {
                    null
                }
                if (child != null) walk(child, depth + 1)
            }
        }
        for ((_, root) in roots) walk(root, 0)
        return out.sortedBy { it.top }
    }

    private fun planGroupClicksInternal(
        rawGroups: List<List<String>>,
        questionNumbers: List<String> = emptyList()
    ): List<List<ClickPlanItem>> {
        val groups = rawGroups.map { g ->
            g.map { normalizeTarget(it) }.filter { it.isNotEmpty() }
        }.filter { it.isNotEmpty() }
        android.util.Log.i("KcbSolver", "auto-click-plan-start groups=$groups qnums=$questionNumbers")
        if (groups.isEmpty()) return emptyList()
        val roots = collectRoots()
        if (roots.isEmpty()) {
            return groups.map { g -> g.map { ClickPlanItem(it, null) } }
        }
        val needed = groups.flatten().distinct()
        // 屏幕上能读到的题目标题锚点（15.[多选题] 等）。锚点存在时，任何位于「第一个可见题号」上方的
        // 选项都视为上一道题的残留（题干/题号已滚出屏幕），一律不参与点击，避免把上一题的不完整选项当成当前题。
        val anchors = collectQuestionAnchors(roots)
        val firstAnchorTop = anchors.minOfOrNull { it.top }
        val candByToken = HashMap<String, List<Candidate>>()
        var judgePairsCache: List<Candidate>? = null

        fun gather(token: String): List<Candidate> {
            candByToken[token]?.let { return it }
            val isLetter = token.length == 1 && token[0] in 'A'..'F'
            val isJudge = token == "对" || token == "错"
            val list = ArrayList<Candidate>()
            if (isLetter || isJudge) {
                for ((pkg, root) in roots) {
                    try {
                        collect(root, token, isLetter, 0, pkg, list)
                    } catch (_: Exception) {
                    }
                }
            }
            if (isJudge) {
                // 只有 √/× 图标、无文字/字母的判断题：补充「左 对 / 右 错」候选
                val pairs = try {
                    judgePairsCache ?: collectJudgeSymbolPairs(roots).also { judgePairsCache = it }
                } catch (_: Exception) {
                    emptyList()
                }
                for (p in pairs) if (p.token == token) list.add(p)
            }
            val scoped = if (firstAnchorTop != null) {
                list.filter { c ->
                    // 用实际点击点 y 判断归属（横向行取该行位置）
                    val y = tapRect(c).centerY()
                    anchors.any { it.top <= y + (4 * resources.displayMetrics.density).toInt() }
                }
            } else {
                list
            }
            val dedup = dedupeCandidates(scoped).sortedWith(compareBy<Candidate> { it.bounds.top }.thenBy { it.bounds.left })
            candByToken[token] = dedup
            return dedup
        }

        // 方案零（最可靠）：答案里带题号（如 "9.D 10.C" / "11.BCD 12.ACD"），
        // 按屏幕上题目标题的题号锚点（"9.[单选题]" 等）把每题映射到对应题块。
        // 不依赖「可见题目数量 == 答案题数」，滚动长页面顶部/底部露出半道其他题也不会错位。
        if (groups.size == questionNumbers.size && questionNumbers.all { it.isNotBlank() } && anchors.isNotEmpty()) {
            fun anchorNumberFor(c: Candidate): String? {
                val y = tapRect(c).centerY()
                return anchors.filter { it.top <= y }.maxByOrNull { it.top }?.number
            }
            var incompleteAny = false
            val plan = ArrayList<List<ClickPlanItem>>()
            android.util.Log.i(
                "KcbSolver",
                "auto-click-anchors " + anchors.joinToString(",") { "${it.number}@${it.top}" } +
                    " cands=" + groups.flatten().distinct().joinToString(";") { t ->
                        t + ":" + gather(t).joinToString(",") { c ->
                            "y" + tapRect(c).centerY() + "/a" + (anchorNumberFor(c) ?: "-")
                        }
                    }
            )
            for (i in groups.indices) {
                val qn = questionNumbers[i].trim().toIntOrNull()?.toString() ?: questionNumbers[i].trim()
                // 只认属于该题号锚点的候选；找不到就整题跳过（多选缺 C/D 时不会只点一半，更不会回退点上一题）
                val chosen = groups[i].map { t ->
                    gather(t).filter { anchorNumberFor(it) == qn }.maxByOrNull { it.score }
                }
                val complete = chosen.all { it != null }
                if (!complete) incompleteAny = true
                val row = ArrayList<ClickPlanItem>()
                for (j in groups[i].indices) {
                    row.add(ClickPlanItem(groups[i][j], if (complete) chosen[j]?.let { tapRect(it) } else null))
                }
                plan.add(row)
            }
            // 严格返回：即使某题不完整也不再回退到 by-index/by-blocks/fallback，避免跨题误点
            val how = if (incompleteAny) {
                "by-question-numbers-incomplete qnums=$questionNumbers anchors=${anchors.size}"
            } else {
                "by-question-numbers qnums=$questionNumbers anchors=${anchors.size}"
            }
            logPlan(groups, plan, how)
            return plan
        }

        // 单题（含单选/多选/判断）：每个目标取分数最高的候选（兼容旧行为）
        if (groups.size == 1) {
            val plan = groups[0].map { t ->
                val r = gather(t).maxByOrNull { it.score }?.let { tapRect(it) }
                ClickPlanItem(t, r)
            }
            logPlan(groups, listOf(plan), "single")
            return listOf(plan)
        }

        // 方案一（多题、每题选项字母一一对应时最稳）：每道题都有 A-F（或对/错）的同名选项，
        // 取该字母的候选按从上到下排序，第 i 题就取第 i 个候选（同题多选取对应字母的第 i 个）。
        val counts = needed.associateWith { gather(it).size }
        val simpleOk = counts.values.all { it == groups.size }
        if (simpleOk) {
            val plan = groups.mapIndexed { i, g ->
                g.map { t -> ClickPlanItem(t, tapRect(gather(t)[i])) }
            }
            logPlan(groups, plan, "by-index counts=$counts")
            return plan
        }

        // 方案二：按选项（A→B→C→D… / 对→错）的垂直顺序聚成题目块；块数与题数一致时逐块映射。
        val hasJudge = needed.any { it == "对" || it == "错" }
        val hasLetter = needed.any { it.length == 1 && it[0] in 'A'..'F' }
        val optionTokens = ArrayList<String>()
        if (hasLetter || !hasJudge) ('A'..'F').forEach { optionTokens.add(it.toString()) }
        if (hasJudge) {
            optionTokens.add("对")
            optionTokens.add("错")
        }
        val all = ArrayList<Candidate>()
        for (t in optionTokens) all.addAll(gather(t))
        // 不跨 token 去重：判断题的 "A. 对" 会同时命中字母 A 与判断词「对」，两个 token 都要保留，
        // 否则聚题后目标「对」会丢失；同 token 内的重复已由 gather() 的 dedupeCandidates 处理。
        val allForBlocks = all.sortedWith(compareBy<Candidate> { it.bounds.top }.thenBy { it.bounds.left })
        val blocks = buildOptionBlocks(allForBlocks)
        val plan = ArrayList<List<ClickPlanItem>>()
        if (blocks.size == groups.size) {
            for (i in groups.indices) {
                val block = blocks[i]
                val row = ArrayList<ClickPlanItem>()
                for (t in groups[i]) {
                    val c = block.filter { it.token == t }.maxByOrNull { it.score }
                    row.add(ClickPlanItem(t, c?.let { tapRect(it) }))
                }
                plan.add(row)
            }
            logPlan(groups, plan, "by-blocks blocks=${blocks.size}")
            return plan
        }

        // 方案三：兜底——每个目标按出现顺序取第 i 个（候选不足时置空，其余仍尝试）。
        for (i in groups.indices) {
            val row = ArrayList<ClickPlanItem>()
            for (t in groups[i]) {
                val cands = gather(t)
                val r = when {
                    cands.size == 1 -> tapRect(cands[0])
                    i < cands.size -> tapRect(cands[i])
                    else -> null
                }
                row.add(ClickPlanItem(t, r))
            }
            plan.add(row)
        }
        logPlan(groups, plan, "fallback blocks=${blocks.size} counts=$counts")
        return plan
    }

    private fun logPlan(groups: List<List<String>>, plan: List<List<ClickPlanItem>>, how: String) {
        val desc = plan.joinToString(" | ") { row ->
            row.joinToString(",") { it.token + ":" + (it.bounds?.let { b -> "[${b.centerX()},${b.centerY()}]" } ?: "null") }
        }
        android.util.Log.i("KcbSolver", "auto-click-plan[$how] groups=${groups.joinToString("/") { it.joinToString("") }} -> $desc")
    }

    /** 同一 token 的候选去重：文本节点与整行容器重叠/中心过近时只留分数高的；按垂直位置排序。 */
    private fun dedupeCandidates(list: List<Candidate>): List<Candidate> {
        if (list.size <= 1) return list
        val density = resources.displayMetrics.density
        val maxDx = 40f * density
        val maxDy = 30f * density
        val sorted = list.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.bounds.top })
        val kept = ArrayList<Candidate>()
        for (c in sorted) {
            val dup = kept.any { k ->
                nearSameRow(k.bounds, c.bounds, maxDx, maxDy)
            }
            if (!dup) kept.add(c)
        }
        return kept.sortedWith(compareBy<Candidate> { it.bounds.top }.thenBy { it.bounds.left })
    }

    /** 跨 token 去重（用于聚题块）：同一块区域若被不同 token 同时匹配，只保留分数高的一个。 */
    private fun dedupeAcrossTokens(list: List<Candidate>): List<Candidate> {
        if (list.size <= 1) return list
        val density = resources.displayMetrics.density
        val maxDx = 26f * density
        val maxDy = 22f * density
        val sorted = list.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.bounds.top })
        val kept = ArrayList<Candidate>()
        for (c in sorted) {
            val dup = kept.any { k -> nearSameRow(k.bounds, c.bounds, maxDx, maxDy) }
            if (!dup) kept.add(c)
        }
        return kept.sortedWith(compareBy<Candidate> { it.bounds.top }.thenBy { it.bounds.left })
    }

    private fun nearSameRow(a: Rect, b: Rect, maxDx: Float, maxDy: Float): Boolean {
        val dx = kotlin.math.abs(a.centerX() - b.centerX()).toFloat()
        val dy = kotlin.math.abs(a.centerY() - b.centerY()).toFloat()
        if (dx <= maxDx && dy <= maxDy) return true
        val iw = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val ih = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        if (iw <= 0 || ih <= 0) return false
        val inter = iw.toLong() * ih
        val minArea = minOf(a.width().toLong() * a.height(), b.width().toLong() * b.height()).coerceAtLeast(1L)
        return inter * 100 / minArea >= 60
    }

    /**
     * 按垂直顺序聚题：选项顺序 A→B→C→D 或 对→错；同一 token 再次出现 / 顺序回退 / 间距过大 → 新题块。
     */
    private fun buildOptionBlocks(sorted: List<Candidate>): List<List<Candidate>> {
        val blocks = ArrayList<MutableList<Candidate>>()
        var current = ArrayList<Candidate>()
        var last: Candidate? = null
        val gapThreshold = 96f * resources.displayMetrics.density
        fun order(token: String): Int = when (token) {
            "对" -> 0
            "错" -> 1
            else -> token.firstOrNull()?.let { if (it in 'A'..'F') it - 'A' else 99 } ?: 99
        }
        for (c in sorted) {
            val duplicate = current.any { it.token == c.token }
            val outOfOrder = last != null && order(c.token) < order(last!!.token)
            val gap = if (last != null) (c.bounds.top - last!!.bounds.bottom).toFloat() else 0f
            if (current.isNotEmpty() && (duplicate || outOfOrder || gap > gapThreshold)) {
                blocks.add(current)
                current = ArrayList()
            }
            current.add(c)
            last = c
        }
        if (current.isNotEmpty()) blocks.add(current)
        return blocks
    }

    private fun dispatchTap(x: Float, y: Float): Boolean {
        return try {
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 70L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        } catch (e: Exception) {
            android.util.Log.w("KcbSolver", "auto-click: dispatchGesture failed ${e.message}")
            false
        }
    }
}

/** 多题自动点击：一个目标及其解析出的屏幕点击位置（null=未找到）。 */
data class ClickPlanItem(val token: String, val bounds: Rect?)
