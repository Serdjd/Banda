package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.PersonUpsertRequest
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.shared.repositories.TagRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.PlayedInstrumentType
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import java.util.Optional

/**
 * S10: `person.primary_played_instrument_type_id` names one instrument, but the pair
 * (person, instrument) lives in `person_played_instrument_type`. `updatePerson` replaces the
 * played set wholesale, so it is the route that can leave a member with a primary they no
 * longer play. These tests pin what it must do with the column when the set changes.
 */
class PersonServicePrimaryInstrumentTest {

    @Test
    fun `dropping the current primary from the played set clears the primary`() {
        val group = Group().apply { id = 3L; name = "Winds" }
        val altoSax = PlayedInstrumentType().apply { id = 7L; name = "Alto sax" }
        val clarinet = PlayedInstrumentType().apply { id = 9L; name = "Clarinet" }
        val person = personWith(8L, group, listOf(altoSax, clarinet)).apply {
            primaryPlayedInstrumentType = altoSax
        }
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        Mockito.`when`(people.save(Mockito.any(Person::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Person>(0) }
        val playedTypes = Mockito.mock(PlayedInstrumentTypeRepository::class.java)
        Mockito.`when`(playedTypes.findAllById(setOf(9L))).thenReturn(listOf(clarinet))

        serviceWith(people, playedTypes).updatePerson(
            8L,
            PersonUpsertRequest(
                fullName = "Example Musician",
                groupId = 3L,
                phone = "1234567890",
                playedInstrumentTypeIds = setOf(9L)
            )
        )

        val saved = savedPerson(people)
        assertNull(saved.primaryPlayedInstrumentType)
        assertEquals(setOf(9L), saved.playedInstrumentTypes.map { it.id }.toSet())
    }

    @Test
    fun `keeping the current primary in the played set keeps the primary`() {
        val group = Group().apply { id = 3L; name = "Winds" }
        val altoSax = PlayedInstrumentType().apply { id = 7L; name = "Alto sax" }
        val clarinet = PlayedInstrumentType().apply { id = 9L; name = "Clarinet" }
        val person = personWith(8L, group, listOf(altoSax, clarinet)).apply {
            primaryPlayedInstrumentType = altoSax
        }
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        Mockito.`when`(people.save(Mockito.any(Person::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Person>(0) }
        val playedTypes = Mockito.mock(PlayedInstrumentTypeRepository::class.java)
        Mockito.`when`(playedTypes.findAllById(setOf(7L, 9L))).thenReturn(listOf(altoSax, clarinet))

        serviceWith(people, playedTypes).updatePerson(
            8L,
            PersonUpsertRequest(
                fullName = "Example Musician",
                groupId = 3L,
                phone = "1234567890",
                playedInstrumentTypeIds = setOf(7L, 9L)
            )
        )

        val saved = savedPerson(people)
        assertEquals(7L, saved.primaryPlayedInstrumentType?.id)
        assertEquals(setOf(7L, 9L), saved.playedInstrumentTypes.map { it.id }.toSet())
    }

    @Test
    fun `a member with no primary keeps none after an update`() {
        val group = Group().apply { id = 3L; name = "Winds" }
        val altoSax = PlayedInstrumentType().apply { id = 7L; name = "Alto sax" }
        val person = personWith(8L, group, listOf(altoSax))
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        Mockito.`when`(people.save(Mockito.any(Person::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Person>(0) }
        val playedTypes = Mockito.mock(PlayedInstrumentTypeRepository::class.java)
        Mockito.`when`(playedTypes.findAllById(setOf(7L))).thenReturn(listOf(altoSax))

        serviceWith(people, playedTypes).updatePerson(
            8L,
            PersonUpsertRequest(
                fullName = "Example Musician",
                groupId = 3L,
                phone = "1234567890",
                playedInstrumentTypeIds = setOf(7L)
            )
        )

        val saved = savedPerson(people)
        assertNull(saved.primaryPlayedInstrumentType)
        assertEquals(setOf(7L), saved.playedInstrumentTypes.map { it.id }.toSet())
    }

    @Test
    fun `emptying the played set leaves the member with no primary`() {
        val group = Group().apply { id = 3L; name = "Winds" }
        val altoSax = PlayedInstrumentType().apply { id = 7L; name = "Alto sax" }
        val person = personWith(8L, group, listOf(altoSax)).apply {
            primaryPlayedInstrumentType = altoSax
        }
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        Mockito.`when`(people.save(Mockito.any(Person::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Person>(0) }
        val playedTypes = Mockito.mock(PlayedInstrumentTypeRepository::class.java)
        Mockito.`when`(playedTypes.findAllById(emptySet<Long>())).thenReturn(emptyList())

        serviceWith(people, playedTypes).updatePerson(
            8L,
            PersonUpsertRequest(
                fullName = "Example Musician",
                groupId = 3L,
                phone = "1234567890",
                playedInstrumentTypeIds = emptySet()
            )
        )

        val saved = savedPerson(people)
        assertNull(saved.primaryPlayedInstrumentType)
        assertEquals(emptySet<Long>(), saved.playedInstrumentTypes.map { it.id }.toSet())
    }

    private fun personWith(
        id: Long,
        group: Group,
        playedTypes: List<PlayedInstrumentType>
    ): Person = Person().apply {
        this.id = id
        fullName = "Example Musician"
        phone = "1234567890"
        this.group = group
        playedInstrumentTypes = playedTypes.toMutableSet()
    }

    private fun serviceWith(
        people: PersonRepository,
        playedTypes: PlayedInstrumentTypeRepository
    ): PersonService = PersonService(
        people,
        Mockito.mock(GroupRepository::class.java),
        Mockito.mock(TagRepository::class.java),
        playedTypes
    )

    private fun savedPerson(people: PersonRepository): Person {
        val captor = ArgumentCaptor.forClass(Person::class.java)
        Mockito.verify(people).save(captor.capture())
        return captor.value
    }
}
