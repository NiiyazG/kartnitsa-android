package ru.nc777.kartnitsa.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import ru.nc777.kartnitsa.domain.CardCategory
import ru.nc777.kartnitsa.domain.CardDraft
import ru.nc777.kartnitsa.domain.CardValidator
import ru.nc777.kartnitsa.domain.CodeFormat

@Serializable
@Entity(tableName = "cards")
data class CardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val organization: String = "",
    val category: String = CardCategory.OTHER.name,
    val number: String,
    val codeFormat: String = CodeFormat.CODE_128.name,
    val note: String = "",
    val color: Long = 0xFF6750A4,
    val frontPhotoUri: String? = null,
    val backPhotoUri: String? = null,
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toDraft() = CardDraft(
        id,
        name,
        organization,
        CardCategory.valueOf(category),
        number,
        CodeFormat.valueOf(codeFormat),
        note,
        color,
        frontPhotoUri,
        backPhotoUri,
        favorite,
    )
}

fun CardDraft.toEntity(
    createdAt: Long = System.currentTimeMillis(),
    updatedAt: Long = System.currentTimeMillis(),
) = CardEntity(
    id = id,
    name = name,
    organization = organization,
    category = category.name,
    number = number,
    codeFormat = codeFormat.name,
    note = note,
    color = color,
    frontPhotoUri = frontPhotoUri,
    backPhotoUri = backPhotoUri,
    favorite = favorite,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

object CardQuery {
    fun filterAndSort(
        cards: List<CardEntity>,
        query: String,
        category: CardCategory?,
        favoritesOnly: Boolean,
    ): List<CardEntity> {
        val normalizedQuery = query.trim()
        return cards.asSequence()
            .filter { card ->
                (!favoritesOnly || card.favorite) &&
                    (category == null || card.category == category.name) &&
                    (normalizedQuery.isBlank() ||
                        card.name.contains(normalizedQuery, ignoreCase = true) ||
                        card.organization.contains(normalizedQuery, ignoreCase = true) ||
                        card.number.contains(normalizedQuery, ignoreCase = true))
            }
            .sortedWith(
                compareByDescending<CardEntity> { it.favorite }
                    .thenByDescending { it.updatedAt }
                    .thenByDescending { it.id },
            )
            .toList()
    }
}

@Dao
interface CardDao {
    @Query("SELECT * FROM cards ORDER BY favorite DESC, updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE id=:id")
    fun observe(id: Long): Flow<CardEntity?>

    @Query("SELECT * FROM cards WHERE id=:id")
    suspend fun get(id: Long): CardEntity?

    @Query("SELECT * FROM cards ORDER BY id")
    suspend fun getAll(): List<CardEntity>

    @Upsert
    suspend fun upsert(card: CardEntity): Long

    @Upsert
    suspend fun upsertAll(cards: List<CardEntity>)

    @Delete
    suspend fun delete(card: CardEntity)

    @Transaction
    suspend fun importAll(cards: List<CardEntity>) {
        upsertAll(cards)
    }
}

@Database(entities = [CardEntity::class], version = 1, exportSchema = true)
abstract class CardDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao
}

class CardRepository(
    private val dao: CardDao,
    private val reconcilePhotos: suspend (List<CardEntity>, Set<String>) -> Unit = { _, _ -> },
) {
    private val writeMutex = Mutex()

    val cards = dao.observeAll()

    fun card(id: Long) = dao.observe(id)

    suspend fun get(id: Long) = dao.get(id)

    suspend fun allNow() = dao.getAll()

    suspend fun save(draft: CardDraft): Long = writeMutex.withLock {
        val clean = CardValidator.validateAndNormalize(draft).getOrThrow()
        val old = if (clean.id != 0L) {
            dao.get(clean.id) ?: throw CardNotFoundException(clean.id)
        } else {
            null
        }
        dao.upsert(clean.toEntity(old?.createdAt ?: System.currentTimeMillis())).also { reconcileBestEffort() }
    }

    suspend fun toggleFavorite(card: CardEntity) = writeMutex.withLock {
        dao.upsert(card.copy(favorite = !card.favorite, updatedAt = System.currentTimeMillis()))
    }

    suspend fun delete(card: CardEntity) = writeMutex.withLock {
        dao.delete(card)
        reconcileBestEffort()
    }

    suspend fun restore(card: CardEntity) = writeMutex.withLock {
        dao.upsert(card)
        reconcileBestEffort()
    }

    suspend fun importAll(cards: List<CardEntity>) = writeMutex.withLock {
        dao.importAll(cards)
        reconcileBestEffort()
    }

    suspend fun reconcilePhotoAccess(retained: Set<String> = emptySet()) = writeMutex.withLock {
        reconcileBestEffort(retained)
    }

    private suspend fun reconcileBestEffort(retained: Set<String> = emptySet()) {
        try {
            reconcilePhotos(dao.getAll(), retained)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A later mutation or startup reconciliation retries cleanup.
        }
    }
}

class CardNotFoundException(id: Long) : IllegalStateException("Карта с ID $id не найдена")
