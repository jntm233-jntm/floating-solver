package com.jntm233.solver

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * 悬浮球：灰色半透明圆形 + 白色放大镜图标（不再是蓝底「搜」字）。
 * normal: 44dp；极简模式: 32dp 且更透明。
 */
class MagnifierBubbleView(context: Context, private val minimal: Boolean) : View(context) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        // 极简球原来 alpha 只有 92，浅色页面上几乎只剩一圈淡影，白色放大镜会被背景冲淡看不清；
        // 提高到底色 alpha 136（仍比普通 152 更轻），配纯白加粗图标，浅色/深色背景都清晰可辨。
        color = if (minimal) Color.argb(136, 82, 82, 88) else Color.argb(152, 94, 94, 98)
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = if (minimal) Color.argb(155, 255, 255, 255) else Color.argb(150, 255, 255, 255)
        strokeWidth = 1f
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = if (minimal) Color.argb(255, 255, 255, 255) else Color.argb(246, 250, 250, 250)
    }

    init {
        contentDescription = "悬浮窗搜题：点一下截屏搜题，可拖动"
        isClickable = true
        isFocusable = true
        // 注意：不要给这个半透明圆形窗口设置 elevation / outlineProvider。
        // Android 会把圆形阴影近似成多边形（实测是八边形），阴影落在窗口内部，
        // 透过半透明灰底就会看到一个「透明八边形」。悬浮球本身不需要投影。
        elevation = 0f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = minOf(w, h) / 2f
        canvas.drawCircle(w / 2f, h / 2f, r - 1f, bgPaint)
        canvas.drawCircle(w / 2f, h / 2f, r - 1.6f, strokePaint)
        // 极简模式按用户要求只显示一颗纯灰色小圆球，不画放大镜图标。
        if (minimal) return

        // 放大镜：左上的圆环 + 右下短柄。极简球只有 32dp，图标占比/线宽略放大并保持纯白，
        // 避免小尺寸下被半透明底和浅色页面冲淡，看起来像「没有图标」。
        val cx = w * (if (minimal) 0.42f else 0.43f)
        val cy = h * (if (minimal) 0.42f else 0.43f)
        val ringR = w * (if (minimal) 0.205f else 0.175f)
        iconPaint.strokeWidth = w * (if (minimal) 0.112f else 0.082f)
        canvas.drawCircle(cx, cy, ringR, iconPaint)
        val d = ringR * (if (minimal) 0.75f else 0.72f)
        canvas.drawLine(cx + d, cy + d, w * (if (minimal) 0.78f else 0.75f), h * (if (minimal) 0.78f else 0.75f), iconPaint)
    }
}

/** 极简模式的线性小图标：重新截图（环形箭头）/ 关闭（×）。 */
class GlyphIconView(
    context: Context,
    private val glyph: Glyph,
    private val iconColor: Int = Color.argb(235, 245, 245, 245),
    private val glyphSizeDp: Float = 19f,
    touchSizeDp: Float = 34f
) : View(context) {

    enum class Glyph { REFRESH, CLOSE }

    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = iconColor
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2.1f * dp
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = iconColor
    }

    init {
        isClickable = true
        isFocusable = true
        layoutParams = android.view.ViewGroup.LayoutParams(
            (touchSizeDp * dp).toInt(), (touchSizeDp * dp).toInt()
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val half = glyphSizeDp * dp / 2f
        when (glyph) {
            Glyph.CLOSE -> {
                val k = half * 0.64f
                canvas.drawLine(cx - k, cy - k, cx + k, cy + k, paint)
                canvas.drawLine(cx + k, cy - k, cx - k, cy + k, paint)
            }
            Glyph.REFRESH -> {
                val r = half * 0.80f
                val oval = RectF(cx - r, cy - r, cx + r, cy + r)
                // 约 290° 的圆弧，在左下留缺口，末端画一个实心箭头 → 环形刷新图标
                val startAngle = -50f
                val sweep = 290f
                canvas.drawArc(oval, startAngle, sweep, false, paint)
                val endRad = Math.toRadians((startAngle + sweep).toDouble())
                val ex = cx + r * Math.cos(endRad).toFloat()
                val ey = cy + r * Math.sin(endRad).toFloat()
                // 顺时针切线方向
                val tx = -Math.sin(endRad).toFloat()
                val ty = Math.cos(endRad).toFloat()
                // 法线方向
                val nx = Math.cos(endRad).toFloat()
                val ny = Math.sin(endRad).toFloat()
                val s = r * 0.62f
                val path = Path().apply {
                    moveTo(ex + tx * s, ey + ty * s)
                    lineTo(ex - tx * s * 0.15f + nx * s * 0.70f, ey - ty * s * 0.15f + ny * s * 0.70f)
                    lineTo(ex - tx * s * 0.15f - nx * s * 0.70f, ey - ty * s * 0.15f - ny * s * 0.70f)
                    close()
                }
                canvas.drawPath(path, arrowPaint)
            }
        }
    }
}

