package ru.nc777.kartnitsa.ocr

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Офлайн-распознавание номера карты (цифры + латинские буквы).
 * Модель `eng.traineddata` лежит в assets/tessdata и копируется в filesDir при первом запуске.
 */
object CardNumberOcr {
    private const val LANGUAGE = "eng"
    private const val WHITELIST = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz- "

    @Volatile
    private var api: TessBaseAPI? = null

    fun isInitialized(): Boolean = api != null

    fun init(context: Context): Boolean {
        if (api != null) return true
        return synchronized(this) {
            if (api != null) return@synchronized true
            val dataDir = File(context.filesDir, "tessdata")
            val trainedData = File(dataDir, "$LANGUAGE.traineddata")
            if (!trainedData.exists()) {
                if (!dataDir.exists() && !dataDir.mkdirs()) return@synchronized false
                val copied = runCatching {
                    context.assets.open("tessdata/$LANGUAGE.traineddata").use { input ->
                        trainedData.outputStream().use { output -> input.copyTo(output) }
                    }
                }.isSuccess
                if (!copied) return@synchronized false
            }
            val tesseract = TessBaseAPI()
            val ok = runCatching { tesseract.init(context.filesDir.absolutePath, LANGUAGE) }.getOrDefault(false)
            if (!ok) {
                runCatching { tesseract.recycle() }
                return@synchronized false
            }
            tesseract.setVariable(TessBaseAPI.VAR_CHAR_WHITELIST, WHITELIST)
            tesseract.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_LINE
            api = tesseract
            true
        }
    }

    /** Распознаёт номер с изображения. Возвращает null при ошибке/пустом результате. */
    suspend fun recognize(bitmap: Bitmap): String? = withContext(Dispatchers.Default) {
        val tesseract = api ?: return@withContext null
        synchronized(tesseract) {
            val raw = runCatching {
                tesseract.setImage(bitmap)
                tesseract.utF8Text
            }.getOrNull()
            raw?.let(::clean)?.ifBlank { null }
        }
    }

    fun shutdown() {
        synchronized(this) {
            api?.recycle()
            api = null
        }
    }

    private fun clean(text: String): String = text
        .filter { it.isDigit() || it in 'A'..'Z' || it in 'a'..'z' || it == '-' || it == ' ' }
        .trim()
        .replace(Regex("\\s+"), " ")
}
