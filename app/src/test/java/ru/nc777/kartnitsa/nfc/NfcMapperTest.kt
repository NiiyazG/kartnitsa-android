package ru.nc777.kartnitsa.nfc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.nc777.kartnitsa.domain.CardDraft

class NfcMapperTest {

    @Test
    fun `number-like ndef text maps to number field`() {
        val result = NfcReadResult(ndefTexts = listOf("4006 3813 3393 1"))
        val mapping = NfcMapper.map(result)
        assertEquals("4006 3813 3393 1", mapping.number)
        assertNull(mapping.name)
    }

    @Test
    fun `name-like ndef text maps to name field`() {
        val result = NfcReadResult(ndefTexts = listOf("Перекрёсток"))
        val mapping = NfcMapper.map(result)
        assertEquals("Перекрёсток", mapping.name)
        assertNull(mapping.number)
    }

    @Test
    fun `uid techs and raw data land in note`() {
        val result = NfcReadResult(
            uidHex = "04:A2:3B:11:22:33:44",
            techList = listOf("android.nfc.tech.NfcA", "android.nfc.tech.MifareClassic"),
            rawHex = "DEADBEEF",
        )
        val mapping = NfcMapper.map(result)
        assertNull(mapping.number)
        assertNull(mapping.name)
        assertTrue(mapping.note!!.contains("UID: 04:A2:3B:11:22:33:44"))
        assertTrue(mapping.note!!.contains("NfcA, MifareClassic"))
        assertTrue(mapping.note!!.contains("DEADBEEF"))
    }

    @Test
    fun `unmapped text goes to note`() {
        val result = NfcReadResult(ndefTexts = listOf("abc123"))
        val mapping = NfcMapper.map(result)
        assertTrue(mapping.note!!.contains("NFC-данные: abc123"))
        assertNull(mapping.name)
        assertNull(mapping.number)
    }

    @Test
    fun `empty result produces empty mapping`() {
        assertTrue(NfcMapper.map(NfcReadResult()).isEmpty)
    }

    @Test
    fun `heuristic distinguishes number from name`() {
        assertTrue(NfcMapper.looksLikeNumber("123456789012"))
        assertTrue(NfcMapper.looksLikeNumber("ABC12345678"))
        assertFalse(NfcMapper.looksLikeNumber("Пятёрочка"))
        assertTrue(NfcMapper.looksLikeName("Пятёрочка"))
        assertFalse(NfcMapper.looksLikeName("123456789012"))
    }

    @Test
    fun `apply fills empty fields and appends note`() {
        val draft = CardDraft()
        val mapping = NfcFieldMapping(number = "123456789", name = "Магазин", note = "UID: AA:BB")
        val updated = NfcMapper.applyMapping(draft, mapping)
        assertEquals("Магазин", updated.name)
        assertEquals("123456789", updated.number)
        assertEquals("UID: AA:BB", updated.note)
    }

    @Test
    fun `apply does not overwrite occupied fields - moves them to note`() {
        val draft = CardDraft(name = "Уже есть", number = "999")
        val mapping = NfcFieldMapping(number = "123456789", name = "Новое имя", note = "UID: AA:BB")
        val updated = NfcMapper.applyMapping(draft, mapping)
        assertEquals("Уже есть", updated.name)
        assertEquals("999", updated.number)
        assertTrue(updated.note.contains("NFC-номер: 123456789"))
        assertTrue(updated.note.contains("NFC-название: Новое имя"))
        assertTrue(updated.note.contains("UID: AA:BB"))
    }
}
