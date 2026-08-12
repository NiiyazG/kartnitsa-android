package ru.nc777.kartnitsa.ui

import com.google.zxing.EncodeHintType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.nc777.kartnitsa.domain.CodeFormat

class BarcodeEncoderTest {
    @Test
    fun `CODE 128 preflight encodes printable Latin 1 and rejects unsupported input`() {
        val matrix = BarcodeEncoder.encodeMatrix("Café £", CodeFormat.CODE_128, 320, 120)
        assertTrue(matrix.width >= 320)
        assertTrue(matrix.height >= 120)

        assertThrows(BarcodeEncodingException::class.java) {
            BarcodeEncoder.encodeMatrix("line\nbreak", CodeFormat.CODE_128, 320, 120)
        }
        assertThrows(BarcodeEncodingException::class.java) {
            BarcodeEncoder.encodeMatrix("Карта", CodeFormat.CODE_128, 320, 120)
        }
    }

    @Test
    fun `QR encoding always supplies UTF 8 hint and accepts Unicode`() {
        assertEquals("UTF-8", BarcodeEncoder.hints(CodeFormat.QR_CODE)[EncodeHintType.CHARACTER_SET])
        val matrix = BarcodeEncoder.encodeMatrix("Карта 日本 🎫", CodeFormat.QR_CODE, 240, 240)
        assertTrue(matrix.width >= 240)
        assertTrue(matrix.height >= 240)
    }
}
