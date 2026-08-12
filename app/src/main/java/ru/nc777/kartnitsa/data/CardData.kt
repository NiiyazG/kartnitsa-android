package ru.nc777.kartnitsa.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import ru.nc777.kartnitsa.domain.*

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
    fun toDraft() = CardDraft(id, name, organization, CardCategory.valueOf(category), number,
        CodeFormat.valueOf(codeFormat), note, color, frontPhotoUri, backPhotoUri, favorite)
}

fun CardDraft.toEntity(createdAt: Long = System.currentTimeMillis()) = CardEntity(
    id=id, name=name, organization=organization, category=category.name, number=number,
    codeFormat=codeFormat.name, note=note, color=color, frontPhotoUri=frontPhotoUri,
    backPhotoUri=backPhotoUri, favorite=favorite, createdAt=createdAt, updatedAt=System.currentTimeMillis()
)

@Dao
interface CardDao {
    @Query("SELECT * FROM cards ORDER BY favorite DESC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE id=:id")
    fun observe(id: Long): Flow<CardEntity?>

    @Query("SELECT * FROM cards WHERE id=:id")
    suspend fun get(id: Long): CardEntity?

    @Query("SELECT * FROM cards ORDER BY id")
    suspend fun getAll(): List<CardEntity>

    @Upsert suspend fun upsert(card: CardEntity): Long
    @Upsert suspend fun upsertAll(cards: List<CardEntity>)
    @Delete suspend fun delete(card: CardEntity)
    @Query("DELETE FROM cards") suspend fun clear()

    @Transaction suspend fun importAll(cards: List<CardEntity>) { upsertAll(cards) }
}

@Database(entities=[CardEntity::class], version=1, exportSchema=false)
abstract class CardDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao
}

class CardRepository(private val dao: CardDao) {
    val cards = dao.observeAll()
    fun card(id: Long) = dao.observe(id)
    suspend fun get(id: Long) = dao.get(id)
    suspend fun allNow() = dao.getAll()
    suspend fun save(draft: CardDraft): Long {
        val clean = CardValidator.validateAndNormalize(draft).getOrThrow()
        val old = if (clean.id != 0L) dao.get(clean.id) else null
        return dao.upsert(clean.toEntity(old?.createdAt ?: System.currentTimeMillis()))
    }
    suspend fun toggleFavorite(card: CardEntity) = dao.upsert(card.copy(favorite=!card.favorite, updatedAt=System.currentTimeMillis()))
    suspend fun delete(card: CardEntity) = dao.delete(card)
    suspend fun restore(card: CardEntity) = dao.upsert(card)
    suspend fun importAll(cards: List<CardEntity>) = dao.importAll(cards)
}
