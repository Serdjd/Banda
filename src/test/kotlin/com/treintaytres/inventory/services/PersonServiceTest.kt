package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.PersonUpsertRequest
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.shared.models.Tag
import com.treintaytres.shared.repositories.TagRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.PlayedInstrumentType
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import java.util.Optional

class PersonServiceTest {
    @Test
    fun `person creation persists an active group shared tags and played types`() {
        val group = Group().apply { id = 3L; name = "Winds" }
        val tag = Tag().apply { id = 4L; name = "Volunteer" }
        val playedType = PlayedInstrumentType().apply { id = 7L; name = "Alto sax" }
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.save(Mockito.any(com.treintaytres.user.models.Person::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<com.treintaytres.user.models.Person>(0).apply { id = 8L } }
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findById(3L)).thenReturn(Optional.of(group))
        val tags = Mockito.mock(TagRepository::class.java)
        Mockito.`when`(tags.findAllById(setOf(4L))).thenReturn(listOf(tag))
        val playedTypes = Mockito.mock(PlayedInstrumentTypeRepository::class.java)
        Mockito.`when`(playedTypes.findAllById(setOf(7L))).thenReturn(listOf(playedType))

        val response = PersonService(people, groups, tags, playedTypes).createPerson(
            PersonUpsertRequest(
                fullName = "Example Musician",
                groupId = 3L,
                phone = "123456789012",
                federated = false,
                tagIds = setOf(4L),
                playedInstrumentTypeIds = setOf(7L)
            )
        )
        val captor = ArgumentCaptor.forClass(com.treintaytres.user.models.Person::class.java)
        Mockito.verify(people).save(captor.capture())

        assertEquals(3L, response.groupId)
        assertEquals("123456789012", captor.value.phone)
        assertEquals(setOf(4L), captor.value.tags.map { it.id }.toSet())
        assertEquals(setOf(7L), captor.value.playedInstrumentTypes.map { it.id }.toSet())
    }

    @Test
    fun `inactive groups are rejected when creating a person`() {
        val group = Group().apply { id = 3L; name = "Inactive"; active = false }
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findById(3L)).thenReturn(Optional.of(group))
        val people = Mockito.mock(PersonRepository::class.java)

