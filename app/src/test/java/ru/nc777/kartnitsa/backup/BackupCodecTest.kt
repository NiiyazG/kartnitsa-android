package ru.nc777.kartnitsa.backup

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.nc777.kartnitsa.data.CardEntity

class BackupCodecTest {
    private val codec = BackupCodec(Json { encodeDefaults = true; ignoreUnknownKeys = false })

    private fun card(id: Long = 7) = CardEntity(
        id = id,
        name = "Парк",
        organization = "Город",
        number = "ABC",
        category = "LEISURE",
        codeFormat = "QR_CODE",
        note = "Летняя карта",
        frontPhotoUri = "content://photos/front",
        backPhotoUri = "content://photos/back",
        createdAt = 10,
        updatedAt = 20,
    )

    @Test
    fun `round trip preserves portable metadata and strips photos`() {
        val encoded = codec.encode(listOf(card()))
        val json = encoded.decodeToString()

        assertFalse(json.contains("frontPhotoUri"))
        assertFalse(json.contains("backPhotoUri"))
        assertFalse(json.contains("content://"))

        val imported = codec.decode(encoded).cards.single().toEntity()
        assertEquals(card().copy(frontPhotoUri = null, backPhotoUri = null), imported)
        assertNull(imported.frontPhotoUri)
        assertNull(imported.backPhotoUri)
    }

    @Test
    fun `photo URI fields are unknown and reject the entire import`() {
        val bytes = validJson(
            cardFields = """${requiredCardFields()},"frontPhotoUri":"content://leak""",
        ).toByteArray()

        assertThrows(BackupException::class.java) { codec.decode(bytes) }
    }

    @Test
    fun `duplicate and nonpositive IDs are rejected`() {
        val duplicate = validJson(
            cards = "[{${requiredCardFields(id = 1)}},{${requiredCardFields(id = 1)}}]",
        ).toByteArray()
        val zero = validJson(cardFields = requiredCardFields(id = 0)).toByteArray()
        val negative = validJson(cardFields = requiredCardFields(id = -1)).toByteArray()

        assertThrows(BackupException::class.java) { codec.decode(duplicate) }
        assertThrows(BackupException::class.java) { codec.decode(zero) }
        assertThrows(BackupException::class.java) { codec.decode(negative) }
    }

    @Test
    fun `IDs that can exhaust SQLite autoincrement are rejected`() {
        val safeBoundary = validJson(
            cardFields = requiredCardFields(id = BackupCodec.MAX_IMPORT_ID),
        ).toByteArray()
        val unsafeBoundary = validJson(
            cardFields = requiredCardFields(id = BackupCodec.MAX_IMPORT_ID + 1),
        ).toByteArray()
        val sqliteMaximum = validJson(
            cardFields = requiredCardFields(id = Long.MAX_VALUE),
        ).toByteArray()

        assertEquals(BackupCodec.MAX_IMPORT_ID, codec.decode(safeBoundary).cards.single().id)
        assertThrows(BackupException::class.java) { codec.decode(unsafeBoundary) }
        assertThrows(BackupException::class.java) { codec.decode(sqliteMaximum) }
    }

    @Test
    fun `exact byte boundary is accepted and one extra byte is rejected`() {
        val base = validJson(cards = "[]").toByteArray()
        val exact = base + ByteArray(BackupCodec.MAX_BYTES - base.size) { ' '.code.toByte() }

        assertEquals(BackupCodec.MAX_BYTES, exact.size)
        assertTrue(codec.decode(exact).cards.isEmpty())
        assertThrows(BackupException::class.java) { codec.decode(exact + ' '.code.toByte()) }
    }

    @Test
    fun `exact card count is accepted and one extra card is rejected`() {
        val exact = List(BackupCodec.MAX_CARDS) { card(it.toLong() + 1).copy(name = "A", organization = "", note = "") }
        val encoded = codec.encode(exact)

        assertEquals(BackupCodec.MAX_CARDS, codec.decode(encoded).cards.size)
        assertThrows(BackupException::class.java) { codec.encode(exact + card(BackupCodec.MAX_CARDS + 1L)) }
    }

    @Test
    fun `wrong version unknown enum missing field and non opaque color are rejected`() {
        assertThrows(BackupException::class.java) {
            codec.decode("{\"version\":2,\"exportedAt\":0,\"cards\":[]}".toByteArray())
        }
        assertThrows(BackupException::class.java) {
            codec.decode(validJson(cardFields = requiredCardFields(category = "ALIEN")).toByteArray())
        }
        assertThrows(BackupException::class.java) {
            codec.decode(validJson(cardFields = requiredCardFields().replace(",\"number\":\"ABC\"", "")).toByteArray())
        }
        assertThrows(BackupException::class.java) {
            codec.decode(validJson(cardFields = requiredCardFields(color = 0x006750A4)).toByteArray())
        }
    }

    @Test
    fun `malformed UTF 8 is rejected`() {
        val malformed = byteArrayOf('{'.code.toByte(), 0xC3.toByte(), '}'.code.toByte())
        assertThrows(BackupException::class.java) { codec.decode(malformed) }
    }

    private fun requiredCardFields(
        id: Long = 1,
        category: String = "OTHER",
        color: Long = 0xFF6750A4.toInt().toLong(),
    ) = """"id":$id,"name":"A","organization":null,"category":"$category","number":"ABC","codeFormat":"QR_CODE","note":null,"color":$color,"favorite":false,"createdAt":10,"updatedAt":20"""

    private fun validJson(
        cardFields: String = requiredCardFields(),
        cards: String = "[{$cardFields}]",
    ) = """{"version":1,"exportedAt":30,"cards":$cards}"""
}
