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

    fun unusedOwnedFiles(
        existingNames: Set<String>,
        referencedUris: Set<String>,
        authority: String,
    ): Set<String> {
        val referencedNames = referencedUris.mapNotNull { value ->
            runCatching { java.net.URI(value) }.getOrNull()?.takeIf {
                it.scheme == "content" && it.authority == authority && it.path?.startsWith("/card_photos/") == true
            }?.path?.substringAfterLast('/')
        }.toSet()
        return existingNames - referencedNames
    }

    fun unusedPersistedGrants(
        persistedUris: Set<String>,
        referencedUris: Set<String>,
    ): Set<String> = persistedUris - referencedUris

    fun shouldRollbackNewGrant(alreadyPersisted: Boolean): Boolean = !alreadyPersisted

    fun retainUris(counts: Map<String, Int>, uris: Set<String>): Map<String, Int> =
        counts.toMutableMap().apply { uris.forEach { u -> this[u] = (this[u] ?: 0) + 1 } }

    fun releaseUris(counts: Map<String, Int>, uris: Set<String>): Map<String, Int> =
        counts.toMutableMap().apply { uris.forEach { u -> val c = this[u] ?: 0; if (c <= 1) remove(u) else set(u, c - 1) } }

    fun adoptablePersistedGrants(persistedUris: Set<String>, referencedUris: Set<String>): Set<String> =
        persistedUris intersect referencedUris
}
