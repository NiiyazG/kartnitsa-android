package ru.nc777.kartnitsa.backup

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import ru.nc777.kartnitsa.data.CardEntity
import ru.nc777.kartnitsa.data.CardRepository
import ru.nc777.kartnitsa.domain.*

@Serializable
data class BackupDocument(val version: Int = 1, val exportedAt: Long, val cards: List<CardEntity>)
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

class BackupCodec(private val json: Json = Json { encodeDefaults=true; ignoreUnknownKeys=false }) {
    companion object { const val VERSION=1; const val MAX_BYTES=2*1024*1024; const val MAX_CARDS=5000 }

    fun encode(cards: List<CardEntity>): ByteArray {
        if (cards.size > MAX_CARDS) throw BackupException("В копии может быть не больше $MAX_CARDS карт")
        cards.forEachIndexed { index, card -> validate(card, index) }
        val bytes = json.encodeToString(BackupDocument(VERSION, System.currentTimeMillis(), cards)).toByteArray()
        if (bytes.size > MAX_BYTES) throw BackupException("Размер копии превышает 2 МиБ")
        return bytes
    }

    fun decode(bytes: ByteArray): BackupDocument {
        if (bytes.size > MAX_BYTES) throw BackupException("Файл превышает допустимые 2 МиБ")
        val doc = try { json.decodeFromString<BackupDocument>(bytes.decodeToString()) }
        catch (e: SerializationException) { throw BackupException("Некорректный JSON или неизвестные поля", e) }
        catch (e: IllegalArgumentException) { throw BackupException("Не удалось прочитать копию", e) }
        if (doc.version != VERSION) throw BackupException("Неподдерживаемая версия копии: ${doc.version}")
        if (doc.cards.size > MAX_CARDS) throw BackupException("В копии больше $MAX_CARDS карт")
        if (doc.cards.map { it.id }.toSet().size != doc.cards.size) throw BackupException("В копии повторяются идентификаторы карт")
        doc.cards.forEachIndexed { index, card -> validate(card, index) }
        return doc
    }

    private fun validate(card: CardEntity, index: Int) {
        val category = try { CardCategory.valueOf(card.category) } catch (_: IllegalArgumentException) { throw BackupException("Карта ${index+1}: неизвестная категория") }
        val format = try { CodeFormat.valueOf(card.codeFormat) } catch (_: IllegalArgumentException) { throw BackupException("Карта ${index+1}: неизвестный формат кода") }
        val result = CardValidator.validate(CardDraft(card.id, card.name, card.organization, category, card.number, format, card.note,
            card.color, card.frontPhotoUri, card.backPhotoUri, card.favorite))
        if (card.id <= 0 || result.hasErrors) throw BackupException("Карта ${index+1}: недопустимые значения")
        listOf(card.frontPhotoUri, card.backPhotoUri).filterNotNull().forEach {
            if (!it.startsWith("content://") || it.length > 2048) throw BackupException("Карта ${index+1}: недопустимая ссылка на фото")
        }
    }
}

class BackupService(private val resolver: ContentResolver, private val repository: CardRepository, private val codec: BackupCodec = BackupCodec()) {
    suspend fun export(uri: Uri): Int = withContext(Dispatchers.IO) {
        val cards = repository.allNow(); val bytes = codec.encode(cards)
        resolver.openOutputStream(uri, "wt")?.use { output -> output.write(bytes); output.flush() }
            ?: throw BackupException("Не удалось открыть файл для записи")
        cards.size
    }

    suspend fun import(uri: Uri): Int = withContext(Dispatchers.IO) {
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192); var total=0
            while (true) { val count=input.read(chunk); if(count<0) break; total+=count; if(total>BackupCodec.MAX_BYTES) throw BackupException("Файл превышает допустимые 2 МиБ"); buffer.write(chunk,0,count) }
            buffer.toByteArray()
        } ?: throw BackupException("Не удалось открыть файл")
        val document = codec.decode(bytes)
        repository.importAll(document.cards)
        document.cards.size
    }
}
