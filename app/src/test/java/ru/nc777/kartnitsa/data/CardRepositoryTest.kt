package ru.nc777.kartnitsa.data

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.nc777.kartnitsa.domain.CardDraft

class CardRepositoryTest {
    @Test
    fun `save delete restore and import writes are serialized`() = runTest {
        val dao = TrackingDao()
        val repository = CardRepository(dao)
        val entity = CardEntity(id = 1, name = "A", number = "1")

        listOf(
            async { repository.save(CardDraft(name = "New", number = "1")) },
            async { repository.delete(entity) },
            async { repository.restore(entity) },
            async { repository.importAll(listOf(entity.copy(id = 2))) },
        ).awaitAll()

        assertEquals(1, dao.maxConcurrentWrites.get())
    }

    @Test
    fun `saving a missing positive ID fails instead of recreating it`() = runTest {
        val repository = CardRepository(TrackingDao())

        val failure = runCatching {
            repository.save(CardDraft(id = 99, name = "Missing", number = "1"))
        }.exceptionOrNull()
        assertTrue(failure is CardNotFoundException)
    }

    @Test
    fun `save import and explicit reconcile publish current references`() = runTest {
        val dao = TrackingDao()
        val snapshots = mutableListOf<Pair<Set<String>, Set<String>>>()
        val repository = CardRepository(dao) { cards, retained ->
            snapshots += cards.flatMap { listOfNotNull(it.frontPhotoUri, it.backPhotoUri) }.toSet() to retained
        }
        val savedUri = "content://documents/saved"
        val importedUri = "content://documents/imported"

        repository.save(CardDraft(name = "Saved", number = "1", frontPhotoUri = savedUri))
        repository.importAll(listOf(CardEntity(id = 2, name = "Imported", number = "2", frontPhotoUri = importedUri)))
        repository.reconcilePhotoAccess(setOf("content://documents/draft"))

        assertEquals(setOf(savedUri), snapshots[0].first)
        assertEquals(setOf(savedUri, importedUri), snapshots[1].first)
        assertEquals(setOf("content://documents/draft"), snapshots[2].second)
    }

    @Test
    fun `cleanup failure does not turn a committed save into failure`() = runTest {
        val dao = TrackingDao()
        val repository = CardRepository(dao) { _, _ -> error("cleanup unavailable") }

        val id = repository.save(CardDraft(name = "Saved", number = "1"))

        assertEquals(100L, id)
        assertEquals("Saved", dao.get(id)?.name)
    }
}

private class TrackingDao : CardDao {
    private val state = MutableStateFlow<List<CardEntity>>(emptyList())
    private val activeWrites = AtomicInteger()
    val maxConcurrentWrites = AtomicInteger()

    override fun observeAll(): Flow<List<CardEntity>> = state
    override fun observe(id: Long): Flow<CardEntity?> = MutableStateFlow(state.value.firstOrNull { it.id == id })
    override suspend fun get(id: Long): CardEntity? = state.value.firstOrNull { it.id == id }
    override suspend fun getAll(): List<CardEntity> = state.value

    override suspend fun upsert(card: CardEntity): Long = trackWrite {
        val id = if (card.id == 0L) 100L else card.id
        state.value = state.value.filterNot { it.id == id } + card.copy(id = id)
        id
    }

    override suspend fun upsertAll(cards: List<CardEntity>) = trackWrite {
        state.value = state.value.filterNot { local -> cards.any { it.id == local.id } } + cards
    }

    override suspend fun delete(card: CardEntity) = trackWrite {
        state.value = state.value.filterNot { it.id == card.id }
    }

    override suspend fun importAll(cards: List<CardEntity>) {
        upsertAll(cards)
    }

    private suspend fun <T> trackWrite(block: () -> T): T {
        val active = activeWrites.incrementAndGet()
        maxConcurrentWrites.updateAndGet { maxOf(it, active) }
        return try {
            delay(20)
            block()
        } finally {
            activeWrites.decrementAndGet()
        }
    }
}
