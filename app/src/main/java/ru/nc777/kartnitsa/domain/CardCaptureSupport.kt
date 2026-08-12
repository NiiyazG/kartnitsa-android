package ru.nc777.kartnitsa.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Validated value returned by the camera scanner. */
data class ScannedCardCode(val value: String, val format: CodeFormat)

object ScanResultMapper {
    fun map(value: String?, formatName: String?): Result<ScannedCardCode> = runCatching {
        val normalizedValue = value?.trim().orEmpty()
        require(normalizedValue.isNotEmpty()) { "Код не распознан" }
        require(normalizedValue.length <= 128) { "Код длиннее 128 символов" }
        val format = when (formatName) {
            "CODE_128" -> CodeFormat.CODE_128
            "EAN_13" -> CodeFormat.EAN_13
            "QR_CODE" -> CodeFormat.QR_CODE
            else -> error("Формат кода не поддерживается")
        }
        val errors = CardValidator.validate(
            CardDraft(name = "Сканирование", number = normalizedValue, codeFormat = format),
        )
        require(errors.numberError == null) { errors.numberError.orEmpty() }
        ScannedCardCode(normalizedValue, format)
    }
}

object SavedDateFormatter {
    private val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale("ru"))

    fun format(timestamp: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        "Добавлено ${Instant.ofEpochMilli(timestamp).atZone(zoneId).format(formatter)}"
}

/** Pure policy; actual deletion is restricted to files owned by this app. */
object PhotoCleanupPolicy {
    fun isOwned(uri: String?): Boolean = uri?.let {
        runCatching {
            val parsed = java.net.URI(it)
            parsed.scheme == "content" &&
                parsed.authority?.endsWith(".fileprovider") == true &&
                parsed.path?.startsWith("/card_photos/") == true
        }.getOrDefault(false)
    } == true

    fun onDiscard(original: String?, draft: String?): List<String> =
        listOfNotNull(draft?.takeIf { it != original && isOwned(it) })

    fun afterSave(original: String?, saved: String?): List<String> =
        listOfNotNull(original?.takeIf { it != saved && isOwned(it) })

    fun afterDelete(front: String?, back: String?): List<String> =
        listOfNotNull(front?.takeIf(::isOwned), back?.takeIf(::isOwned)).distinct()
}
