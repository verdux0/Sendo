package io.github.verdux0.sendo.core.server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {
    @Test
    fun recognisesNamesPutByCamerasAndApps() {
        listOf(
            "IMG_20261214_123456.jpg",
            "VID_20261214_123456.mp4",
            "PXL_20261214_123456789.jpg",
            "PXL_20261214_123456789.MP.jpg",
            "20261214_123456.jpg",
            "Screenshot_20261214-123456_Chrome.png",
            "Screenshot 2026-12-14 at 12.34.56.png",
            "Captura de pantalla 2026-12-14 123456.png",
            "WhatsApp Image 2026-12-14 at 12.34.56.jpeg",
            "WhatsApp Video 2026-12-14 at 12.34.56 (1).mp4",
            "IMG-20261214-WA0001.jpg",
            "PTT-20261214-WA0003.opus",
            "photo_2026-12-14_12-34-56.jpg",
            "signal-2026-12-14-123456.jpg",
            "FB_IMG_1734180000123.jpg",
            "IMG_1234.HEIC",
            "DSC01234.JPG",
            "1734180000123.jpg",
            "3f2a9c1e-7b4d-4e2a-9f10-2c3d4e5f6a7b.jpg",
            "image.png",
            "download (3).jpg",
        ).forEach { assertTrue(it, FileNames.isAutomatic(it)) }
    }

    @Test
    fun leavesNamesWrittenByPeople() {
        listOf(
            "Fiesta de Ana.jpg",
            "presupuesto final v2.pdf",
            "Tema 3 - Resumen.docx",
            "foto con el abuelo.jpg",
            "Navidad 2026.mp4",
            "imagenes-boda.zip",
            "",
        ).forEach { assertFalse(it, FileNames.isAutomatic(it)) }
    }
}
