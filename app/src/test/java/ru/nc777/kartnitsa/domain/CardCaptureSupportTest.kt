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
    fun `owned photo detection is scoped to app fileprovider`() {
        val owned = "content://ru.nc777.kartnitsa.fileprovider/card_photos/original.jpg"
        val gallery = "content://media/external/images/7"

        assertTrue(PhotoCleanupPolicy.isOwned(owned))
        assertFalse(PhotoCleanupPolicy.isOwned(gallery))
        assertFalse(PhotoCleanupPolicy.isOwned(null))
    }

    @Test
    fun `reconciliation retains database and active draft references`() {
        val authority = "ru.nc777.kartnitsa.fileprovider"
        val kept = "content://$authority/card_photos/card-123e4567-e89b-12d3-a456-426614174000.jpg"
        val draft = "content://$authority/card_photos/card-223e4567-e89b-12d3-a456-426614174000.jpg"
        val orphan = "card-323e4567-e89b-12d3-a456-426614174000.jpg"

        assertEquals(
            setOf(orphan),
            PhotoCleanupPolicy.unusedOwnedFiles(
                existingNames = setOf(kept.substringAfterLast('/'), draft.substringAfterLast('/'), orphan),
                referencedUris = setOf(kept, draft),
                authority = authority,
            ),
        )
    }

    @Test
    fun `reconciliation releases only unreferenced persisted grants`() {
        val shared = "content://documents/image/shared"
        val stale = "content://documents/image/stale"

        assertEquals(
            setOf(stale),
            PhotoCleanupPolicy.unusedPersistedGrants(
                persistedUris = setOf(shared, stale),
                referencedUris = setOf(shared),
            ),
        )
    }

    @Test
    fun `failed grant registration never revokes a shared existing grant`() {
        assertFalse(PhotoCleanupPolicy.shouldRollbackNewGrant(alreadyPersisted = true))
        assertTrue(PhotoCleanupPolicy.shouldRollbackNewGrant(alreadyPersisted = false))
    }

    @Test
    fun `undo retention counts shared uris per deletion independently`() {
        val own = "content://x.fileprovider/card_photos/a.jpg"
        val shared = "content://x.fileprovider/card_photos/shared.jpg"
        var counts = emptyMap<String, Int>()

        counts = PhotoCleanupPolicy.retainUris(counts, setOf(own, shared))   // delete card A
        counts = PhotoCleanupPolicy.retainUris(counts, setOf(shared))        // delete card B sharing one uri
        assertEquals(1, counts[own])
        assertEquals(2, counts[shared])

        counts = PhotoCleanupPolicy.releaseUris(counts, setOf(own, shared))  // finalize A
        assertFalse(own in counts)
        assertEquals(1, counts[shared])

        counts = PhotoCleanupPolicy.releaseUris(counts, setOf(shared))       // finalize B
        assertTrue(counts.isEmpty())
    }

    @Test
    fun `grant migration adopts only referenced grants`() {
        val referenced = setOf("content://documents/image/card-photo")
        val persisted = setOf("content://documents/image/card-photo", "content://other/feature-grant")
        assertEquals(
            setOf("content://documents/image/card-photo"),
            PhotoCleanupPolicy.adoptablePersistedGrants(persisted, referenced),
        )
    }
}