/** 灰色半透明圆角背景（极简答案窗 / 底部横幅）。 */
internal fun roundedGrayBackground(
    radiusPx: Float,
    fill: Int,
    strokeColor: Int = Color.argb(46, 255, 255, 255),
    strokeWidthPx: Int = 1
): GradientDrawable = GradientDrawable().apply {
    cornerRadius = radiusPx
    setColor(fill)
    setStroke(strokeWidthPx, strokeColor)
}

/**
 * 极简答案卡片根布局：
 *  - 只有按在「卡片边距」（不在答案文字/图标子 View 上）时才拦截为拖动，避免抢走文字长按选中；
 *  - 子 View（答案文字、重拍/关闭图标）仍正常收到触摸事件，长按选中与点击不受影响。
 */
class MinimalCardLayout(context: Context) : LinearLayout(context) {
    var touchHandler: ((MotionEvent) -> Boolean)? = null

    private var downOnBackground = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            downOnBackground = !isInsideVisibleChild(ev.x, ev.y)
        }
        return downOnBackground
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!downOnBackground) return super.onTouchEvent(event)
        return touchHandler?.invoke(event) ?: true
    }

    private fun isInsideVisibleChild(x: Float, y: Float): Boolean {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == View.VISIBLE && x >= c.left && x <= c.right && y >= c.top && y <= c.bottom) {
                return true
            }
        }
        return false
    }
}

/**
 * 可选中文字的 TextView，并把选区变化回调出来：
 * 安卓 Service 悬浮窗（无 Activity token）无法弹出系统文字选择 ActionMode（复制菜单），
 * 所以用 [QuestionOverlayService] 里自绘的「复制选中 / 复制全部」小菜单补上复制入口。
 */
class SelectableAnswerTextView(context: Context) : TextView(context) {
    var onSelectionChangedListener: ((hasSelection: Boolean, selected: String) -> Unit)? = null

    /** 两端选区手柄的颜色（默认浅蓝，和普通答案卡强调色一致）。 */
    var handleColor: Int = Color.argb(242, 175, 198, 255)

    // 始终以 SPANNABLE 保存文本，长按/拖动手柄后才能用 Selection.setSelection 设置选区
    override fun setText(text: CharSequence?, type: BufferType?) {
        selStart = -1
        selEnd = -1
        draggingHandle = 0
        super.setText(text, BufferType.SPANNABLE)
        invalidate()
    }

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val handler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f
    private var longPressTriggered = false
    private var draggingHandle = 0 // 0=无，1=拖起点，2=拖终点
    private var selStart = -1
    private var selEnd = -1

    private val handleRadius = 7.5f * density
    private val handleDrop = 9f * density
    private val handleTouchRadius = 27f * density

