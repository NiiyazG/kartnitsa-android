package ru.nc777.kartnitsa.backup

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import ru.nc777.kartnitsa.data.CardEntity
import ru.nc777.kartnitsa.data.CardRepository
import ru.nc777.kartnitsa.domain.CardCategory
import ru.nc777.kartnitsa.domain.CardDraft
import ru.nc777.kartnitsa.domain.CardValidator
import ru.nc777.kartnitsa.domain.CodeFormat

@Serializable
data class BackupDocument(
    val version: Int,
    val exportedAt: Long,
    val cards: List<BackupCard>,
)

@Serializable
data class BackupCard(
    val id: Long,
    val name: String,
    val organization: String?,
    val category: String,
    val number: String,
    val codeFormat: String,
    val note: String?,
    val color: Long,
    val favorite: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun toEntity() = CardEntity(
        id = id,
        name = name,
        organization = organization.orEmpty(),
        category = category,
        number = number,
        codeFormat = codeFormat,
        note = note.orEmpty(),
        color = color,
        frontPhotoUri = null,
        backPhotoUri = null,
        favorite = favorite,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

private fun CardEntity.toBackupCard() = BackupCard(
    id = id,
    name = name,
    organization = organization.ifBlank { null },
    category = category,
    number = number,
    codeFormat = codeFormat,
    note = note.ifBlank { null },
    color = color,
    favorite = favorite,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

class BackupCodec(
    private val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        explicitNulls = true
    },
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val VERSION = 1
        const val MAX_BYTES = 2 * 1024 * 1024
        const val MAX_CARDS = 5000
        const val MAX_IMPORT_ID = 1_000_000_000_000L
    }

    fun encode(cards: List<CardEntity>): ByteArray {
        if (cards.size > MAX_CARDS) {
            throw BackupException("В копии может быть не больше $MAX_CARDS карт")
        }
        val portableCards = cards.map(CardEntity::toBackupCard)
        validateCards(portableCards)
        val bytes = json.encodeToString(
            BackupDocument(VERSION, currentTimeMillis(), portableCards),
        ).toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_BYTES) throw BackupException("Размер копии превышает 2 МиБ")
        return bytes
    }

    fun decode(bytes: ByteArray): BackupDocument {
        if (bytes.size > MAX_BYTES) throw BackupException("Файл превышает допустимые 2 МиБ")
        val text = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (error: Exception) {
            throw BackupException("Файл должен быть корректным UTF-8 JSON", error)
        }
        val document = try {
            json.decodeFromString<BackupDocument>(text)
        } catch (error: SerializationException) {
            throw BackupException("Некорректный JSON, неизвестные или отсутствующие поля", error)
        } catch (error: IllegalArgumentException) {
            throw BackupException("Не удалось прочитать копию", error)
        }
        if (document.version != VERSION) {
            throw BackupException("Неподдерживаемая версия копии: ${document.version}")
        }
        if (document.exportedAt < 0) throw BackupException("Некорректное время экспорта")
        if (document.cards.size > MAX_CARDS) throw BackupException("В копии больше $MAX_CARDS карт")
        validateCards(document.cards)
        return document
    }

    private fun validateCards(cards: List<BackupCard>) {
        if (cards.map { it.id }.toSet().size != cards.size) {
            throw BackupException("В копии повторяются идентификаторы карт")
        }
        cards.forEachIndexed(::validate)
    }

    private fun validate(index: Int, card: BackupCard) {
        val category = enumValue<CardCategory>(card.category) {
            "Карта ${index + 1}: неизвестная категория"
        }
        val format = enumValue<CodeFormat>(card.codeFormat) {
            "Карта ${index + 1}: неизвестный формат кода"
        }
        val result = CardValidator.validate(
            CardDraft(
                id = card.id,
                name = card.name,
                organization = card.organization.orEmpty(),
                category = category,
                number = card.number,
                codeFormat = format,
                note = card.note.orEmpty(),
                color = card.color,
                favorite = card.favorite,
            ),
        )
        val validArgbRange = card.color in Int.MIN_VALUE.toLong()..0xFFFF_FFFFL
        val opaqueArgb = validArgbRange && ((card.color and 0xFFFF_FFFFL) ushr 24) == 0xFFL
        if (card.id !in 1..MAX_IMPORT_ID || result.hasErrors || !opaqueArgb || card.createdAt < 0 || card.updatedAt < 0) {
            throw BackupException("Карта ${index + 1}: недопустимые значения")
        }
        if (card.name != card.name.trim() || card.number != card.number.trim() ||
            card.organization?.let { it != it.trim() } == true || card.note?.let { it != it.trim() } == true
        ) {
            throw BackupException("Карта ${index + 1}: строки должны быть без пробелов по краям")
        }
    }

    private inline fun <reified T : Enum<T>> enumValue(
        value: String,
        errorMessage: () -> String,
    ): T = try {
        enumValueOf<T>(value)
    } catch (_: IllegalArgumentException) {
        throw BackupException(errorMessage())
    }
}

class BackupService(
    private val resolver: ContentResolver,
    private val repository: CardRepository,
    private val codec: BackupCodec = BackupCodec(),
) {
    suspend fun export(uri: Uri): Int = withContext(Dispatchers.IO) {
        val cards = repository.allNow()
        val bytes = codec.encode(cards)
        resolver.openOutputStream(uri, "wt")?.use { output ->
            output.write(bytes)
            output.flush()
        } ?: throw BackupException("Не удалось открыть файл для записи")
        cards.size
    }

    suspend fun import(uri: Uri): Int = withContext(Dispatchers.IO) {
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                total += count
                if (total > BackupCodec.MAX_BYTES) {
                    throw BackupException("Файл превышает допустимые 2 МиБ")
                }
                buffer.write(chunk, 0, count)
            }
            buffer.toByteArray()
        } ?: throw BackupException("Не удалось открыть файл")
        val document = codec.decode(bytes)
        val entities = document.cards.map(BackupCard::toEntity)
        repository.importAll(entities)
        entities.size
    }
}
