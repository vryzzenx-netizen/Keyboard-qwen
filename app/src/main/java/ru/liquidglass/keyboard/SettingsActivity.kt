package ru.liquidglass.keyboard

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider

class SettingsActivity : AppCompatActivity(), KeyboardView.Sink {

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var bg: ImageView
    private lateinit var scroll: ScrollView
    private lateinit var header: TextView
    private lateinit var status: TextView
    private lateinit var field: EditText
    private lateinit var preview: KeyboardView
    private lateinit var glassCard: LinearLayout
    private val chips = ArrayList<TextView>()
    private val sliders = ArrayList<Slider>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun pal() = GlassThemes.pal(prefs.theme)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        root = FrameLayout(this)
        bg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))
        val scrim = android.view.View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xB3070B18.toInt(), 0xE6070B18.toInt()))
        }
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))

        scroll = ScrollView(ContextThemeWrapper(this, R.style.GlassScroll))
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(30))
        }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        header = label("Liquid Glass", 34f, Color.WHITE, true)
        content.addView(header)
        content.addView(label("Стеклянная клавиатура · Русский / English · Все символы", 14f, 0xFF9AA7C7.toInt()))
        space(content, 14)

        // --- Подключение ---
        val setup = card("Подключение")
        content.addView(setup)
        status = TextView(this).apply {
            textSize = 13f
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = glassBg(14, 0x14FFFFFF, 0x26FFFFFF)
        }
        setup.addView(status)
        space(setup, 10)
        button(setup, "1 · Включить клавиатуру в настройках Android") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        space(setup, 8)
        button(setup, "2 · Выбрать Liquid Glass сейчас") {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        space(setup, 10)
        setup.addView(label(
            "Размытие фона работает на Android 12+, преломление Liquid Glass — на Android 13+. " +
                "На более старых версиях включается мягкий стеклянный режим. Клавиатура не имеет доступа к сети.",
            12f, 0xFF9AA7C7.toInt()))

        // --- Предпросмотр ---
        val prevCard = card("Живой предпросмотр")
        content.addView(prevCard)
        field = EditText(this).apply {
            background = glassBg(18, 0x12FFFFFF, 0x26FFFFFF)
            setTextColor(0xFFF2F5FF.toInt())
            setHintTextColor(0xFF9AA7C7.toInt())
            hint = "Потренируйтесь здесь…"
            textSize = 17f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minLines = 2
            maxLines = 5
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            showSoftInputOnFocus = false
            setText("Привет! Hello :) Символы: 123-):781?,!&/")
            setSelection(text.length)
        }
        prevCard.addView(field, LinearLayout.LayoutParams(-1, -2))
        space(prevCard, 10)
        preview = KeyboardView(this)
        preview.sink = this
        preview.configureForField(null, true)
        prevCard.addView(preview, LinearLayout.LayoutParams(-1, -2))

        // --- Стекло ---
        glassCard = card("Стекло и фон")
        content.addView(glassCard)
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        glassCard.addView(chipRow, LinearLayout.LayoutParams(-1, -2))
        GlassThemes.all.forEachIndexed { i, p ->
            val chip = TextView(this).apply {
                text = p.name
                textSize = 12.5f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(11), dp(4), dp(11))
                isClickable = true
                setOnClickListener { prefs.theme = i; refreshTheme() }
            }
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.marginStart = if (i == 0) 0 else dp(6)
            chipRow.addView(chip, lp)
            chips.add(chip)
        }
        space(glassCard, 12)
        slider(glassCard, "Размытие фона", 0, 80, prefs.blur, " dp") {
            prefs.blur = it
            preview.setBackdropBlur(it > 0)
        }
        slider(glassCard, "Плотность стекла", 20, 90, (prefs.glass * 100).toInt(), "%") {
            prefs.glass = it / 100f
            preview.reloadPrefs()
        }
        slider(glassCard, "Скругление клавиш", 8, 26, prefs.corner, " dp") {
            prefs.corner = it
            preview.reloadPrefs()
        }
        slider(glassCard, "Высота клавиш", 44, 64, prefs.keyH, " dp") {
            prefs.keyH = it
            preview.reloadPrefs()
        }
        switch(glassCard, "Живое свечение авроры", prefs.ambient) {
            prefs.ambient = it; preview.reloadPrefs()
        }

        // --- Поведение ---
        val beh = card("Поведение")
        content.addView(beh)
        switch(beh, "Ряд цифр над буквами", prefs.numberRow) { prefs.numberRow = it; preview.reloadPrefs() }
        switch(beh, "Автозаглавные в начале предложения", prefs.autocap) { prefs.autocap = it }
        switch(beh, "Точка двойным пробелом", prefs.doubleSpace) { prefs.doubleSpace = it }
        switch(beh, "Звук клавиш", prefs.sound) { prefs.sound = it; preview.reloadPrefs() }
        switch(beh, "Виброотклик", prefs.haptics) { prefs.haptics = it }

        content.addView(label(
            "Глобус — смена RU/EN · удержание клавиши — доп. символы · свайп по пробелу — курсор · " +
                "удержание пробела — выбор языка · двойной Shift — Caps Lock",
            12f, 0xFF9AA7C7.toInt()))
        space(content, 10)
        content.addView(label("Сборка: GitHub Actions → артефакт app-debug.apk · v1.0", 11f, 0xFF6B7797.toInt()))

        root.post { refreshTheme() }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_INPUT_METHODS)
            ?.contains(packageName) == true
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith(packageName) == true
        when {
            selected -> { status.text = "✓ Активна прямо сейчас"; status.setTextColor(0xFF3DDC97.toInt()) }
            enabled -> { status.text = "Включена — выбери её кнопкой 2"; status.setTextColor(0xFFFFB454.toInt()) }
            else -> { status.text = "Пока не включена — нажми кнопку 1"; status.setTextColor(0xFFFF5470.toInt()) }
        }
    }

    private fun refreshTheme() {
        val p = pal()
        if (root.width > 0) bg.setImageBitmap(GlassThemes.aurora(root.width, root.height, p))
        if (header.width > 0) {
            header.paint.shader = LinearGradient(0f, 0f, header.width.toFloat(), 0f,
                p.primary, p.secondary, Shader.TileMode.CLAMP)
            header.invalidate()
        }
        chips.forEachIndexed { i, chip ->
            val sel = i == prefs.theme
            val palI = GlassThemes.all[i]
            chip.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(palI.primary, palI.secondary)).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(if (sel) 2 else 1), if (sel) Color.WHITE else 0x40FFFFFF)
            }
            chip.text = if (sel) "✓ ${palI.name}" else palI.name
            chip.alpha = if (sel) 1f else 0.8f
        }
        sliders.forEach { s ->
            s.thumbTintList = ColorStateList.valueOf(p.primary)
            s.trackActiveTintList = ColorStateList.valueOf(p.primary)
            s.haloTintList = ColorStateList.valueOf((p.primary and 0x00FFFFFF) or 0x33000000)
        }
        preview.reloadPrefs()
    }

    // ---------- Помощники UI ----------

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = t; textSize = size; setTextColor(color)
            if (bold) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }

    private fun space(parent: LinearLayout, h: Int) {
        parent.addView(android.view.View(this), LinearLayout.LayoutParams(-1, dp(h)))
    }

    private fun glassBg(radius: Int, fill: Int, stroke: Int) =
        GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun card(title: String): LinearLayout {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.background = glassBg(24, 0x0FFFFFFF, 0x22FFFFFF)
        l.setPadding(dp(16), dp(14), dp(16), dp(16))
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.bottomMargin = dp(16)
        l.layoutParams = lp
        val t = label(title.uppercase(), 12f, 0xFF9AA7C7.toInt(), true)
        t.letterSpacing = 0.12f
        l.addView(t)
        space(l, 10)
        return l
    }

    private fun button(parent: LinearLayout, text: String, onClick: () -> Unit) {
        val b = MaterialButton(this)
        b.text = text
        b.isAllCaps = false
        b.textSize = 14f
        b.setTextColor(Color.WHITE)
        b.backgroundTintList = ColorStateList.valueOf(0x14FFFFFF)
        b.strokeColor = ColorStateList.valueOf(0x2EFFFFFF)
        b.strokeWidth = dp(1)
        b.cornerRadius = dp(18)
        b.insetTop = 0; b.insetBottom = 0
        b.minHeight = dp(48)
        b.setOnClickListener { onClick() }
        parent.addView(b, LinearLayout.LayoutParams(-1, -2))
    }

    private fun slider(parent: LinearLayout, name: String, from: Int, to: Int, value: Int, unit: String, onChange: (Int) -> Unit) {
        val cap = label("$name · $value$unit", 13.5f, 0xFFF2F5FF.toInt())
        parent.addView(cap)
        val s = Slider(this)
        s.valueFrom = from.toFloat()
        s.valueTo = to.toFloat()
        s.stepSize = 1f
        s.value = value.toFloat().coerceIn(from.toFloat(), to.toFloat())
        s.trackInactiveTintList = ColorStateList.valueOf(0x24FFFFFF)
        s.addOnChangeListener { _, v, _ ->
            cap.text = "$name · ${v.toInt()}$unit"
            onChange(v.toInt())
        }
        parent.addView(s, LinearLayout.LayoutParams(-1, -2))
        sliders.add(s)
    }

    private fun switch(parent: LinearLayout, name: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val s = MaterialSwitch(this)
        s.text = name
        s.textSize = 15f
        s.setTextColor(0xFFF2F5FF.toInt())
        s.isChecked = checked
        s.setPadding(0, dp(8), 0, dp(8))
        s.setOnCheckedChangeListener { _, v -> onChange(v) }
        parent.addView(s, LinearLayout.LayoutParams(-1, -2))
    }

    // ---------- Sink живого предпросмотра ----------

    override fun text(s: String) {
        val a = minOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        val b = maxOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        field.text.replace(a, b, s)
    }

    override fun backspace() {
        val a = field.selectionStart; val b = field.selectionEnd
        if (a != b) {
            field.text.delete(minOf(a, b), maxOf(a, b))
        } else if (a > 0) {
            val cp = Character.charCount(Character.codePointBefore(field.text, a))
            field.text.delete(a - cp, a)
        }
    }

    override fun deleteBack(n: Int) { repeat(n) { backspace() } }

    override fun enter(action: Int) { text("\n") }

    override fun cursor(dir: Int) {
        field.setSelection((field.selectionStart + dir).coerceIn(0, field.length()))
    }

    override fun beforeCursor(n: Int): String {
        val sel = field.selectionStart.coerceAtLeast(0)
        return field.text.substring(maxOf(0, sel - n), sel)
    }

    override fun capsWanted(): Boolean {
        val before = beforeCursor(2)
        return before.isEmpty() || before.endsWith(". ") || before.endsWith("! ") ||
            before.endsWith("? ") || before.endsWith("\n")
    }

    override fun settings() { scroll.smoothScrollTo(0, glassCard.top) }

    override fun hide() { field.clearFocus(); scroll.smoothScrollTo(0, 0) }

    override fun pickIme() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }
}