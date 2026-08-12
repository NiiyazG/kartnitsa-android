package ru.nc777.kartnitsa.domain

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardCaptureSupportTest {
    @Test
    fun `supported scanner formats map to card formats`() {
        assertEquals(CodeFormat.CODE_128, ScanResultMapper.map("ABC-123", "CODE_128").getOrThrow().format)
        assertEquals(CodeFormat.EAN_13, ScanResultMapper.map("4006381333931", "EAN_13").getOrThrow().format)
        assertEquals(CodeFormat.QR_CODE, ScanResultMapper.map("museum:42", "QR_CODE").getOrThrow().format)
    }

    @Test
    fun `unsupported malformed and oversized scanner results are rejected`() {
        assertTrue(ScanResultMapper.map("123", "UPC_A").isFailure)
        assertTrue(ScanResultMapper.map("", "QR_CODE").isFailure)
        assertTrue(ScanResultMapper.map("x".repeat(129), "QR_CODE").isFailure)
        assertTrue(ScanResultMapper.map("4006381333932", "EAN_13").isFailure)
        assertTrue(ScanResultMapper.map("line\nfeed", "CODE_128").isFailure)
    }

    @Test
    fun `saved date uses requested local zone and stable Russian format`() {
        val epoch = 1_735_689_600_000L // 2025-01-01T00:00:00Z
        assertEquals("Добавлено 01.01.2025", SavedDateFormatter.format(epoch, ZoneId.of("UTC")))
        assertEquals("Добавлено 31.12.2024", SavedDateFormatter.format(epoch, ZoneId.of("America/New_York")))
    }

    @Test
    fun `photo cleanup only removes changed owned photos`() {
        val ownedOriginal = "content://ru.nc777.kartnitsa.fileprovider/card_photos/original.jpg"
        val ownedDraft = "content://ru.nc777.kartnitsa.debug.fileprovider/card_photos/draft.jpg"
        val gallery = "content://media/external/images/7"

        assertEquals(listOf(ownedDraft), PhotoCleanupPolicy.onDiscard(ownedOriginal, ownedDraft))
        assertEquals(listOf(ownedOriginal), PhotoCleanupPolicy.afterSave(ownedOriginal, ownedDraft))
        assertTrue(PhotoCleanupPolicy.onDiscard(ownedOriginal, ownedOriginal).isEmpty())
        assertTrue(PhotoCleanupPolicy.afterSave(gallery, ownedDraft).isEmpty())
        assertFalse(PhotoCleanupPolicy.isOwned(gallery))
    }

    @Test
    fun `deleting a card cleans only app owned captures`() {
        val owned = "content://ru.nc777.kartnitsa.fileprovider/card_photos/card-123e4567-e89b-12d3-a456-426614174000.jpg"
        val gallery = "content://media/external/images/7"

        assertEquals(listOf(owned), PhotoCleanupPolicy.afterDelete(owned, gallery))
        assertTrue(PhotoCleanupPolicy.afterDelete(gallery, null).isEmpty())
    }
}
