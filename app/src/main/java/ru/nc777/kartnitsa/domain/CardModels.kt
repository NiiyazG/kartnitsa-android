package ru.nc777.kartnitsa.domain

enum class CardCategory(val title: String) {
    SHOPPING("Магазины"), FOOD("Кафе и рестораны"), HEALTH("Здоровье"),
    TRANSPORT("Транспорт"), LEISURE("Досуг"), OTHER("Другое")
}

enum class CodeFormat(val title: String) {
    CODE_128("Штрихкод CODE 128"), EAN_13("Штрихкод EAN-13"), QR_CODE("QR-код")
}

data class CardDraft(
    val id: Long = 0,
    val name: String = "",
    val organization: String = "",
    val category: CardCategory = CardCategory.OTHER,
    val number: String = "",
    val codeFormat: CodeFormat = CodeFormat.CODE_128,
    val note: String = "",
    val color: Long = 0xFF6750A4,
    val frontPhotoUri: String? = null,
    val backPhotoUri: String? = null,
    val favorite: Boolean = false
)

data class ValidationResult(
    val nameError: String? = null,
    val organizationError: String? = null,
    val numberError: String? = null,
    val noteError: String? = null
) { val hasErrors get() = listOf(nameError, organizationError, numberError, noteError).any { it != null } }

object Ean13 {
    fun isValid(value: String): Boolean {
        if (value.length != 13 || value.any { !it.isDigit() }) return false
        val sum = value.take(12).mapIndexed { index, c -> (c - '0') * if (index % 2 == 0) 1 else 3 }.sum()
        return (10 - sum % 10) % 10 == value.last() - '0'
    }
}

object CardValidator {
    fun normalize(draft: CardDraft) = draft.copy(
        name = draft.name.trim(), organization = draft.organization.trim(),
        number = draft.number.trim(), note = draft.note.trim()
    )

    fun validate(draft: CardDraft): ValidationResult {
        val d = normalize(draft)
        return ValidationResult(
            nameError = when { d.name.isBlank() -> "Укажите название"; d.name.length > 80 -> "Не больше 80 символов"; else -> null },
            organizationError = if (d.organization.length > 80) "Не больше 80 символов" else null,
            numberError = when {
                d.number.isBlank() -> "Укажите номер карты"
                d.number.length > 128 -> "Не больше 128 символов"
                d.codeFormat == CodeFormat.EAN_13 && !Ean13.isValid(d.number) -> "Введите 13 цифр с корректной контрольной суммой"
                else -> null
            },
            noteError = if (d.note.length > 1000) "Не больше 1000 символов" else null
        )
    }

    fun validateAndNormalize(draft: CardDraft): Result<CardDraft> {
        val normalized = normalize(draft)
        val errors = validate(normalized)
        return if (errors.hasErrors) Result.failure(IllegalArgumentException("Проверьте заполненные поля")) else Result.success(normalized)
    }
}
