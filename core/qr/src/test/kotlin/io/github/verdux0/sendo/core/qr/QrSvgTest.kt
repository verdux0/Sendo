package io.github.verdux0.sendo.core.qr

import org.junit.Assert.assertTrue
import org.junit.Test

class QrSvgTest {
    @Test
    fun rendersBlackOnWhiteSvgWithoutTheText() {
        val svg = QrSvg.render("http://10.0.0.1:8080/s/<script>")
        assertTrue(svg.startsWith("<svg"))
        assertTrue(svg.contains("fill=\"#fff\""))
        assertTrue(svg.contains("M4 4h1v1h-1z"))
        assertTrue(!svg.contains("<script>"))
    }
}
