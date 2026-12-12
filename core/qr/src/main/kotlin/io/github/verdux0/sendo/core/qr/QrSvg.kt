package io.github.verdux0.sendo.core.qr

/** Un QR como SVG, negro sobre blanco, para las páginas de ayuda del servidor (C5-16). */
object QrSvg {
    fun render(text: String): String {
        val m = QrMatrix.encode(text)
        val path = buildString {
            for (y in 0 until m.size) {
                for (x in 0 until m.size) {
                    if (m.isDark(x, y)) append('M').append(x).append(' ').append(y).append("h1v1h-1z")
                }
            }
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ${m.size} ${m.size}\" " +
            "shape-rendering=\"crispEdges\" role=\"img\" aria-label=\"Código QR\">" +
            "<rect width=\"${m.size}\" height=\"${m.size}\" fill=\"#fff\"/>" +
            "<path d=\"$path\" fill=\"#000\"/></svg>"
    }
}
