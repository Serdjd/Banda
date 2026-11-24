package com.treintaytres.inventory.repositories

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.data.jpa.repository.Query

class ItemRepositoryQueryTest {
    @Test
    fun `list query is explicit for all item subtypes`() {
        val method = ItemRepository::class.java.getDeclaredMethod("getAll")
        val query = method.getAnnotation(Query::class.java)

        assertNotNull(query)
        assertTrue(query.value.contains("from Item", ignoreCase = true))
    }

    @Test
    fun `search query converts global numeric serial code before concatenation`() {
        val method = ItemRepository::class.java.getDeclaredMethod("findItemByNameOrCode", String::class.java)
        val query = method.getAnnotation(Query::class.java).value.lowercase()

        assertTrue(query.contains("cast(item.serialcode as string)"))
    }
}
