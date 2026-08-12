package ru.nc777.kartnitsa.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardValidatorTest {
    @Test
    fun `blank required fields are rejected`() {
        val result = CardValidator.validate(CardDraft(name = " ", number = ""))
        assertEquals("Укажите название", result.nameError)
        assertEquals("Укажите номер карты", result.numberError)
    }

    @Test
    fun `values are trimmed and exact length limits are accepted`() {
        val exact = CardDraft(
            name = "n".repeat(80),
            organization = "o".repeat(80),
            number = "1".repeat(128),
            codeFormat = CodeFormat.QR_CODE,
            note = "x".repeat(1000),
        )
        assertFalse(CardValidator.validate(exact).hasErrors)
        assertTrue(CardValidator.validate(exact.copy(name = exact.name + "n")).hasErrors)
        assertTrue(CardValidator.validate(exact.copy(organization = exact.organization + "o")).hasErrors)
        assertTrue(CardValidator.validate(exact.copy(number = exact.number + "1")).hasErrors)
        assertTrue(CardValidator.validate(exact.copy(note = exact.note + "x")).hasErrors)

        val clean = CardValidator.validateAndNormalize(CardDraft(name = "  Музей  ", number = " 123 ")).getOrThrow()
        assertEquals("Музей", clean.name)
        assertEquals("123", clean.number)
    }

    @Test
    fun `valid EAN 13 accepted and bad checksum rejected`() {
        assertTrue(Ean13.isValid("4601234567893"))
        assertFalse(Ean13.isValid("4601234567894"))
        assertTrue(CardValidator.validate(CardDraft(name = "A", number = "4601234567894", codeFormat = CodeFormat.EAN_13)).hasErrors)
    }

    @Test
    fun `CODE 128 accepts printable ISO 8859 1 and rejects controls and unsupported Unicode`() {
        assertNull(CardValidator.validate(CardDraft(name = "A", number = "Cafe é £", codeFormat = CodeFormat.CODE_128)).numberError)
        listOf("ABC\u0000DEF", "ABC\nDEF", "ABC\u007FDEF", "Карта", "€").forEach { invalid ->
            val error = CardValidator.validate(CardDraft(name = "A", number = invalid, codeFormat = CodeFormat.CODE_128)).numberError
            assertEquals("CODE 128 поддерживает только печатные символы ISO-8859-1", error)
        }
    }

    @Test
    fun `QR accepts Unicode as UTF 8`() {
        assertNull(CardValidator.validate(CardDraft(name = "A", number = "Карта 日本 🎫", codeFormat = CodeFormat.QR_CODE)).numberError)
    }
}