    private val handleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = handleColor
    }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(245, 255, 255, 255)
        strokeWidth = 1.6f * density
    }
    private val handleStemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = handleColor
        strokeWidth = 1.6f * density
        strokeCap = Paint.Cap.ROUND
    }

    private val longPressRunnable = Runnable {
        if (!longPressTriggered && isAttachedToWindow) {
            longPressTriggered = true
            selectWordAt(downX, downY)
        }
    }

    /**
     * 长按选词 + 两端可拖动手柄：
     *  - 系统 TextView 在 Service 悬浮窗里既不出复制菜单，长按选词也不稳定（实测只落光标）；
     *  - 长按超时后由应用直接选中触点所在词，并画出「起点/终点」两个圆形手柄；
     *  - 按住任一端点拖动即可调整选区（两端手柄就是用户要求的“文字两端的标志”）；
     *  - 选中变化通过 onSelectionChangedListener 通知服务弹出「复制选中 / 复制全部」。
     */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // 1) 正在拖动端点手柄
        if (draggingHandle != 0) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> updateSelectionByDrag(event.x, event.y)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    draggingHandle = 0
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            return true
        }

        // 2) 按下时先判断是否按到了两端圆点（命中后不交给系统，直接拖动选区）
        if (event.actionMasked == MotionEvent.ACTION_DOWN && selEnd > selStart) {
            val g = handleGeometry()
            if (g != null) {
                val dStart = kotlin.math.hypot(event.x - g[0], event.y - g[1])
                val dEnd = kotlin.math.hypot(event.x - g[2], event.y - g[3])
                if (minOf(dStart, dEnd) <= handleTouchRadius) {
                    draggingHandle = if (dStart <= dEnd) 1 else 2
                    parent?.requestDisallowInterceptTouchEvent(true)
                    handler.removeCallbacks(longPressRunnable)
                    longPressTriggered = false
                    return true
                }
            }
        }

        // 3) 长按已触发：吞掉后续 MOVE/UP，避免系统抬手时把选区清掉
        if (longPressTriggered) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                longPressTriggered = false
            }
            return true
        }

        // 4) 普通触摸：记录长按。不把事件交给系统 TextView.onTouchEvent——
        //    否则系统会自己弹「放大镜」放大气泡和原生选区光标，而且我们在长按后吞掉 UP，
        //    放大镜来不及消失会一直挂在答案上方（实测出现重影）。选区、手柄、高亮全部由本类管理。
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                if (selEnd > selStart) clearSelection()
                handler.removeCallbacks(longPressRunnable)
                handler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout() + 30L)
            }
            MotionEvent.ACTION_MOVE -> {
                if (kotlin.math.abs(event.x - downX) > slop || kotlin.math.abs(event.y - downY) > slop) {
                    handler.removeCallbacks(longPressRunnable)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPressRunnable)
        }
        return true
    }

    private fun clearSelection() {
        val sp = getText() as? android.text.Spannable
        if (sp != null) {
            runCatching { android.text.Selection.removeSelection(sp) }
        }
        selStart = -1
        selEnd = -1
        invalidate()
        onSelectionChangedListener?.invoke(false, "")
    }

    private fun selectWordAt(x: Float, y: Float) {
        val layout = layout ?: return
        val content = text?.toString().orEmpty()
        if (content.isEmpty() || layout.lineCount <= 0) return
        val line = layout.getLineForVertical((y - totalPaddingTop + scrollY).toInt())
            .coerceIn(0, layout.lineCount - 1)
        var offset = layout.getOffsetForHorizontal(line, x - totalPaddingLeft + scrollX)
        if (offset >= content.length) offset = content.length - 1
        if (offset < 0) offset = 0

        fun isWordChar(c: Char): Boolean =
            c.isLetterOrDigit() || c.code in 0x4E00..0x9FFF || c.code in 0x3400..0x4DBF

        val lineStart = layout.getLineStart(line)
        val lineEnd = minOf(layout.getLineEnd(line), content.length)
        var s = offset
        var e = offset + 1
        if (isWordChar(content[offset])) {
            while (s > lineStart && isWordChar(content[s - 1])) s--
            while (e < lineEnd && isWordChar(content[e])) e++
        } else {
            e = (offset + 1).coerceAtMost(content.length)
        }
        if (e <= s) return
        try {
            requestFocus()
            setSelectionRange(s, e)
        } catch (e: Exception) {
            android.util.Log.w("KcbSolver", "lp select failed ${e.message}")
        }
    }

    /** 拖动端点：按手指坐标换算新的选区并更新高亮/手柄/菜单。 */
    private fun updateSelectionByDrag(x: Float, y: Float) {
        val layout = layout ?: return
        val content = text?.toString().orEmpty()
        val len = content.length
        if (len == 0 || selEnd <= selStart) return
        // 手柄画在文字行下方 handleDrop 处；换算回行位置时要减掉这个偏移
        val yy = (y - handleDrop - totalPaddingTop + scrollY).toInt()
            .coerceIn(0, maxOf(0, layout.height - 1))
        val line = layout.getLineForVertical(yy)
        val offset = layout.getOffsetForHorizontal(line, x - totalPaddingLeft + scrollX).coerceIn(0, len)
        val oldS = selStart
        val oldE = selEnd
        if (draggingHandle == 1) {
            val ns = offset.coerceIn(0, (oldE - 1).coerceAtLeast(0))
            setSelectionRange(ns, oldE)
        } else {
            val ne = offset.coerceIn((oldS + 1).coerceAtMost(len), len)
            setSelectionRange(oldS, ne)
        }
    }

    private fun setSelectionRange(start: Int, end: Int) {
        val content = text?.toString().orEmpty()
        val len = content.length
        val s = start.coerceIn(0, len)
        val e = end.coerceIn(0, len)
        if (e <= s) return
        var cs: CharSequence? = getText()
        if (cs !is android.text.Spannable) {
            setText(cs, BufferType.SPANNABLE)
            cs = getText()
        }
        val sp = cs as? android.text.Spannable ?: return
        try {
            android.text.Selection.setSelection(sp, s, e)
        } catch (_: Exception) {
        }
        selStart = s
        selEnd = e
        invalidate()
    }

    /**
     * 两端手柄的位置：[起点x, 起点y, 终点x, 终点y, 起点行底y, 终点行底y]。
     * 手柄挂在各自选中文字行的下方，圆形 + 短竖线，左右边界夹在 View 内（已在布局里预留 padding）。
     */
    private fun handleGeometry(): FloatArray? {
        val layout = layout ?: return null
        val len = text?.length ?: return null
        if (selStart < 0 || selEnd <= selStart || selEnd > len || width <= 0 || height <= 0) return null
        val sLine = layout.getLineForOffset(selStart.coerceIn(0, len - 1))
        val eLine = layout.getLineForOffset((selEnd - 1).coerceIn(0, len - 1))
        val sBottom = (layout.getLineBottom(sLine) + totalPaddingTop).toFloat()
        val eBottom = (layout.getLineBottom(eLine) + totalPaddingTop).toFloat()
        var sx = layout.getPrimaryHorizontal(selStart) + totalPaddingLeft
        var ex = layout.getPrimaryHorizontal(selEnd) + totalPaddingLeft
        sx = sx.coerceIn(handleRadius + 1f, (width - handleRadius - 1f).coerceAtLeast(handleRadius + 1f))
        ex = ex.coerceIn(handleRadius + 1f, (width - handleRadius - 1f).coerceAtLeast(handleRadius + 1f))
        var sy = sBottom + handleDrop
        var ey = eBottom + handleDrop
        sy = sy.coerceIn(handleRadius + 1f, (height - handleRadius - 1f).coerceAtLeast(handleRadius + 1f))
        ey = ey.coerceIn(handleRadius + 1f, (height - handleRadius - 1f).coerceAtLeast(handleRadius + 1f))
        return floatArrayOf(sx, sy, ex, ey, sBottom, eBottom)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val g = handleGeometry() ?: return
        handleFillPaint.color = handleColor
        handleStemPaint.color = handleColor
        // 短竖线从文字行底连到圆点
        canvas.drawLine(g[0], g[4], g[0], g[1] - handleRadius * 0.3f, handleStemPaint)
        canvas.drawLine(g[2], g[5], g[2], g[3] - handleRadius * 0.3f, handleStemPaint)
        // 起点 / 终点两个圆形手柄
        canvas.drawCircle(g[0], g[1], handleRadius, handleFillPaint)
        canvas.drawCircle(g[0], g[1], handleRadius, handleStrokePaint)
        canvas.drawCircle(g[2], g[3], handleRadius, handleFillPaint)
        canvas.drawCircle(g[2], g[3], handleRadius, handleStrokePaint)
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        val content = this.text?.toString().orEmpty()
        val s = minOf(selStart, selEnd)
        val e = maxOf(selStart, selEnd)
        val valid = s >= 0 && e > s && e <= content.length
        this.selStart = if (valid) s else -1
        this.selEnd = if (valid) e else -1
        invalidate()
        onSelectionChangedListener?.invoke(valid, if (valid) content.substring(s, e) else "")
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(longPressRunnable)
        draggingHandle = 0
        longPressTriggered = false
        super.onDetachedFromWindow()
    }
}

/** wrap_content + 最大高度限制的 ScrollView（极简答案窗 / 底部横幅长答案滚动）。 */
internal class MaxHeightScrollView(context: Context, private val maxHeightPx: Int) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val heightSize = MeasureSpec.getSize(heightMeasureSpec)
        val spec = if (heightMode == MeasureSpec.UNSPECIFIED || heightSize > maxHeightPx) {
            MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST)
        } else {
            heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, spec)
    }
}
