package ru.liquidglass.keyboard

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class KeyboardView @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null
) : View(ctx, attrs) {

    interface Sink {
        fun text(s: String)
        fun backspace()
        fun deleteBack(n: Int)
        fun enter(action: Int)
        fun cursor(dir: Int)
        fun beforeCursor(n: Int): String
        fun capsWanted(): Boolean
        fun settings()
        fun hide()
        fun pickIme()
    }

    var sink: Sink? = null
    var imeAction = EditorInfo.IME_ACTION_UNSPECIFIED

    private val prefs = Prefs(ctx)
    private val dm = resources.displayMetrics.density
    private fun dp(v: Float) = v * dm

    private var lang = prefs.lang
    private var page = Page.ABC
    private var shift = Shift.OFF
    private var enterIcon = Icon.ENTER

    private class KeyRect(val key: Key, val rect: RectF)

    private var rows: List<Row> = emptyList()
    private val rects = ArrayList<KeyRect>()
    private val gearR = RectF()
    private val soundR = RectF()
    private val pillR = RectF()
    private val hideR = RectF()

    private val toolbarH = dp(46f)
    private val gap = dp(5f)
    private val padH = dp(4f)
    private val bottomPad = dp(8f)
    private var rowH = dp(prefs.keyH.toFloat())

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var activeId = -1
    private var pressed: KeyRect? = null
    private var releasing: KeyRect? = null
    private var pressT = 0f
    private var releaseT = 0f
    private var pressAnim: ValueAnimator? = null
    private var releaseAnim: ValueAnimator? = null
    private var pressedTool = 0
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var downSpace = false
    private var longConsumed = false
    private var cursorMode = false
    private var lastCursorX = 0f
    private var lastShiftTap = 0L
    private var repeating = false
    private var repeatCount = 0

    private var alts: List<String>? = null
    private var altsLang = false
    private var altSel = 0
    private val altsBar = RectF()
    private var altCellW = 0f

    private var langFlashUntil = 0L
    private var ambientUntil = 0L
    private val startT = SystemClock.uptimeMillis()
    private var timeSec = 0f
    private var backdropBlur = false

    private val handler = Handler(Looper.getMainLooper())
    private val audio =
        ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var aurora: Bitmap? = null
    private var auroraKey = ""
    private var bgShader: BitmapShader? = null
    private var glass: RuntimeShader? = null
    private val gradCache = HashMap<String, Shader>()
    private var panelShader: Shader? = null
    private val tmp = RectF()
    private val panelPath = Path()

    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val glowP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
    }
    private val shaderP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(
            "sans-serif-medium", android.graphics.Typeface.NORMAL
        )
    }
    private val iconP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun pal() = GlassThemes.pal(prefs.theme)
    private fun locale() = if (lang == "ru") Locale("ru") else Locale.ROOT

    init {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                glass = RuntimeShader(LiquidGlass.AGSL)
            } catch (_: Throwable) {
                glass = null
            }
        }
        rebuild()
    }

    fun configureForField(info: EditorInfo?, caps: Boolean) {
        pause()
        val opts = info?.imeOptions ?: 0
        imeAction = opts and EditorInfo.IME_MASK_ACTION
        val multiline =
            (info?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        val noEnter = opts and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        enterIcon = when {
            multiline || noEnter -> Icon.ENTER
            imeAction == EditorInfo.IME_ACTION_GO -> Icon.GO
            imeAction == EditorInfo.IME_ACTION_SEARCH -> Icon.SEARCH
            imeAction == EditorInfo.IME_ACTION_SEND -> Icon.SEND
            imeAction == EditorInfo.IME_ACTION_DONE -> Icon.DONE
            imeAction == EditorInfo.IME_ACTION_NEXT -> Icon.NEXT
            else -> Icon.ENTER
        }
        val cls = (info?.inputType ?: InputType.TYPE_CLASS_TEXT) and
            InputType.TYPE_MASK_CLASS
        page = if (cls == InputType.TYPE_CLASS_NUMBER ||
            cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
        ) Page.SYM1 else Page.ABC
        lang = prefs.lang
        shift = if (caps && prefs.autocap && page == Page.ABC)
            Shift.ONCE else Shift.OFF
        rebuild()
        wake()
    }

    fun setBackdropBlur(enabled: Boolean) {
        if (backdropBlur == enabled) return
        backdropBlur = enabled
        gradCache.clear()
        panelShader = null
        invalidate()
    }

    fun reloadPrefs() {
        rowH = dp(prefs.keyH.toFloat())
        gradCache.clear()
        panelShader = null
        ensureAurora()
        rebuild()
    }

    fun pause() {
        handler.removeCallbacksAndMessages(null)
        pressAnim?.cancel()
        releaseAnim?.cancel()
        repeating = false
        alts = null
        pressed = null
        releasing = null
        pressedTool = 0
        cursorMode = false
        pressT = 0f
        releaseT = 0f
        invalidate()
    }

    override fun onDetachedFromWindow() {
        pause()
        super.onDetachedFromWindow()
    }

    private fun rebuild() {
        rows = Layouts.rows(lang, page, prefs.numberRow, enterIcon)
        if (width > 0) layoutKeys()
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val numH = rowH * 0.78f
        var h = toolbarH + dp(6f) + 4 * rowH + 3 * gap + bottomPad
        if (prefs.numberRow) h += numH + gap
        setMeasuredDimension(w, h.toInt() + 1)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        ensureAurora()
        gradCache.clear()
        panelShader = null
        layoutKeys()
    }

    private fun layoutKeys() {
        val w = width.toFloat()
        rects.clear()
        val chipH = dp(34f)
        val chipY = dp(6f)
        gearR.set(padH + dp(2f), chipY, padH + dp(2f) + dp(42f), chipY + chipH)
        soundR.set(gearR.right + gap, chipY, gearR.right + gap + dp(42f), chipY + chipH)
        hideR.set(w - padH - dp(2f) - dp(42f), chipY, w - padH - dp(2f), chipY + chipH)
        val pw = dp(136f)
        pillR.set(w / 2 - pw / 2, chipY, w / 2 + pw / 2, chipY + chipH)

        val n = rows.size
        if (n == 0) return
        val availH = height - toolbarH - dp(6f) - bottomPad - gap * (n - 1)
        val sumF = rows.sumOf { it.hFactor.toDouble() }.toFloat()
        val unitH = availH / sumF
        var y = toolbarH + dp(6f)
        for (row in rows) {
            val rh = unitH * row.hFactor
            val sumW = row.keys.sumOf { it.weight.toDouble() }.toFloat()
            val unit = (w - 2 * padH - gap * (row.keys.size - 1)) /
                (sumW + 2 * row.indent)
            var x = padH + row.indent * unit
            for (k in row.keys) {
                val kw = unit * k.weight
                rects.add(KeyRect(k, RectF(x, y, x + kw, y + rh)))
                x += kw + gap
            }
            y += rh + gap
        }
    }

    private fun ensureAurora() {
        if (width <= 0 || height <= 0) return
        val p = pal()
        val key = "${width}x$height#${p.name}"
        if (key == auroraKey && aurora != null) return
        auroraKey = key
        aurora = GlassThemes.aurora(width, height, p)
        val bs = BitmapShader(
            aurora!!, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP
        )
        bs.setLocalMatrix(Matrix().apply { setScale(0.5f, 0.5f) })
        bgShader = bs
        if (Build.VERSION.SDK_INT >= 33) glass?.setInputShader("uBg", bs)
        gradCache.clear()
        panelShader = null
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        timeSec = (now - startT) / 1000f
        ensureAurora()
        drawPanel(c)
        drawToolbar(c)

        val useShader =
            glass != null && bgShader != null && c.isHardwareAccelerated
        for (kr in rects) {
            if (kr !== pressed && kr !== releasing) drawKey(c, kr, 0f, useShader)
        }
        releasing?.let { drawKey(c, it, releaseT, useShader) }
        pressed?.let { drawKey(c, it, pressT, useShader) }
        drawPopup(c, useShader)
        drawLangFlash(c, useShader, now)

        if (now < langFlashUntil || (prefs.ambient && now < ambientUntil)) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawPanel(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val topR = dp(26f)
        panelPath.reset()
        panelPath.addRoundRect(
            0f, 0f, w, h,
            floatArrayOf(topR, topR, topR, topR, 0f, 0f, 0f, 0f),
            Path.Direction.CW
        )
        c.save()
        c.clipPath(panelPath)

        if (panelShader == null) {
            val g = prefs.glass
            val a1 = ((if (backdropBlur) 0.30f else 0.72f) + 0.22f * g)
                .coerceAtMost(0.94f)
            val a2 = (a1 + 0.06f).coerceAtMost(0.96f)
            panelShader = LinearGradient(
                0f, 0f, 0f, h,
                Color.argb((a1 * 255).toInt(), 10, 15, 34),
                Color.argb((a2 * 255).toInt(), 7, 10, 24),
                Shader.TileMode.CLAMP
            )
        }
        fillP.shader = panelShader
        fillP.alpha = 255
        c.drawRect(0f, 0f, w, h, fillP)
        fillP.shader = null

        aurora?.let {
            val dx = kotlin.math.sin(timeSec * 0.35f) * dp(6f)
            val dy = kotlin.math.cos(timeSec * 0.27f) * dp(6f)
            bmpP.alpha = if (backdropBlur) 72 else 96
            tmp.set(-dp(14f) + dx, -dp(14f) + dy, w + dp(14f) + dx, h + dp(14f) + dy)
            c.drawBitmap(it, null, tmp, bmpP)
        }

        val p = pal()
        glowP.shader = RadialGradient(
            w / 2, -h * 0.1f, w * 0.8f,
            (p.primary and 0x00FFFFFF) or 0x2E000000,
            p.primary and 0x00FFFFFF,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h * 0.6f, glowP)
        glowP.shader = null
        c.restore()

        strokeP.shader = LinearGradient(
            0f, 0f, w, 0f,
            intArrayOf(
                0x00FFFFFF,
                (p.primary and 0x00FFFFFF) or 0xE6000000.toInt(),
                (p.secondary and 0x00FFFFFF) or 0xE6000000.toInt(),
                0x00FFFFFF
            ),
            floatArrayOf(0f, 0.3f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        strokeP.strokeWidth = dp(1.4f)
        c.drawLine(dp(18f), dp(0.8f), w - dp(18f), dp(0.8f), strokeP)
        strokeP.shader = null
    }

    private fun shade(kind: String, w: Float, h: Float): Shader {
        val key = "$kind${w.toInt()}x${h.toInt()}"
        return gradCache.getOrPut(key) {
            val p = pal()
            when (kind) {
                "base" -> LinearGradient(
                    0f, 0f, 0f, h, 0x29FFFFFF, 0x0DFFFFFF,
                    Shader.TileMode.CLAMP
                )
                "edge" -> LinearGradient(
                    0f, 0f, w, h, 0x8CFFFFFF.toInt(), 0x14FFFFFF,
                    Shader.TileMode.CLAMP
                )
                "sheen" -> RadialGradient(
                    w * 0.3f, h * 0.14f, max(w, h) * 0.7f,
                    0x30FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
                )
                "glow" -> RadialGradient(
                    w / 2, h / 2, max(w, h) * 0.75f,
                    (p.primary and 0x00FFFFFF) or 0x8C000000.toInt(),
                    p.primary and 0x00FFFFFF, Shader.TileMode.CLAMP
                )
                "active" -> LinearGradient(
                    0f, 0f, w, h,
                    (p.primary and 0x00FFFFFF) or 0xE0000000.toInt(),
                    (p.secondary and 0x00FFFFFF) or 0xE0000000.toInt(),
                    Shader.TileMode.CLAMP
                )
                else -> LinearGradient(
                    0f, 0f, 0f, h, 0x29FFFFFF, 0x0DFFFFFF,
                    Shader.TileMode.CLAMP
                )
            }
        }
    }

    private fun glassRect(c: Canvas, r: RectF, rad: Float, press: Float) {
        val w = r.width()
        val h = r.height()
        if (press > 0f) {
            c.save()
            c.translate(r.left, r.top)
            glowP.shader = shade("glow", w, h)
            glowP.alpha = (press * 255).toInt()
            c.drawRect(-w * 0.25f, -h * 0.25f, w * 1.5f, h * 1.5f, glowP)
            glowP.shader = null
            glowP.alpha = 255
            c.restore()
        }
        val g = glass
        if (g != null && bgShader != null &&
            c.isHardwareAccelerated && Build.VERSION.SDK_INT >= 33
        ) {
            val p = pal()
            g.setFloatUniform("uOffset", r.left, r.top)
            g.setFloatUniform("uSize", w, h)
            g.setFloatUniform("uRadius", rad)
            g.setFloatUniform("uBezel", min(w, h) * 0.34f)
            g.setFloatUniform("uRefract", min(w, h) * 0.20f)
            g.setFloatUniform("uPress", press)
            g.setFloatUniform("uAlpha", prefs.glass)
            g.setFloatUniform("uTime", timeSec)
            g.setFloatUniform("uDm", dm)
            g.setFloatUniform(
                "uTintA",
                Color.red(p.primary) / 255f,
                Color.green(p.primary) / 255f,
                Color.blue(p.primary) / 255f
            )
            g.setFloatUniform(
                "uTintB",
                Color.red(p.secondary) / 255f,
                Color.green(p.secondary) / 255f,
                Color.blue(p.secondary) / 255f
            )
            shaderP.shader = g
            c.drawRoundRect(r, rad, rad, shaderP)
        } else {
            c.save()
            c.translate(r.left, r.top)
            val baseA = ((if (backdropBlur) 0.36f else 0.52f) +
                0.22f * prefs.glass).coerceAtMost(0.9f)
            fillP.color = Color.argb((baseA * 255).toInt(), 10, 14, 30)
            c.drawRoundRect(0f, 0f, w, h, rad, rad, fillP)
            fillP.shader = shade("base", w, h)
            fillP.color = Color.WHITE
            c.drawRoundRect(0f, 0f, w, h, rad, rad, fillP)
            fillP.shader = shade("sheen", w, h)
            c.drawRoundRect(0f, 0f, w, h, rad, rad, fillP)
            fillP.shader = null
            if (press > 0f) {
                fillP.color = Color.argb((press * 42).toInt(), 255, 255, 255)
                c.drawRoundRect(0f, 0f, w, h, rad, rad, fillP)
            }
            strokeP.shader = shade("edge", w, h)
            strokeP.strokeWidth = dp(1.3f)
            val i = dp(0.65f)
            c.drawRoundRect(i, i, w - i, h - i, rad, rad, strokeP)
            if (press > 0f) {
                strokeP.shader = null
                val p = pal()
                strokeP.color = p.primary
                strokeP.alpha = (press * 230).toInt()
                strokeP.strokeWidth = dp(1.8f)
                c.drawRoundRect(i, i, w - i, h - i, rad, rad, strokeP)
                strokeP.alpha = 255
            }
            strokeP.shader = null
            c.restore()
        }
    }

    private fun drawKey(c: Canvas, kr: KeyRect, press: Float, useShader: Boolean) {
        val r = kr.rect
        val s = 1f + 0.05f * press
        val cx = r.centerX()
        val cy = r.centerY()
        tmp.set(
            cx - r.width() * s / 2, cy - r.height() * s / 2,
            cx + r.width() * s / 2, cy + r.height() * s / 2
        )
        val rad = min(dp(prefs.corner.toFloat()), min(tmp.width(), tmp.height()) / 2)
        glassRect(c, tmp, rad, press)

        val k = kr.key
        val functional = k.kind != Kind.CHAR && k.kind != Kind.SPACE
        if (functional) {
            val p = pal()
            if (k.kind == Kind.SHIFT && shift != Shift.OFF) {
                fillP.shader = shade("active", tmp.width(), tmp.height())
                c.save()
                c.translate(tmp.left, tmp.top)
                c.drawRoundRect(0f, 0f, tmp.width(), tmp.height(), rad, rad, fillP)
                c.restore()
                fillP.shader = null
            } else {
                fillP.color = p.primary
                fillP.alpha = 40
                c.drawRoundRect(tmp, rad, rad, fillP)
                fillP.alpha = 255
            }
        }

        if (k.icon != null) {
            val size = min(tmp.width(), tmp.height()) * 0.5f
            val col = if (k.kind == Kind.SHIFT && shift != Shift.OFF)
                Color.WHITE else 0xEBEEF3FF.toInt()
            drawIcon(
                c, k.icon, tmp.centerX(), tmp.centerY(), size, col,
                fill = if (k.kind == Kind.SHIFT) shift != Shift.OFF else null
            )
            if (k.kind == Kind.SHIFT && shift == Shift.LOCK) {
                fillP.color = Color.WHITE
                c.drawRoundRect(
                    tmp.centerX() - size * 0.26f, tmp.bottom - dp(7f),
                    tmp.centerX() + size * 0.26f, tmp.bottom - dp(4.6f),
                    dp(1.2f), dp(1.2f), fillP
                )
            }
        } else if (k.kind == Kind.SPACE) {
            textP.color = if (cursorMode) pal().secondary else 0xB3F2F5FF.toInt()
            textP.textSize = dp(12.5f)
            val label = if (cursorMode) "‹  курсор  ›"
            else if (lang == "ru") "Русский" else "English"
            drawCentered(c, label, tmp)
        } else {
            textP.color = if (k.label.length > 2)
                0xD9EEF3FF.toInt() else 0xF5F2F5FF.toInt()
            textP.textSize = if (k.label.length > 2) tmp.height() * 0.30f
            else min(tmp.height() * 0.46f, tmp.width() * 0.6f)
            drawCentered(c, displayLabel(k), tmp)
        }
    }

    private fun displayLabel(k: Key): String =
        if (k.kind == Kind.CHAR && page == Page.ABC && shift != Shift.OFF)
            k.label.uppercase(locale()) else k.label

    private fun drawCentered(c: Canvas, s: String, r: RectF) {
        val fm = textP.fontMetrics
        c.drawText(s, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2, textP)
    }

    private fun drawToolbar(c: Canvas) {
        val chips = listOf(
            gearR to Icon.GEAR,
            soundR to if (prefs.sound) Icon.SOUND else Icon.SOUND_OFF,
            hideR to Icon.CHEVRON
        )
        val ids = listOf(1, 2, 4)
        for (i in chips.indices) {
            val (r, ic) = chips[i]
            glassRect(c, r, dp(12f), if (pressedTool == ids[i]) 0.5f else 0f)
            val col = if (ic == Icon.SOUND_OFF)
                0x80EEF3FF.toInt() else 0xE6EEF3FF.toInt()
            drawIcon(c, ic, r.centerX(), r.centerY(), dp(19f), col)
        }
        glassRect(c, pillR, dp(17f), if (pressedTool == 3) 0.5f else 0f)
        drawIcon(
            c, Icon.GLOBE, pillR.left + dp(18f), pillR.centerY(),
            dp(15f), 0xCCF2F5FF.toInt()
        )
        textP.color = 0xF2F2F5FF.toInt()
        textP.textSize = dp(13f)
        val fm = textP.fontMetrics
        c.drawText(
            if (lang == "ru") "Русский" else "English",
            pillR.centerX() + dp(9f),
            pillR.centerY() - (fm.ascent + fm.descent) / 2, textP
        )
    }

    private fun drawPopup(c: Canvas, useShader: Boolean) {
        val kr = pressed ?: return
        val r = kr.rect
        val a = alts
        if (a != null) {
            val m = a.size
            altCellW = if (altsLang) dp(92f) else max(r.width() * 1.05f, dp(44f))
            val bw = altCellW * m + dp(8f)
            val bh = max(r.height() * 1.05f, dp(46f))
            val bx = (r.centerX() - bw / 2).coerceIn(dp(3f), width - bw - dp(3f))
            val by = max(dp(2f), r.top - bh - dp(6f))
            altsBar.set(bx, by, bx + bw, by + bh)
            glassRect(c, altsBar, dp(16f), 0.08f)
            for (i in 0 until m) {
                val cellL = bx + dp(4f) + i * altCellW
                tmp.set(
                    cellL + dp(2f), by + dp(3f),
                    cellL + altCellW - dp(2f), by + bh - dp(3f)
                )
                if (i == altSel) {
                    fillP.shader = shade("active", tmp.width(), tmp.height())
                    c.save()
                    c.translate(tmp.left, tmp.top)
                    c.drawRoundRect(
                        0f, 0f, tmp.width(), tmp.height(),
                        dp(11f), dp(11f), fillP
                    )
                    c.restore()
                    fillP.shader = null
                }
                textP.color = if (i == altSel) Color.WHITE else 0xCCF2F5FF.toInt()
                textP.textSize = if (altsLang) dp(14f) else dp(20f)
                drawCentered(c, a[i], tmp)
            }
            return
        }
        val k = kr.key
        if (k.kind == Kind.CHAR && !cursorMode && !repeating && !longConsumed) {
            val bw = max(r.width() * 1.25f, dp(46f))
            val bottom = r.top + dp(6f)
            val top = max(dp(2f), bottom - r.height() * 1.30f)
            val bx = (r.centerX() - bw / 2).coerceIn(dp(3f), width - bw - dp(3f))
            tmp.set(bx, top, bx + bw, bottom)
            glassRect(c, tmp, dp(14f), 0.10f)
            textP.color = Color.WHITE
            textP.textSize = min(tmp.height() * 0.55f, tmp.width() * 0.6f)
            drawCentered(c, displayLabel(k), tmp)
        }
    }

    private fun drawLangFlash(c: Canvas, useShader: Boolean, now: Long) {
        if (now >= langFlashUntil) return
        val w = dp(160f)
        val h = dp(48f)
        tmp.set(
            width / 2 - w / 2, toolbarH + dp(14f),
            width / 2 + w / 2, toolbarH + dp(14f) + h
        )
        glassRect(c, tmp, dp(20f), 0.12f)
        textP.color = Color.WHITE
        textP.textSize = dp(16f)
        drawCentered(c, if (lang == "ru") "Русский" else "English", tmp)
    }

    private class IconSpec(val path: Path, val fill: Boolean, val overlay: Path? = null)

    private fun drawIcon(
        c: Canvas, icon: Icon, cx: Float, cy: Float,
        size: Float, color: Int, fill: Boolean? = null
    ) {
        val spec = ICONS[icon] ?: return
        c.save()
        c.translate(cx - size / 2, cy - size / 2)
        c.scale(size / 24f, size / 24f)
        iconP.color = color
        iconP.strokeWidth = dp(1.7f) * 24f / size
        iconP.style = if (fill ?: spec.fill) Paint.Style.FILL else Paint.Style.STROKE
        c.drawPath(spec.path, iconP)
        spec.overlay?.let {
            iconP.style = Paint.Style.STROKE
            c.drawPath(it, iconP)
        }
        c.restore()
    }

    companion object {
        private const val LONG_MS = 380L
        private val ICONS: Map<Icon, IconSpec> = buildIcons()

        private fun buildIcons(): Map<Icon, IconSpec> {
            fun p(f: Path.() -> Unit) = Path().apply(f)
            val m = HashMap<Icon, IconSpec>()
            m[Icon.SHIFT] = IconSpec(p {
                moveTo(12f, 3.2f); lineTo(20.6f, 11.8f); lineTo(15.6f, 11.8f)
                lineTo(15.6f, 19.2f); lineTo(8.4f, 19.2f); lineTo(8.4f, 11.8f)
                lineTo(3.4f, 11.8f); close()
            }, fill = false)
            m[Icon.BACKSPACE] = IconSpec(p {
                moveTo(8.6f, 4.8f); lineTo(19.6f, 4.8f)
                quadTo(21.6f, 4.8f, 21.6f, 6.8f)
                lineTo(21.6f, 17.2f); quadTo(21.6f, 19.2f, 19.6f, 19.2f)
                lineTo(8.6f, 19.2f); lineTo(2.8f, 12f); close()
                moveTo(11.6f, 9.4f); lineTo(16.8f, 14.6f)
                moveTo(16.8f, 9.4f); lineTo(11.6f, 14.6f)
            }, false)
            m[Icon.ENTER] = IconSpec(p {
                moveTo(20.2f, 5.6f); lineTo(20.2f, 10.6f)
                quadTo(20.2f, 13.8f, 17f, 13.8f); lineTo(6.4f, 13.8f)
                moveTo(10.2f, 9.6f); lineTo(6f, 13.8f); lineTo(10.2f, 18f)
            }, false)
            m[Icon.GLOBE] = IconSpec(p {
                addCircle(12f, 12f, 8.6f, Path.Direction.CW)
                addOval(RectF(8.2f, 3.4f, 15.8f, 20.6f), Path.Direction.CW)
                moveTo(3.4f, 12f); lineTo(20.6f, 12f)
                moveTo(5f, 7.4f); lineTo(19f, 7.4f)
                moveTo(5f, 16.6f); lineTo(19f, 16.6f)
            }, false)
            m[Icon.GEAR] = IconSpec(p {
                addCircle(12f, 12f, 3.4f, Path.Direction.CW)
                for (i in 0 until 8) {
                    val a = Math.PI * i / 4
                    val ca = Math.cos(a).toFloat()
                    val sa = Math.sin(a).toFloat()
                    moveTo(12 + ca * 6.6f, 12 + sa * 6.6f)
                    lineTo(12 + ca * 9.4f, 12 + sa * 9.4f)
                }
            }, false)
            m[Icon.CHEVRON] = IconSpec(p {
                moveTo(7f, 9.6f); lineTo(12f, 14.6f); lineTo(17f, 9.6f)
            }, false)
            m[Icon.SEARCH] = IconSpec(p {
                addCircle(10.6f, 10.6f, 5.6f, Path.Direction.CW)
                moveTo(14.8f, 14.8f); lineTo(19.6f, 19.6f)
            }, false)
            m[Icon.SEND] = IconSpec(p {
                moveTo(3.2f, 11.4f); lineTo(20.8f, 4.2f)
                lineTo(13.8f, 20.6f); lineTo(10.9f, 13.3f); close()
            }, true)
            m[Icon.DONE] = IconSpec(p {
                moveTo(5f, 12.6f); lineTo(10f, 17.6f); lineTo(19f, 7.6f)
            }, false)
            val go = p {
                moveTo(4f, 12f); lineTo(19f, 12f)
                moveTo(13.4f, 6.4f); lineTo(19.4f, 12f); lineTo(13.4f, 17.6f)
            }
            m[Icon.GO] = IconSpec(go, false)
            m[Icon.NEXT] = IconSpec(go, false)
            val speaker = p {
                moveTo(4f, 9.2f); lineTo(8f, 9.2f); lineTo(13f, 4.8f)
                lineTo(13f, 19.2f); lineTo(8f, 14.8f); lineTo(4f, 14.8f); close()
            }
            m[Icon.SOUND] = IconSpec(speaker, true, p {
                moveTo(16f, 9f); quadTo(18.6f, 12f, 16f, 15f)
                moveTo(18.4f, 6.8f); quadTo(22.4f, 12f, 18.4f, 17.2f)
            })
            m[Icon.SOUND_OFF] = IconSpec(speaker, true, p {
                moveTo(16f, 9.5f); lineTo(21f, 14.5f)
                moveTo(21f, 9.5f); lineTo(16f, 14.5f)
            })
            return m
        }
    }

    private fun pressTo(target: Float) {
        pressAnim?.cancel()
        pressAnim = ValueAnimator.ofFloat(pressT, target).apply {
            duration = 110
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                pressT = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun releaseFrom(start: Float) {
        releaseAnim?.cancel()
        releaseT = start
        releaseAnim = ValueAnimator.ofFloat(start, 0f).apply {
            duration = 160
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                releaseT = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        releaseAnim?.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) {
                releasing = null
                invalidate()
            }
        })
    }

    private fun releasePress() {
        releasing = pressed
        releaseFrom(pressT)
        pressAnim?.cancel()
        pressed = null
        pressT = 0f
        invalidate()
    }

    private fun wake(ms: Long = 3500L) {
        ambientUntil = max(ambientUntil, SystemClock.uptimeMillis() + ms)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                activeId = e.getPointerId(0)
                wake()
                handleDown(e.x, e.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                commitCurrentQuick()
                val i = e.actionIndex
                activeId = e.getPointerId(i)
                handleDown(e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(activeId)
                if (i >= 0) handleMove(e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_UP -> {
                val i = e.findPointerIndex(activeId)
                if (i >= 0) handleUp(e.getX(i), e.getY(i))
                activeId = -1
            }
            MotionEvent.ACTION_CANCEL -> pause()
        }
        return true
    }

    private fun commitCurrentQuick() {
        handler.removeCallbacks(longPress)
        stopRepeat()
        if (alts == null && !cursorMode && !longConsumed && pressedTool == 0) {
            pressed?.let { commitKey(it.key) }
        }
        alts = null
        cursorMode = false
        pressed = null
        pressedTool = 0
        pressT = 0f
        pressAnim?.cancel()
    }

    private fun handleDown(x: Float, y: Float) {
        downX = x
        downY = y
        moved = false
        longConsumed = false
        cursorMode = false
        downSpace = false
        val t = toolAt(x, y)
        if (t > 0) {
            pressedTool = t
            invalidate()
            return
        }
        val kr = keyAt(x, y) ?: return
        pressed = kr
        downSpace = kr.key.kind == Kind.SPACE
        pressTo(1f)
        feedbackFor(kr.key)
        handler.postDelayed(longPress, LONG_MS)
        invalidate()
    }

    private fun handleMove(x: Float, y: Float) {
        if (alts != null) {
            updateAltSel(x)
            return
        }
        if (pressedTool > 0) return
        val kr = pressed ?: return
        if (cursorMode) {
            cursorStep(x)
            return
        }
        val dx = x - downX
        val dy = y - downY
        if (!moved && hypot(dx, dy) > slop) {
            moved = true
            handler.removeCallbacks(longPress)
        }
        if (downSpace && abs(dx) > dp(16f) && abs(dx) > abs(dy) * 1.3f) {
            cursorMode = true
            lastCursorX = x
            handler.removeCallbacks(longPress)
            tick()
            invalidate()
            return
        }
        if (moved && !longConsumed && !repeating) {
            val under = keyAt(x, y)
            if (under != null && under !== kr) {
                releasing = kr
                releaseFrom(pressT)
                pressed = under
                downSpace = under.key.kind == Kind.SPACE
                pressAnim?.cancel()
                pressT = 1f
                feedbackFor(under.key)
                invalidate()
            }
        }
    }

    private fun handleUp(x: Float, y: Float) {
        handler.removeCallbacks(longPress)
        stopRepeat()
        if (alts != null) {
            commitAlt()
            alts = null
            releasePress()
            return
        }
        if (cursorMode) {
            cursorMode = false
            releasePress()
            return
        }
        if (pressedTool > 0) {
            val was = pressedTool
            pressedTool = 0
            if (toolAt(x, y) == was) doTool(was)
            invalidate()
            return
        }
        val kr = pressed
        if (kr != null && !longConsumed) commitKey(kr.key)
        releasePress()
    }

    private fun cursorStep(x: Float) {
        val steps = ((x - lastCursorX) / dp(22f)).toInt()
        if (steps != 0) {
            repeat(abs(steps)) { sink?.cursor(if (steps > 0) 1 else -1) }
            lastCursorX += steps * dp(22f)
            tick()
        }
    }

    private fun updateAltSel(x: Float) {
        val a = alts ?: return
        val i = ((x - altsBar.left - dp(4f)) / altCellW)
            .toInt().coerceIn(0, a.size - 1)
        if (i != altSel) {
            altSel = i
            tick()
            invalidate()
        }
    }

    private fun keyAt(x: Float, y: Float): KeyRect? {
        if (y < toolbarH + dp(4f)) return null
        var best: KeyRect? = null
        var bestDx = Float.MAX_VALUE
        for (kr in rects) {
            val r = kr.rect
            if (y >= r.top - gap * 0.5f && y <= r.bottom + gap * 0.5f) {
                val dx = when {
                    x < r.left -> r.left - x
                    x > r.right -> x - r.right
                    else -> 0f
                }
                if (dx < bestDx) {
                    bestDx = dx
                    best = kr
                }
            }
        }
        return best
    }

    private fun toolAt(x: Float, y: Float): Int = when {
        gearR.contains(x, y) -> 1
        soundR.contains(x, y) -> 2
        pillR.contains(x, y) -> 3
        hideR.contains(x, y) -> 4
        else -> 0
    }

    private fun doTool(t: Int) {
        when (t) {
            1 -> sink?.settings()
            2 -> {
                prefs.sound = !prefs.sound
                if (prefs.sound) tick()
                invalidate()
            }
            3 -> setLang(if (lang == "ru") "en" else "ru")
            4 -> sink?.hide()
        }
    }

    private fun commitKey(k: Key) {
        when (k.kind) {
            Kind.CHAR -> {
                var s = k.text
                if (page == Page.ABC && shift != Shift.OFF)
                    s = s.uppercase(locale())
                sink?.text(s)
                if (shift == Shift.ONCE) {
                    shift = Shift.OFF
                    invalidate()
                }
            }
            Kind.SPACE -> {
                val before = sink?.beforeCursor(2) ?: ""
                if (prefs.doubleSpace && before.length == 2 &&
                    before[1] == ' ' && before[0].isLetter()
                ) {
                    sink?.deleteBack(1)
                    sink?.text(". ")
                } else {
                    sink?.text(" ")
                }
                maybeCaps()
            }
            Kind.BACKSPACE -> sink?.backspace()
            Kind.ENTER -> {
                sink?.enter(imeAction)
                maybeCaps()
            }
            Kind.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                shift = if (now - lastShiftTap < 320L) Shift.LOCK
                else when (shift) {
                    Shift.OFF -> Shift.ONCE
                    Shift.ONCE -> Shift.OFF
                    Shift.LOCK -> Shift.OFF
                }
                lastShiftTap = now
                invalidate()
            }
            Kind.MODE_SYM -> {
                page = Page.SYM1
                rebuild()
            }
            Kind.MODE_SYM2 -> {
                page = Page.SYM2
                rebuild()
            }
            Kind.MODE_ABC -> {
                page = Page.ABC
                rebuild()
            }
            Kind.GLOBE -> setLang(if (lang == "ru") "en" else "ru")
        }
    }

    private fun commitAlt() {
        val a = alts ?: return
        if (altsLang) {
            setLang(if (altSel == 0) "ru" else "en")
        } else {
            sink?.text(a[altSel])
            if (shift == Shift.ONCE) {
                shift = Shift.OFF
                invalidate()
            }
        }
    }

    private fun setLang(l: String) {
        if (l == lang) return
        lang = l
        prefs.lang = l
        if (page != Page.ABC) page = Page.ABC
        langFlashUntil = SystemClock.uptimeMillis() + 900L
        wake(900L)
        rebuild()
    }

    private fun maybeCaps() {
        if (prefs.autocap && shift == Shift.OFF &&
            page == Page.ABC && sink?.capsWanted() == true
        ) {
            shift = Shift.ONCE
            invalidate()
        }
    }

    private fun altsFor(k: Key): List<String> {
        if (k.alts.isEmpty()) return emptyList()
        return if (page == Page.ABC && shift != Shift.OFF)
            k.alts.map { it.uppercase(locale()) } else k.alts
    }

    private val longPress = Runnable {
        val kr = pressed ?: return@Runnable
        when (kr.key.kind) {
            Kind.BACKSPACE -> startRepeat()
            Kind.SPACE -> {
                altsLang = true
                alts = listOf("Русский", "English")
                altSel = if (lang == "ru") 0 else 1
                strong()
                invalidate()
            }
            Kind.GLOBE -> {
                longConsumed = true
                sink?.pickIme()
            }
            Kind.SHIFT -> {
                longConsumed = true
                shift = Shift.LOCK
                strong()
                invalidate()
            }
            Kind.CHAR -> {
                val a = altsFor(kr.key)
                if (a.isNotEmpty()) {
                    alts = a
                    altsLang = false
                    altSel = 0
                    strong()
                    invalidate()
                }
            }
            else -> {}
        }
    }

    private val repeatRun = object : Runnable {
        override fun run() {
            if (!repeating) return
            sink?.backspace()
            tick()
            repeatCount++
            handler.postDelayed(this, if (repeatCount > 14) 35L else 60L)
        }
    }

    private fun startRepeat() {
        repeating = true
        repeatCount = 0
        longConsumed = true
        handler.post(repeatRun)
    }

    private fun stopRepeat() {
        repeating = false
        handler.removeCallbacks(repeatRun)
    }

    private fun feedbackFor(k: Key) {
        if (prefs.haptics)
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (prefs.sound) {
            val fx = when (k.kind) {
                Kind.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                Kind.BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE
                Kind.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            audio.playSoundEffect(fx)
        }
    }

    private fun tick() {
        if (prefs.haptics)
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun strong() {
        if (prefs.haptics)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}