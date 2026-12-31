package io.github.verdux0.sendo.core.chat

import java.text.Normalizer
import java.util.Locale

/**
 * Reglas de nicknames y nombres de sala (C5-14). Solo letras, números y unos pocos signos, para
 * que nadie pueda hacerse pasar por otro con espacios o caracteres invisibles.
 */
object Names {
    const val NICK_MIN = 2
    const val NICK_MAX = 20
    const val ROOM_MIN = 2
    const val ROOM_MAX = 24
    const val SERVER_MAX = 32

    /** Largo máximo del «me»: la frase corta bajo el nombre en la lista de personas. */
    const val ME_MAX = 80

    /** Nombres que no puede usar un visitante, para no confundirse con avisos del sistema. */
    private val RESERVED_NICKS = setOf("sendo", "sistema", "bot", "ayuda", "admin", "moderacion", "moderación")

    /** Limpia un nickname; null si no vale. */
    fun cleanNick(raw: String?): String? {
        val nick = raw?.trim() ?: return null
        if (nick.length !in NICK_MIN..NICK_MAX) return null
        if (!nick.all { it.isLetterOrDigit() || it in NICK_SIGNS }) return null
        if (!nick.first().isLetterOrDigit()) return null
        if (key(nick) in RESERVED_NICKS) return null
        return nick
    }

    /**
     * Colores para el nickname: todos se leen bien sobre el fondo oscuro y ninguno se confunde
     * con los avisos (gris) ni con los errores (rojo). Solo se aceptan estos.
     */
    val COLORS = listOf(
        "#4fe08a", "#9df0bd", "#6be3e0", "#5cc8ff", "#8fa8ff", "#c49bff",
        "#ff8fd0", "#ff9a6b", "#ffd36b", "#b8e06b", "#ff7a90", "#e8ece8",
    )

    /** El color pedido si es de la paleta; si no, null. */
    fun cleanColor(raw: String?): String? = raw?.trim()?.lowercase(Locale.ROOT)?.takeIf { it in COLORS }

    /** Color fijo de un nickname que no ha elegido ninguno. */
    fun defaultColor(nick: String): String = COLORS[Math.floorMod(key(nick).hashCode(), COLORS.size)]

    /** Forma de comparar nicknames: sin distinguir mayúsculas. */
    fun key(nick: String): String = nick.lowercase(Locale.ROOT)

    /**
     * Identificador de sala a partir de lo que escribe el usuario: «#Fotos de Ana» → `fotos-de-ana`.
     * Null si no queda nada válido.
     */
    fun roomId(raw: String?): String? {
        val text = raw?.trim()?.removePrefix("#")?.trim()?.lowercase(Locale.ROOT) ?: return null
        val id = buildString {
            for (c in text) {
                when {
                    c.isLetterOrDigit() -> append(c)
                    c == '-' || c == '_' -> append(c)
                    c.isWhitespace() -> if (isNotEmpty() && last() != '-') append('-')
                }
            }
        }.trim('-')
        return id.takeIf { it.length in ROOM_MIN..ROOM_MAX }
    }

    /** Texto libre corto (tema de sala, nombre del servidor): sin saltos ni caracteres de control. */
    fun cleanLine(raw: String?, max: Int): String = raw.orEmpty()
        .map { if (it.isISOControl() || it.category == CharCategory.FORMAT) ' ' else it }
        .joinToString("")
        .trim()
        .take(max)

    /**
     * Nombre del servidor tal como se escribe en la casilla con `.local` detrás (v2): una etiqueta
     * de dirección. Minúsculas sin tildes, números y guiones; el espacio pasa a guion. Mientras se
     * escribe se deja un guion al final, para poder seguir escribiendo («fiesta-»).
     */
    fun typedHost(raw: String): String {
        val plain = Normalizer.normalize(raw.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return buildString {
            for (c in plain) {
                val next = when {
                    c in 'a'..'z' || c in '0'..'9' -> c
                    c == '-' || c == '_' || c == '.' || c.isWhitespace() -> '-'
                    else -> null
                } ?: continue
                if (next == '-' && (isEmpty() || last() == '-')) continue
                append(next)
            }
        }.take(SERVER_MAX)
    }

    /** El nombre del servidor ya terminado, como etiqueta de `nombre.local`; null si queda vacío. */
    fun hostLabel(raw: String?): String? = typedHost(raw.orEmpty()).trim('-').takeIf { it.isNotEmpty() }

    /**
     * Mensaje de chat: hasta [MESSAGE_LINES] líneas; los demás caracteres de control e invisibles
     * pasan a espacio. La unión invisible (ZWJ) solo queda entre emojis y las etiquetas solo dentro
     * de una bandera de subdivisión, para que no sirvan para esconder texto.
     */
    fun cleanMessage(raw: String, max: Int): String {
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val clean = StringBuilder(text.length)
        var prev = -1
        var inFlag = false
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            val next = if (i < text.length) text.codePointAt(i) else -1
            val keep = when {
                cp == '\n'.code -> true
                cp == ZWJ -> joinsEmoji(prev) && isSymbol(next)
                cp in TAGS -> inFlag
                else -> !Character.isISOControl(cp) && Character.getType(cp) != Character.FORMAT.toInt()
            }
            if (keep) clean.appendCodePoint(cp) else clean.append(' ')
            inFlag = cp == BLACK_FLAG || (inFlag && cp in TAGS)
            prev = cp
        }
        val lines = mutableListOf<String>()
        for (line in clean.split('\n').map { it.trimEnd() }) {
            if (line.isEmpty() && (lines.isEmpty() || lines.last().isEmpty())) continue
            lines += line
        }
        if (lines.lastOrNull()?.isEmpty() == true) lines.removeAt(lines.lastIndex)
        if (lines.size > MESSAGE_LINES) {
            val rest = lines.drop(MESSAGE_LINES - 1).filter { it.isNotBlank() }.joinToString(" ") { it.trim() }
            lines.subList(MESSAGE_LINES - 1, lines.size).clear()
            lines += rest
        }
        return cut(lines.joinToString("\n").trim(), max).trim()
    }

    /** Recorta a [max] caracteres sin partir un emoji por la mitad de un par ni dejar uniones sueltas. */
    private fun cut(text: String, max: Int): String {
        if (text.length <= max) return text
        var end = max
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) end--
        val out = StringBuilder(text.substring(0, end))
        while (out.isNotEmpty()) {
            val last = out.codePointBefore(out.length)
            if (last != ZWJ && last != VS16 && (last !in TAGS || last == CANCEL_TAG)) break
            out.setLength(out.length - Character.charCount(last))
        }
        return out.toString()
    }

    /** Lo que puede ir antes de una unión invisible: un emoji, su selector de variante o un tono de piel. */
    private fun joinsEmoji(cp: Int) = isSymbol(cp) || cp == VS16 || cp in SKIN_TONES

    private fun isSymbol(cp: Int) = cp >= 0 && Character.getType(cp) == Character.OTHER_SYMBOL.toInt()

    /** Líneas que puede tener un mensaje; lo que sobra se une a la última. */
    const val MESSAGE_LINES = 8

    private const val ZWJ = 0x200D
    private const val VS16 = 0xFE0F
    private const val BLACK_FLAG = 0x1F3F4
    private const val CANCEL_TAG = 0xE007F
    private val TAGS = 0xE0020..0xE007F
    private val SKIN_TONES = 0x1F3FB..0x1F3FF

    private const val NICK_SIGNS = "_-."
}
