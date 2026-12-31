package io.github.verdux0.sendo.core.server

/**
 * Nombres que pone el sistema o una app, no una persona (v2, fase 2): `IMG_20261214_123456.jpg`,
 * `Screenshot_…`, `WhatsApp Image …`. La galería los recorta con «…»; los que escribió alguien se
 * enseñan enteros, con desplazamiento. Se mira una sola vez, al añadir el archivo.
 */
object FileNames {
    private const val FECHA = """(19|20)\d{2}[-_.]?\d{2}[-_.]?\d{2}"""
    private const val HORA = """\d{2}[-_.:]?\d{2}[-_.:]?\d{2}"""

    private val PATTERNS = listOf(
        // Cámaras de Android, Pixel, Samsung, Xiaomi…: IMG_20261214_123456, PXL_20261214_123456789, 20261214_123456.
        """(img|vid|pxl|mvimg|pano|burst|dsc|dji|gopr|mov|photo|video|audio|aud|rec|ptt|voice|record)?[-_ ]?$FECHA[-_ T]?($HORA)?.*""",
        // WhatsApp: IMG-20261214-WA0001, VID-…, PTT-…, AUD-…
        """(img|vid|ptt|aud|doc|stk)-$FECHA-wa\d+.*""",
        // Cámaras y móviles antiguos: IMG_1234, DSC01234, DSCN1234, P1010001, GOPR1234, MOV_0001.
        """(img|dsc|dscn|dscf|sam|mov|vid|gopr|gp|dji|p)[-_]?\d{3,}.*""",
        // Capturas de pantalla y de vídeo en varios idiomas.
        """(screenshot|screen[ _]?shot|screen[ _]?recording|screenrecorder|captura|captura de pantalla|grabaci[oó]n de pantalla|bildschirmfoto)[-_ ].*""",
        // WhatsApp, Telegram, Signal, Facebook, Messenger, Snapchat, Instagram.
        """whatsapp (image|video|audio|ptt)[ -].*""",
        """(photo|video|file)_$FECHA[-_ ]?($HORA)?.*""",
        """signal-$FECHA.*""",
        """(fb_img|received|snapchat|insta(gram)?)[-_]\d{6,}.*""",
        // Nombres al azar: UUID o identificadores largos en hexadecimal.
        """[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}.*""",
        """[0-9a-f_-]{20,}\.[a-z0-9]{2,5}""",
        // Solo números (marcas de tiempo, contadores): 1734180000123.jpg
        """\d{6,}\.[a-z0-9]{2,5}""",
        // «image.png», «file.pdf», «download (3).jpg».
        """(image|imagen|file|archivo|download|descarga|unnamed|untitled|sin t[ií]tulo)( ?\(\d+\))?\.[a-z0-9]{2,5}""",
    ).map { Regex("^$it$", RegexOption.IGNORE_CASE) }

    fun isAutomatic(name: String): Boolean {
        val n = name.trim()
        return n.isNotEmpty() && PATTERNS.any { it.matches(n) }
    }
}
