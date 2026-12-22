package ru.liquidglass.keyboard

import android.content.Context

/** Все настройки клавиатуры. Меняются вживую из SettingsActivity. */
class Prefs(c: Context) {
    private val sp = c.getSharedPreferences("liquid_glass", Context.MODE_PRIVATE)

    var theme: Int
        get() = sp.getInt("theme", 0)
        set(v) { sp.edit().putInt("theme", v).apply() }

    /** Радиус системного размытия позади окна клавиатуры, dp (Android 12+). */
    var blur: Int
        get() = sp.getInt("blur", 44)
        set(v) { sp.edit().putInt("blur", v).apply() }

    /** Плотность стекла 0.2..0.9. */
    var glass: Float
        get() = sp.getFloat("glass", 0.55f)
        set(v) { sp.edit().putFloat("glass", v).apply() }

    /** Скругление клавиш, dp. */
    var corner: Int
        get() = sp.getInt("corner", 15)
        set(v) { sp.edit().putInt("corner", v).apply() }

    /** Высота ряда клавиш, dp. */
    var keyH: Int
        get() = sp.getInt("keyH", 52)
        set(v) { sp.edit().putInt("keyH", v).apply() }

    var numberRow: Boolean
        get() = sp.getBoolean("numberRow", false)
        set(v) { sp.edit().putBoolean("numberRow", v).apply() }

    var sound: Boolean
        get() = sp.getBoolean("sound", true)
        set(v) { sp.edit().putBoolean("sound", v).apply() }

    var haptics: Boolean
        get() = sp.getBoolean("haptics", true)
        set(v) { sp.edit().putBoolean("haptics", v).apply() }

    var ambient: Boolean
        get() = sp.getBoolean("ambient", true)
        set(v) { sp.edit().putBoolean("ambient", v).apply() }

    var autocap: Boolean
        get() = sp.getBoolean("autocap", true)
        set(v) { sp.edit().putBoolean("autocap", v).apply() }

    var doubleSpace: Boolean
        get() = sp.getBoolean("doubleSpace", true)
        set(v) { sp.edit().putBoolean("doubleSpace", v).apply() }

    var lang: String
        get() = sp.getString("lang", "ru") ?: "ru"
        set(v) { sp.edit().putString("lang", v).apply() }
}