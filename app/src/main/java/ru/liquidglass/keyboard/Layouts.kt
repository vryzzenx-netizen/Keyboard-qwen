package ru.liquidglass.keyboard

enum class Kind { CHAR, SPACE, SHIFT, BACKSPACE, ENTER, MODE_SYM, MODE_SYM2, MODE_ABC, GLOBE }
enum class Icon { SHIFT, BACKSPACE, ENTER, GLOBE, GEAR, CHEVRON, SEARCH, GO, SEND, DONE, NEXT, SOUND, SOUND_OFF }
enum class Page { ABC, SYM1, SYM2 }
enum class Shift { OFF, ONCE, LOCK }

data class Key(
    val label: String,
    val text: String = label,
    val kind: Kind = Kind.CHAR,
    val weight: Float = 1f,
    val icon: Icon? = null,
    val alts: List<String> = emptyList()
)

data class Row(val keys: List<Key>, val indent: Float = 0f, val hFactor: Float = 1f)

/** Дополнительные символы по долгому нажатию. */
private val ALTS: Map<String, List<String>> = mapOf(
    // Русские
    "е" to listOf("ё"), "ь" to listOf("ъ"), "ъ" to listOf("ь"),
    // Английские диакритики
    "a" to listOf("à", "á", "â", "ä", "å", "æ", "ā"),
    "e" to listOf("è", "é", "ê", "ë", "ē"),
    "i" to listOf("ì", "í", "î", "ï", "ī"),
    "o" to listOf("ò", "ó", "ô", "ö", "õ", "ø", "œ"),
    "u" to listOf("ù", "ú", "û", "ü", "ū"),
    "c" to listOf("ç", "ć", "č"), "s" to listOf("ß", "ś", "š"),
    "n" to listOf("ñ", "ń"), "y" to listOf("ý", "ÿ"),
    "z" to listOf("ž", "ź", "ż"), "l" to listOf("ł"),
    // Пунктуация и валюта
    "-" to listOf("–", "—", "•"), "." to listOf("…"), "," to listOf(";", ":"),
    "?" to listOf("¿"), "!" to listOf("¡"), "'" to listOf("ʼ", "`"),
    "\"" to listOf("«", "»", "„", "“", "”"),
    "₽" to listOf("$", "€", "£", "¥"), "$" to listOf("₽", "€", "£", "¥"),
    "€" to listOf("₽", "$", "£"), "£" to listOf("₽", "$", "€"),
    "&" to listOf("§"), "%" to listOf("‰"), "#" to listOf("№"),
    "(" to listOf("[", "{"), ")" to listOf("]", "}"),
    "/" to listOf("\\"), "=" to listOf("≠", "≈"), "*" to listOf("★", "☆")
)

object Layouts {

    private fun ch(c: String) = Key(label = c, text = c, alts = ALTS[c] ?: emptyList())
    private fun chars(s: String) = s.map { ch(it.toString()) }

    private fun shiftKey() = Key("", kind = Kind.SHIFT, weight = 1.45f, icon = Icon.SHIFT)
    private fun backKey() = Key("", kind = Kind.BACKSPACE, weight = 1.45f, icon = Icon.BACKSPACE)
    private fun globeKey() = Key("", kind = Kind.GLOBE, weight = 1f, icon = Icon.GLOBE)
    private fun spaceKey() = Key("space", kind = Kind.SPACE, weight = 4.4f)

    fun rows(lang: String, page: Page, numberRow: Boolean, enterIcon: Icon): List<Row> {
        val out = ArrayList<Row>()

        if (page == Page.ABC && numberRow) {
            out += Row(chars("1234567890"), 0f, 0.78f)
        }

        when (page) {
            Page.ABC -> if (lang == "ru") {
                out += Row(chars("йцукенгшщзх"))
                out += Row(chars("фывапролджэ"))
                out += Row(listOf(shiftKey()) + chars("ячсмитьбюё") + listOf(backKey()))
            } else {
                out += Row(chars("qwertyuiop"))
                out += Row(chars("asdfghjkl"), indent = 0.5f)
                out += Row(listOf(shiftKey()) + chars("zxcvbnm") + listOf(backKey()), indent = 0.5f)
            }
            Page.SYM1 -> {
                out += Row(chars("1234567890"))
                out += Row(chars("-/:;()₽&@\""))
                out += Row(
                    listOf(Key("#+=", kind = Kind.MODE_SYM2, weight = 1.45f)) +
                        chars(".,?!'") + listOf(backKey())
                )
            }
            Page.SYM2 -> {
                out += Row(chars("[]{}#%^*+="))
                out += Row(chars("_\\|~<>\$€£¥"))
                out += Row(
                    listOf(Key("123", kind = Kind.MODE_SYM, weight = 1.45f)) +
                        chars("«»…—•") + listOf(backKey())
                )
            }
        }

        val modeKey = if (page == Page.ABC)
            Key("?123", kind = Kind.MODE_SYM, weight = 1.6f)
        else
            Key("ABC", kind = Kind.MODE_ABC, weight = 1.6f)

        out += Row(
            listOf(
                modeKey, ch(","), globeKey(), spaceKey(), ch("."),
                Key("", kind = Kind.ENTER, weight = 1.7f, icon = enterIcon)
            )
        )
        return out
    }
}