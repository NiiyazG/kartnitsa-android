package ru.nc777.kartnitsa.data

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.nc777.kartnitsa.domain.CardCategory

class CardQueryTest {
    private fun card(
        id: Long,
        name: String,
        organization: String = "",
        number: String = "",
        category: String = CardCategory.OTHER.name,
        favorite: Boolean = false,
        updatedAt: Long = 0,
    ) = CardEntity(
        id = id,
        name = name,
        organization = organization,
        number = number,
        category = category,
        favorite = favorite,
        updatedAt = updatedAt,
    )

    @Test
    fun `search is case insensitive over name organization and number`() {
        val cards = listOf(
            card(1, "Museum", number = "ZX-42"),
            card(2, "Shop", organization = "ACME"),
            card(3, "Café"),
        )

        assertEquals(listOf(1L), CardQuery.filterAndSort(cards, "zx-42", null, false).map { it.id })
        assertEquals(listOf(2L), CardQuery.filterAndSort(cards, "acme", null, false).map { it.id })
        assertEquals(listOf(3L), CardQuery.filterAndSort(cards, "CAFÉ", null, false).map { it.id })
    }

    @Test
    fun `filters combine with AND and sort favorites then updated descending`() {
        val cards = listOf(
            card(1, "Match", category = CardCategory.FOOD.name, favorite = false, updatedAt = 100),
            card(2, "Match", category = CardCategory.FOOD.name, favorite = true, updatedAt = 10),
            card(3, "Match", category = CardCategory.FOOD.name, favorite = true, updatedAt = 20),
            card(4, "Match", category = CardCategory.HEALTH.name, favorite = true, updatedAt = 30),
        )

        assertEquals(
            listOf(3L, 2L),
            CardQuery.filterAndSort(cards, "match", CardCategory.FOOD, favoritesOnly = true).map { it.id },
        )
        assertEquals(
            listOf(4L, 3L, 2L, 1L),
            CardQuery.filterAndSort(cards, "", null, favoritesOnly = false).map { it.id },
        )
    }
}
