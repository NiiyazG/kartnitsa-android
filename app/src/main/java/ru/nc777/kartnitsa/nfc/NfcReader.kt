package ru.nc777.kartnitsa.nfc

import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.nfc.tech.Ndef

/**
 * Читает всё доступное с NFC-метки/карты в структуру [NfcReadResult].
 * Считывание максимально щадящее: недоступные технологии пропускаются.
 */
object NfcReader {

    fun read(tag: Tag): NfcReadResult {
        val uidHex = tag.id?.takeIf { it.isNotEmpty() }?.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
        val techList = tag.techList.toList()
        val ndefTexts = readNdef(tag)
        val rawHex = readRaw(tag)
        return NfcReadResult(uidHex = uidHex, techList = techList, ndefTexts = ndefTexts, rawHex = rawHex)
    }

    private fun readNdef(tag: Tag): List<String> = runCatching {
        val ndef = Ndef.get(tag) ?: return emptyList()
        ndef.connect()
        try {
            val message = ndef.ndefMessage ?: ndef.cachedNdefMessage ?: return emptyList()
            message.records.mapNotNull { record ->
                when (record.tnf) {
                    NdefRecord.TNF_WELL_KNOWN -> parseWellKnown(record)
                    NdefRecord.TNF_MIME_MEDIA -> record.payload?.toString(Charsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }
                    else -> null
                }
            }
        } finally {
            runCatching { ndef.close() }
        }
    }.getOrDefault(emptyList())

    private fun parseWellKnown(record: NdefRecord): String? {
        val payload = record.payload ?: return null
        return when {
            record.type.contentEquals(NdefRecord.RTD_TEXT) -> parseText(payload)
            record.type.contentEquals(NdefRecord.RTD_URI) -> parseUri(payload)
            else -> null
        }
    }

    private fun parseText(payload: ByteArray): String? {
        if (payload.size < 2) return null
        val langLen = payload[0].toInt() and 0x3F
        val start = langLen + 1
        if (start >= payload.size) return null
        return String(payload, start, payload.size - start, Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
    }

    private fun parseUri(payload: ByteArray): String? {
        if (payload.size < 2) return null
        val prefix = URI_PREFIXES[payload[0].toInt() and 0xFF] ?: ""
        val rest = String(payload, 1, payload.size - 1, Charsets.UTF_8)
        return (prefix + rest).trim().takeIf { it.isNotEmpty() }
    }

    /** Читает Mifare Classic сектора ключами по умолчанию (best-effort). */
    private fun readRaw(tag: Tag): String? = runCatching {
        val mfc = MifareClassic.get(tag) ?: return null
        mfc.connect()
        try {
            val dump = StringBuilder()
            for (sector in 0 until mfc.sectorCount) {
                val authenticated = runCatching {
                    mfc.authenticateSectorWithKeyA(sector, MifareClassic.KEY_DEFAULT)
                }.getOrDefault(false) || runCatching {
                    mfc.authenticateSectorWithKeyB(sector, MifareClassic.KEY_DEFAULT)
                }.getOrDefault(false)
                if (!authenticated) continue
                val trailer = mfc.sectorToBlock(sector) + mfc.getBlockCountInSector(sector) - 1
                for (block in mfc.sectorToBlock(sector) until trailer) {
                    runCatching { mfc.readBlock(block) }.getOrNull()?.let { bytes ->
                        dump.append(bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) })
                    }
                }
            }
            dump.toString().trim().ifBlank { null }
        } finally {
            runCatching { mfc.close() }
        }
    }.getOrNull()

    private val URI_PREFIXES = mapOf(
        0x00 to "",
        0x01 to "http://www.",
        0x02 to "https://www.",
        0x03 to "http://",
        0x04 to "https://",
        0x05 to "tel:",
        0x06 to "mailto:",
    )
}
