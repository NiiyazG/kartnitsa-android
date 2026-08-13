package ru.nc777.kartnitsa.nfc

import ru.nc777.kartnitsa.domain.CardDraft

/** Данные, считанные с NFC-метки/карты. */
data class NfcReadResult(
    val uidHex: String? = null,
    val techList: List<String> = emptyList(),
    val ndefTexts: List<String> = emptyList(),
    val rawHex: String? = null,
)

/** Куда разложить считанные данные по смыслу. */
data class NfcFieldMapping(
    val number: String? = null,
    val name: String? = null,
    val organization: String? = null,
    val note: String? = null,
) {
    val isEmpty: Boolean get() = number == null && name == null && organization == null && note == null
}

/**
 * Чистая логика раскладки NFC-данных по полям карты:
 * похожее на номер -> «Номер карты», похожее на название -> «Название»,
 * всё остальное -> «Заметка».
 */
object NfcMapper {

    fun map(result: NfcReadResult): NfcFieldMapping {
        val texts = result.ndefTexts.map { it.trim() }.filter { it.isNotEmpty() }
        val number = texts.firstOrNull { looksLikeNumber(it) }
        val name = texts.firstOrNull { it != number && looksLikeName(it) }
        val note = buildNote(result, texts, number, name)
        return NfcFieldMapping(number = number, name = name, organization = null, note = note)
    }

    /** Вливает результат в черновик: пустые поля заполняются, занятые значения уходят в заметку. */
    fun applyMapping(draft: CardDraft, mapping: NfcFieldMapping): CardDraft {
        val extras = mutableListOf<String>()
        var name = draft.name
        var number = draft.number
        var organization = draft.organization
        if (mapping.number != null) {
            if (draft.number.isBlank()) number = mapping.number else extras += "NFC-номер: ${mapping.number}"
        }
        if (mapping.name != null) {
            if (draft.name.isBlank()) name = mapping.name else extras += "NFC-название: ${mapping.name}"
        }
        if (mapping.organization != null) {
            if (draft.organization.isBlank()) organization = mapping.organization else extras += "NFC-организация: ${mapping.organization}"
        }
        val appended = (extras + listOfNotNull(mapping.note)).joinToString("\n").trim()
        val note = listOfNotNull(draft.note.ifBlank { null }, appended.ifBlank { null }).joinToString("\n")
        return draft.copy(name = name, number = number, organization = organization, note = note)
    }

    fun looksLikeNumber(text: String): Boolean {
        val t = text.trim()
        val digits = t.count { it.isDigit() }
        return t.length in 8..30 && digits >= 6 && digits * 2 >= t.length
    }

    fun looksLikeName(text: String): Boolean {
        val t = text.trim()
        val letters = t.count { it.isLetter() }
        val digits = t.count { it.isDigit() }
        return t.length in 2..40 && letters >= 2 && digits < letters
    }

    private fun buildNote(
        result: NfcReadResult,
        texts: List<String>,
        number: String?,
        name: String?,
    ): String? {
        val parts = mutableListOf<String>()
        result.uidHex?.let { parts += "UID: $it" }
        if (result.techList.isNotEmpty()) {
            parts += "Технологии NFC: ${result.techList.joinToString(", ") { it.substringAfterLast('.') }}"
        }
        texts.filter { it != number && it != name }.forEach { parts += "NFC-данные: $it" }
        result.rawHex?.let { parts += "Данные секторов: $it" }
        return parts.joinToString("\n").ifBlank { null }
    }
}
