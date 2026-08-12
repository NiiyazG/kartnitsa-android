package ru.nc777.kartnitsa.backup

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import ru.nc777.kartnitsa.data.CardEntity

class BackupCodecTest {
    private val codec = BackupCodec(Json { ignoreUnknownKeys = false })

    @Test fun `round trip preserves cards and version`() {
        val card = CardEntity(id=7, name="Парк", number="ABC", category="LEISURE", codeFormat="QR_CODE")
        val decoded = codec.decode(codec.encode(listOf(card)))
        assertEquals(1, decoded.version)
        assertEquals(card, decoded.cards.single())
    }

    @Test fun `wrong version is rejected`() {
        val error = assertThrows(BackupException::class.java) { codec.decode("{\"version\":2,\"exportedAt\":0,\"cards\":[]}".toByteArray()) }
        assertTrue(error.message!!.contains("версия"))
    }

    @Test fun `size and count limits are enforced`() {
        assertThrows(BackupException::class.java) { codec.decode(ByteArray(BackupCodec.MAX_BYTES + 1)) }
        val cards = List(BackupCodec.MAX_CARDS + 1) { CardEntity(id=it.toLong()+1, name="A", number="1") }
        assertThrows(BackupException::class.java) { codec.encode(cards) }
    }

    @Test fun `invalid enum and field are rejected`() {
        val bytes = "{\"version\":1,\"exportedAt\":0,\"cards\":[{\"id\":1,\"name\":\"A\",\"number\":\"1\",\"category\":\"ALIEN\"}]}".toByteArray()
        assertThrows(BackupException::class.java) { codec.decode(bytes) }
    }
}
