package com.treintaytres.inventory.models

import com.treintaytres.inventory.repositories.ItemRepository
import com.treintaytres.user.models.Person
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.data.jpa.repository.Query
import jakarta.persistence.Entity
import jakarta.persistence.ManyToMany
import jakarta.persistence.ManyToOne

class InventoryPersistenceModelTest {
    @Test
    fun `item status and physical location are database catalog associations`() {
        val status = Item::class.java.getDeclaredField("status")
        val location = Item::class.java.getDeclaredField("location")

        assertEquals("com.treintaytres.inventory.models.ItemStatus", status.type.name)
        assertNotNull(status.getAnnotation(ManyToOne::class.java))
        assertEquals("com.treintaytres.inventory.models.Location", location.type.name)
        assertNotNull(location.getAnnotation(ManyToOne::class.java))
    }

    @Test
    fun `uniform size is persisted as text`() {
        assertEquals(String::class.java, Uniform::class.java.getDeclaredField("size").type)
    }

    @Test
    fun `assignment rows have surrogate identifiers for repeated cycles`() {
        assertEquals(Long::class.javaObjectType, PersonInstrument::class.java.getDeclaredField("id").type)
        val uniformId = Class.forName("com.treintaytres.user.models.PersonUniform")
            .getDeclaredField("id")
        assertEquals(Long::class.javaObjectType, uniformId.type)
    }

    @Test
    fun `people and physical items use the shared tag and played-type catalogs`() {
        val personTags = Person::class.java.getDeclaredField("tags")
        val playedTypes = Person::class.java.getDeclaredField("playedInstrumentTypes")
        val instrumentTags = Instrument::class.java.getDeclaredField("tags")
        val uniformTags = Uniform::class.java.getDeclaredField("tags")

        assertNotNull(personTags.getAnnotation(ManyToMany::class.java))
        assertNotNull(playedTypes.getAnnotation(ManyToMany::class.java))
        assertNotNull(instrumentTags.getAnnotation(ManyToMany::class.java))
        assertNotNull(uniformTags.getAnnotation(ManyToMany::class.java))
    }

    @Test
    fun `categories groups and catalogs support deactivation`() {
        assertTrue(Category::class.java.getDeclaredField("active").type == Boolean::class.javaPrimitiveType)
        assertTrue(Class.forName("com.treintaytres.user.models.Group")
            .getDeclaredField("active").type == Boolean::class.javaPrimitiveType)
        assertNotNull(Class.forName("com.treintaytres.inventory.models.ItemStatus")
            .getAnnotation(Entity::class.java))
        assertNotNull(Class.forName("com.treintaytres.inventory.models.Location")
            .getAnnotation(Entity::class.java))
        assertNotNull(Class.forName("com.treintaytres.shared.models.Tag")
            .getAnnotation(Entity::class.java))
        assertNotNull(Class.forName("com.treintaytres.user.models.PlayedInstrumentType")
            .getAnnotation(Entity::class.java))
    }

    @Test
    fun `category type is immutable through ORM updates`() {
        val typeColumn = Category::class.java.getDeclaredField("type")
            .getAnnotation(jakarta.persistence.Column::class.java)

        assertFalse(typeColumn.updatable)
    }

    @Test
    fun `serial code allocation uses a global database sequence`() {
        val method = ItemRepository::class.java.getDeclaredMethod("nextSerialCode")
        val query = method.getAnnotation(Query::class.java)

        assertTrue(query.nativeQuery)
        assertTrue(query.value.contains("nextval(", ignoreCase = true))
        assertTrue(query.value.contains("serial_code_seq", ignoreCase = true))
    }

    @Test
    fun `assignment history has only the required event types`() {
        val history = Class.forName("com.treintaytres.inventory.models.ItemHistory")

        assertNotNull(history.getAnnotation(Entity::class.java))
        val actions = Class.forName("com.treintaytres.inventory.models.ItemHistoryAction")
            .enumConstants
            .map { (it as Enum<*>).name }
        assertEquals(
            setOf("ASSIGNED", "UNASSIGNED", "LOCATION_CHANGED", "STATUS_CHANGED"),
            actions.toSet()
        )
    }
}
