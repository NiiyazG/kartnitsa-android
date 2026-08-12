package ru.nc777.kartnitsa.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import java.nio.charset.Charset
import ru.nc777.kartnitsa.domain.BarcodeValueRules
import ru.nc777.kartnitsa.domain.CodeFormat
import ru.nc777.kartnitsa.domain.Ean13

class BarcodeEncodingException(message: String, cause: Throwable? = null) : Exception(message, cause)

object BarcodeEncoder {
    private val iso88591 = Charset.forName("ISO-8859-1")

    fun hints(format: CodeFormat): Map<EncodeHintType, Any> = buildMap {
        put(EncodeHintType.MARGIN, 1)
        when (format) {
            CodeFormat.CODE_128 -> put(EncodeHintType.CHARACTER_SET, iso88591.name())
            CodeFormat.QR_CODE -> put(EncodeHintType.CHARACTER_SET, Charsets.UTF_8.name())
            CodeFormat.EAN_13 -> Unit
        }
    }

    fun encodeMatrix(
        value: String,
        format: CodeFormat,
        width: Int,
        height: Int,
    ): BitMatrix {
        val clean = value.trim()
        when {
            clean.isBlank() -> throw BarcodeEncodingException("Нет данных для создания кода")
            format == CodeFormat.CODE_128 && !BarcodeValueRules.isPrintableIso88591(clean) ->
                throw BarcodeEncodingException("CODE 128 поддерживает только печатные символы ISO-8859-1")
            format == CodeFormat.EAN_13 && !Ean13.isValid(clean) ->
                throw BarcodeEncodingException("Некорректный номер EAN-13")
        }
        val zxingFormat = when (format) {
            CodeFormat.CODE_128 -> BarcodeFormat.CODE_128
            CodeFormat.EAN_13 -> BarcodeFormat.EAN_13
            CodeFormat.QR_CODE -> BarcodeFormat.QR_CODE
        }
        val zxingValue = if (format == CodeFormat.CODE_128) {
            BarcodeValueRules.toZxingCode128(clean)
        } else {
            clean
        }
        return try {
            MultiFormatWriter().encode(zxingValue, zxingFormat, width, height, hints(format))
        } catch (error: Exception) {
            throw BarcodeEncodingException("Не удалось создать код", error)
        }
    }
}

object BarcodeGenerator {
    fun generate(
        value: String,
        format: CodeFormat,
        width: Int = 1200,
        height: Int = if (format == CodeFormat.QR_CODE) 900 else 420,
    ): ImageBitmap {
        val matrix = BarcodeEncoder.encodeMatrix(value, format, width, height)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                pixels[y * width + x] = if (matrix[x, y]) {
                    android.graphics.Color.BLACK
                } else {
                    android.graphics.Color.WHITE
                }
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.RGB_565).asImageBitmap()
    }
}
