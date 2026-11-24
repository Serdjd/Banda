package com.treintaytres.inventory.repositories

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.data.jpa.repository.Query

class PersonRepositoryQueryTest {
    @Test
    fun `people list projections retain people without optional instrument or jacket`() {
        val listQueries = PersonRepository::class.java.declaredMethods
            .filter { it.name in setOf("getAll", "getAllByGroupId", "findPeopleByFullName") }
            .map { it.getAnnotation(Query::class.java).value.lowercase() }

        assertTrue(listQueries.size == 3)
        assertTrue(listQueries.all { it.contains("left join p.maininstrument") })
        assertTrue(listQueries.all { it.contains("left join p.jacket") })
        assertTrue(listQueries.all { it.contains("coalesce(") })
    }
}
