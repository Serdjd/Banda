package com.treintaytres.inventory.repositories

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.data.jpa.repository.Query

class PersonRepositoryQueryTest {
    @Test
    fun `people list projections derive active items from assignments`() {
        val listQueries = PersonRepository::class.java.declaredMethods
            .filter { it.name in setOf("getAll", "getAllByGroupId", "findPeopleByFullName") }
            .associate { it.name to it.getAnnotation(Query::class.java) }

        assertTrue(listQueries.size == 3)
        assertTrue(listQueries.values.all { it.nativeQuery })
        listQueries.values.forEach { annotation ->
            val query = annotation.value.lowercase()
            assertTrue(annotation.value.contains("p.id AS id"))
            assertTrue(annotation.value.contains("p.fullname AS fullName"))
            assertTrue(annotation.value.contains("AS itemsAssigned"))
            assertTrue(query.contains("left join item_assignment ai on ai.person_id = p.id and ai.returned_at is null"))
            assertTrue(query.contains("left join item it on it.id = ai.item_id"))
            assertTrue(query.contains("left join item_instrument ii on ii.id = it.id"))
            assertTrue(query.contains("left join item_uniform iu on iu.id = it.id"))
            assertTrue(query.contains("cast(count(ai.id) as int)"))
            assertTrue(query.contains("coalesce(max(case when ii.id is not null then it.name end), '') as instrument"))
            assertTrue(query.contains("coalesce(max(case when iu.id is not null then it.name end), '') as suit"))
            assertTrue(query.contains("group by p.id, p.fullname"))
            assertFalse(query.contains("main_instrument"))
            assertFalse(query.contains("jacket"))
        }
        assertFalse(listQueries.getValue("getAll").value.contains("WHERE", ignoreCase = true))
        assertTrue(listQueries.getValue("getAllByGroupId").value.contains("WHERE p.group_id = :groupId"))
        assertTrue(listQueries.getValue("findPeopleByFullName").value
            .contains("WHERE p.fullname LIKE CONCAT('%', :fullName, '%')"))
    }
}
