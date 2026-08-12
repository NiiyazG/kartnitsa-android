package ru.nc777.kartnitsa.domain

import org.junit.Assert.*
import org.junit.Test

class CardValidatorTest {
    @Test fun `blank required fields are rejected`() {
        val result = CardValidator.validate(CardDraft(name = " ", number = ""))
        assertEquals("Укажите название", result.nameError)
        assertEquals("Укажите номер карты", result.numberError)
    }

    @Test fun `values are trimmed and lengths enforced`() {
        assertTrue(CardValidator.validate(CardDraft(name = "x".repeat(81), number = "1")).hasErrors)
        val clean = CardValidator.validateAndNormalize(CardDraft(name = "  Музей  ", number = " 123 ")).getOrThrow()
        assertEquals("Музей", clean.name)
        assertEquals("123", clean.number)
    }

    @Test fun `valid EAN 13 accepted and bad checksum rejected`() {
        assertTrue(Ean13.isValid("4601234567893"))
        assertFalse(Ean13.isValid("4601234567894"))
        assertTrue(CardValidator.validate(CardDraft(name="A", number="4601234567894", codeFormat=CodeFormat.EAN_13)).hasErrors)
    }
}