        assertThrows(IllegalArgumentException::class.java) {
            PersonService(
                people,
                groups,
                Mockito.mock(TagRepository::class.java),
                Mockito.mock(PlayedInstrumentTypeRepository::class.java)
            ).createPerson(PersonUpsertRequest("New Musician", 3L, "1234567890"))
        }
        Mockito.verify(people, Mockito.never()).save(Mockito.any(com.treintaytres.user.models.Person::class.java))
    }

    @Test
    fun `person edits may preserve existing inactive group tags and played types`() {
        val group = Group().apply { id = 3L; name = "Inactive"; active = false }
        val tag = Tag().apply { id = 4L; name = "Legacy"; active = false }
        val playedType = PlayedInstrumentType().apply { id = 7L; name = "Legacy type"; active = false }
        val person = com.treintaytres.user.models.Person().apply {
            id = 8L
            fullName = "Example Musician"
            this.group = group
            tags = mutableSetOf(tag)
            playedInstrumentTypes = mutableSetOf(playedType)
        }
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        Mockito.`when`(people.save(person)).thenReturn(person)
        val groups = Mockito.mock(GroupRepository::class.java)
        val tags = Mockito.mock(TagRepository::class.java)
        Mockito.`when`(tags.findAllById(setOf(4L))).thenReturn(listOf(tag))
        val playedTypes = Mockito.mock(PlayedInstrumentTypeRepository::class.java)
        Mockito.`when`(playedTypes.findAllById(setOf(7L))).thenReturn(listOf(playedType))

        val result = PersonService(
            people,
            groups,
            tags,
            playedTypes
        ).updatePerson(
            8L,
            PersonUpsertRequest(
                "Renamed Musician",
                3L,
                "1234567890",
                tagIds = setOf(4L),
                playedInstrumentTypeIds = setOf(7L)
            )
        )

        assertEquals("Renamed Musician", result.fullName)
        assertEquals("Inactive", result.groupName)
        assertEquals(setOf(4L), person.tags.map { it.id }.toSet())
        assertEquals(setOf(7L), person.playedInstrumentTypes.map { it.id }.toSet())
        // S3: an unchanged group is kept as it is, so a deactivated section never makes its
        // members uneditable and is never re-validated through the repository.
        Mockito.verify(groups, Mockito.never()).findById(Mockito.anyLong())
    }

    @Test
    fun `person updates reject a changed inactive group but keep the stored one`() {
        val currentGroup = Group().apply { id = 3L; name = "Winds" }
        val inactiveGroup = Group().apply { id = 4L; name = "Old section"; active = false }
        val person = com.treintaytres.user.models.Person().apply {
            id = 8L
            fullName = "Example Musician"
            phone = "1234567890"
            this.group = currentGroup
        }
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findById(4L)).thenReturn(Optional.of(inactiveGroup))

        val error = assertThrows(IllegalArgumentException::class.java) {
            PersonService(
                people,
                groups,
                Mockito.mock(TagRepository::class.java),
                Mockito.mock(PlayedInstrumentTypeRepository::class.java)
            ).updatePerson(8L, PersonUpsertRequest("Renamed Musician", 4L, "1234567890"))
        }

        assertEquals("Person group must be active", error.message)
        assertEquals(currentGroup, person.group)
        assertEquals("Example Musician", person.fullName)
        Mockito.verify(people, Mockito.never()).save(Mockito.any(com.treintaytres.user.models.Person::class.java))
    }

    @Test
    fun `group leaders must be removed before changing their group`() {
        val currentGroup = Group().apply { id = 3L; name = "Winds" }
        val newGroup = Group().apply { id = 4L; name = "Strings" }
        val user = User().apply { id = 11L; role = Role.GROUP_LEADER }
        val person = com.treintaytres.user.models.Person().apply {
            id = 8L
            fullName = "Example Leader"
            group = currentGroup
            this.user = user
        }
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findById(4L)).thenReturn(Optional.of(newGroup))
        val service = PersonService(
            people,
            groups,
            Mockito.mock(TagRepository::class.java),
            Mockito.mock(PlayedInstrumentTypeRepository::class.java)
        )

        assertThrows(IllegalArgumentException::class.java) {
            service.updatePerson(8L, PersonUpsertRequest("Example Leader", 4L, "1234567890"))
        }
        Mockito.verify(people, Mockito.never()).save(person)
    }

    @Test
    fun `person creation rejects blank or overlong phones`() {
        listOf(
            "" to "Person phone must not be blank",
            "   " to "Person phone must not be blank",
            "1234567890123" to "Person phone must not exceed 12 characters"
        ).forEach { (phone, message) ->
            val group = Group().apply { id = 3L; name = "Winds" }
            val people = Mockito.mock(PersonRepository::class.java)
            val groups = Mockito.mock(GroupRepository::class.java)
            Mockito.`when`(groups.findById(3L)).thenReturn(Optional.of(group))

            val error = assertThrows(IllegalArgumentException::class.java) {
                PersonService(
                    people,
                    groups,
                    Mockito.mock(TagRepository::class.java),
                    Mockito.mock(PlayedInstrumentTypeRepository::class.java)
                ).createPerson(PersonUpsertRequest("New Musician", 3L, phone))
            }

            assertEquals(message, error.message)
            Mockito.verify(people, Mockito.never()).save(Mockito.any(com.treintaytres.user.models.Person::class.java))
        }
    }

    @Test
    fun `person updates reject blank or overlong phones without changing the stored phone`() {
        listOf(
            "" to "Person phone must not be blank",
            "   " to "Person phone must not be blank",
            "1234567890123" to "Person phone must not exceed 12 characters"
        ).forEach { (phone, message) ->
            val group = Group().apply { id = 3L; name = "Winds" }
            val person = com.treintaytres.user.models.Person().apply {
                id = 8L
                fullName = "Example Musician"
                this.phone = "1234567890"
                this.group = group
            }
            val people = Mockito.mock(PersonRepository::class.java)
            Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))

            val error = assertThrows(IllegalArgumentException::class.java) {
                PersonService(
                    people,
                    Mockito.mock(GroupRepository::class.java),
                    Mockito.mock(TagRepository::class.java),
                    Mockito.mock(PlayedInstrumentTypeRepository::class.java)
                ).updatePerson(8L, PersonUpsertRequest("Example Musician", 3L, phone))
            }

            assertEquals(message, error.message)
            assertEquals("1234567890", person.phone)
            Mockito.verify(people, Mockito.never()).save(person)
        }
    }
}
