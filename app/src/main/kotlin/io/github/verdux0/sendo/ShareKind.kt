package io.github.verdux0.sendo

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Qué quiere subir la página del chat con `SendoApp.share(sala, pase, tipo)` (menú de adjuntar). */
enum class ShareKind {
    ANY,
    IMAGE,
    AUDIO,
    CAMERA,
    ;

    /** Los tipos que enseña el selector de archivos; la cámara no usa el selector. */
    val mimes: Array<String>
        get() = when (this) {
            IMAGE -> arrayOf("image/*")
            AUDIO -> arrayOf("audio/*")
            ANY, CAMERA -> arrayOf("*/*")
        }

    companion object {
        /** El tipo que manda la página; lo desconocido (o páginas antiguas, sin tipo) es «cualquiera». */
        fun parse(kind: String?): ShareKind = when (kind?.trim()?.lowercase(Locale.ROOT)) {
            "image" -> IMAGE
            "audio" -> AUDIO
            "camera" -> CAMERA
            else -> ANY
        }
    }
}

/** Nombre de una foto hecha desde el chat: `IMG_yyyyMMdd_HHmmss.jpg`. */
internal fun cameraFileName(now: Date = Date()): String =
    "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(now) + ".jpg"
