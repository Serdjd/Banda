package com.treintaytres.inventory.services

import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.ItemHistory
import com.treintaytres.inventory.models.ItemHistoryAction
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.models.Location
import com.treintaytres.inventory.models.PersonInstrument
import com.treintaytres.inventory.models.Uniform
import com.treintaytres.inventory.repositories.InstrumentRepository
import com.treintaytres.inventory.repositories.ItemHistoryRepository
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.LocationRepository
import com.treintaytres.inventory.repositories.PersonInstrumentRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.inventory.repositories.UniformRepository
import com.treintaytres.inventory.repositories.UniformAssignmentRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.models.PersonUniform
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import java.util.Optional

class InventoryOperationsServiceTest {
    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `non-available instruments cannot be assigned`() {
        val instrument = instrument(statusName = "MAINTENANCE")
        val instruments = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(instruments.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        val assignments = Mockito.mock(PersonInstrumentRepository::class.java)
        val people = Mockito.mock(PersonRepository::class.java)
        val history = Mockito.mock(ItemHistoryRepository::class.java)
        val service = service(instruments, assignments, people, history)

        assertThrows(IllegalArgumentException::class.java) {
            service.assignInstrument(8L, 22L)
        }
        Mockito.verify(assignments, Mockito.never()).save(Mockito.any(PersonInstrument::class.java))
        Mockito.verify(history, Mockito.never()).save(Mockito.any(ItemHistory::class.java))
    }

    @Test
    fun `authorized administrator without linked person can assign inventory`() {
        val admin = User().apply {
            id = 19L
            email = "admin@example.test"
            role = Role.ADMIN
        }
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(admin, null)
        val person = Person().apply {
            id = 8L
            fullName = "Example Musician"
            group = Group().apply { id = 3L }
        }
        val instrument = instrument(statusName = "AVAILABLE")
        val instruments = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(instruments.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        Mockito.`when`(instruments.save(instrument)).thenReturn(instrument)
        val assignments = Mockito.mock(PersonInstrumentRepository::class.java)
        Mockito.`when`(assignments.existsByInstrument_IdAndReturnedAtIsNull(22L)).thenReturn(false)
        Mockito.`when`(assignments.save(Mockito.any(PersonInstrument::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<PersonInstrument>(0).apply { id = 31L } }
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        val assigned = ItemStatus().apply { id = 2L; name = "ASSIGNED" }
        val statuses = Mockito.mock(ItemStatusRepository::class.java)
        Mockito.`when`(statuses.findByNameAndActiveTrue("ASSIGNED")).thenReturn(assigned)
        val history = Mockito.mock(ItemHistoryRepository::class.java)
        val assignmentCaptor = ArgumentCaptor.forClass(PersonInstrument::class.java)

        val response = service(instruments, assignments, people, history, statuses)
            .assignInstrument(8L, 22L)

        Mockito.verify(assignments).save(assignmentCaptor.capture())
        assertEquals(admin, assignmentCaptor.value.assignedByUser)
        assertEquals(null, assignmentCaptor.value.assignedBy)
        assertEquals(admin.id, response.assignedById)
        assertEquals(admin.email, response.assignedByName)
    }

    @Test
    fun `an item with an active assignment cannot be assigned again`() {
        val instrument = instrument(statusName = "AVAILABLE")
        val instruments = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(instruments.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        val assignments = Mockito.mock(PersonInstrumentRepository::class.java)
        Mockito.`when`(assignments.existsByInstrument_IdAndReturnedAtIsNull(22L)).thenReturn(true)
        val history = Mockito.mock(ItemHistoryRepository::class.java)

        assertThrows(IllegalArgumentException::class.java) {
            service(instruments, assignments, Mockito.mock(PersonRepository::class.java), history)
                .assignInstrument(8L, 22L)
        }
        Mockito.verify(assignments, Mockito.never()).save(Mockito.any(PersonInstrument::class.java))
        Mockito.verify(history, Mockito.never()).save(Mockito.any(ItemHistory::class.java))
    }

    @Test
    fun `return closes the assignment cycle and restores available status`() {
        val person = Person().apply { id = 8L; fullName = "Example Musician"; group = Group().apply { id = 3L } }
        val actor = Person().apply { id = 9L; fullName = "Administrator"; group = person.group }
        authenticateAs(actor)
        val instrument = instrument(statusName = "ASSIGNED")
        val assignment = PersonInstrument().apply {
            id = 31L
            this.person = person
            this.instrument = instrument
            assignedBy = actor
        }
        val instruments = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(instruments.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        Mockito.`when`(instruments.save(instrument)).thenReturn(instrument)
        val assignments = Mockito.mock(PersonInstrumentRepository::class.java)
        Mockito.`when`(assignments.findByInstrument_IdAndReturnedAtIsNull(22L)).thenReturn(assignment)
        Mockito.`when`(assignments.save(assignment)).thenReturn(assignment)
        val available = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        val statuses = Mockito.mock(ItemStatusRepository::class.java)
        Mockito.`when`(statuses.findByNameAndActiveTrue("AVAILABLE")).thenReturn(available)
        val history = Mockito.mock(ItemHistoryRepository::class.java)
        val service = service(instruments, assignments, Mockito.mock(PersonRepository::class.java), history, statuses)

        service.returnInstrument(8L, 22L)

        assertEquals(available, instrument.status)
        assertEquals(8L, assignment.person.id)
        org.junit.jupiter.api.Assertions.assertNotNull(assignment.returnedAt)
        val historyCaptor = ArgumentCaptor.forClass(ItemHistory::class.java)
        Mockito.verify(history).save(historyCaptor.capture())
        assertEquals(ItemHistoryAction.UNASSIGNED, historyCaptor.value.action)
        assertEquals(person, historyCaptor.value.member)
    }

    @Test
    fun `the same person can receive a second assignment cycle after return`() {
        val person = Person().apply { id = 8L; fullName = "Example Musician"; group = Group().apply { id = 3L } }
        val actor = Person().apply { id = 9L; fullName = "Administrator"; group = person.group }
        authenticateAs(actor)
        val instrument = instrument(statusName = "AVAILABLE")
        val instruments = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(instruments.findByIdForUpdate(22L))
            .thenReturn(Optional.of(instrument), Optional.of(instrument), Optional.of(instrument))
        Mockito.`when`(instruments.save(instrument)).thenReturn(instrument)
        val assignments = Mockito.mock(PersonInstrumentRepository::class.java)
        Mockito.`when`(assignments.existsByInstrument_IdAndReturnedAtIsNull(22L)).thenReturn(false, false)
        val savedAssignments = mutableListOf<PersonInstrument>()
        Mockito.`when`(assignments.findByInstrument_IdAndReturnedAtIsNull(22L))
            .thenAnswer { savedAssignments.firstOrNull { it.returnedAt == null } }
        Mockito.`when`(assignments.save(Mockito.any(PersonInstrument::class.java))).thenAnswer { invocation ->
            invocation.getArgument<PersonInstrument>(0).apply {
                if (id == null) id = (31L + savedAssignments.size)
                if (this !in savedAssignments) savedAssignments.add(this)
            }
        }
        val assigned = ItemStatus().apply { id = 2L; name = "ASSIGNED" }
        val available = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        val statuses = Mockito.mock(ItemStatusRepository::class.java)
        Mockito.`when`(statuses.findByNameAndActiveTrue("ASSIGNED")).thenReturn(assigned)
        Mockito.`when`(statuses.findByNameAndActiveTrue("AVAILABLE")).thenReturn(available)
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        val service = service(instruments, assignments, people, Mockito.mock(ItemHistoryRepository::class.java), statuses)

        val first = service.assignInstrument(8L, 22L)
        service.returnInstrument(8L, 22L)
        val second = service.assignInstrument(8L, 22L)

        assertEquals(31L, first.id)
        assertEquals(32L, second.id)
        assertEquals("ASSIGNED", instrument.status.name)
        val captor = ArgumentCaptor.forClass(PersonInstrument::class.java)
        Mockito.verify(assignments, Mockito.times(3)).save(captor.capture())
        assertEquals(2, captor.allValues.map { it.id }.distinct().size)
        org.junit.jupiter.api.Assertions.assertNotNull(captor.allValues.first().returnedAt)
        org.junit.jupiter.api.Assertions.assertNull(captor.allValues.last().returnedAt)
    }

    @Test
    fun `location changes append only a location history event`() {
        val instrument = instrument(statusName = "AVAILABLE")
        val location = Location().apply { id = 5L; name = "Storage" }
        val instruments = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(instruments.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        Mockito.`when`(instruments.save(instrument)).thenReturn(instrument)
        val locations = Mockito.mock(LocationRepository::class.java)
        Mockito.`when`(locations.findById(5L)).thenReturn(Optional.of(location))
        val history = Mockito.mock(ItemHistoryRepository::class.java)
        val service = service(instruments, Mockito.mock(PersonInstrumentRepository::class.java),
            Mockito.mock(PersonRepository::class.java), history, locations = locations)

        service.changeInstrumentLocation(22L, 5L, "Moved to storage")

        assertEquals(location, instrument.location)
        val captor = ArgumentCaptor.forClass(ItemHistory::class.java)
        Mockito.verify(history).save(captor.capture())
        assertEquals(ItemHistoryAction.LOCATION_CHANGED, captor.value.action)
        assertEquals(location, captor.value.location)
        assertEquals("Moved to storage", captor.value.note)
    }

    @Test
    fun `no-op location updates preserve an existing inactive location`() {
        val inactiveLocation = Location().apply { id = 5L; name = "Legacy storage"; active = false }
        val instrument = instrument(statusName = "AVAILABLE").apply { location = inactiveLocation }
        val instruments = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(instruments.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        val locations = Mockito.mock(LocationRepository::class.java)
        val history = Mockito.mock(ItemHistoryRepository::class.java)

        service(
            instruments,
            Mockito.mock(PersonInstrumentRepository::class.java),
            Mockito.mock(PersonRepository::class.java),
            history,
            locations = locations
        ).changeInstrumentLocation(22L, 5L)

        Mockito.verify(locations, Mockito.never()).findById(5L)
        Mockito.verify(history, Mockito.never()).save(Mockito.any(ItemHistory::class.java))
    }

    @Test
    fun `history event names match the frontend lowercase contract`() {
        val instrument = instrument(statusName = "AVAILABLE")
        val location = Location().apply { id = 5L; name = "Storage" }
        val historyEntry = ItemHistory().apply {
            id = 9L
            this.instrument = instrument
            action = ItemHistoryAction.LOCATION_CHANGED
            this.location = location
        }
        val instruments = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(instruments.findById(22L)).thenReturn(Optional.of(instrument))
        val history = Mockito.mock(ItemHistoryRepository::class.java)
        Mockito.`when`(history.findByInstrument_IdOrderByChangedAtDesc(22L)).thenReturn(listOf(historyEntry))

        val events = service(
            instruments,
            Mockito.mock(PersonInstrumentRepository::class.java),
            Mockito.mock(PersonRepository::class.java),
            history
        ).instrumentHistory(22L)

        assertEquals("location_changed", events.single().action)
    }

    @Test
    fun `status changes to available are allowed only without an active assignment`() {
        val instrument = instrument(statusName = "MAINTENANCE")
        val available = ItemStatus().apply { id = 1L; name = "AVAILABLE"; isProtected = true }
        val instruments = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(instruments.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        Mockito.`when`(instruments.save(instrument)).thenReturn(instrument)
        val assignments = Mockito.mock(PersonInstrumentRepository::class.java)
        Mockito.`when`(assignments.existsByInstrument_IdAndReturnedAtIsNull(22L)).thenReturn(false)
        val statuses = Mockito.mock(ItemStatusRepository::class.java)
        Mockito.`when`(statuses.findById(1L)).thenReturn(Optional.of(available))
        val history = Mockito.mock(ItemHistoryRepository::class.java)

        service(instruments, assignments, Mockito.mock(PersonRepository::class.java), history, statuses)
            .changeInstrumentStatus(22L, 1L, "Repaired")

        assertEquals(available, instrument.status)
        val captor = ArgumentCaptor.forClass(ItemHistory::class.java)
        Mockito.verify(history).save(captor.capture())
        assertEquals(ItemHistoryAction.STATUS_CHANGED, captor.value.action)
        assertEquals(available, captor.value.status)
        assertEquals("Repaired", captor.value.note)
    }

    @Test
    fun `available uniforms can be assigned and recorded in history`() {
        val person = Person().apply { id = 8L; fullName = "Example Musician"; group = Group().apply { id = 3L } }
        val admin = User().apply { id = 19L; email = "admin@example.test"; role = Role.ADMIN }
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(admin, null)
        val uniform = Uniform().apply {
            id = 25L
            name = "Jacket"
            serialCode = 104L
            category = com.treintaytres.inventory.models.Category().apply {
                id = 5L
                code = "UN"
                name = "Uniforms"
                type = com.treintaytres.inventory.models.ItemCategory.UNIFORM
            }
            status = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        }
        val uniforms = Mockito.mock(UniformRepository::class.java)
        Mockito.`when`(uniforms.findByIdForUpdate(25L)).thenReturn(Optional.of(uniform))
        Mockito.`when`(uniforms.save(uniform)).thenReturn(uniform)
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        val assignments = Mockito.mock(UniformAssignmentRepository::class.java)
        Mockito.`when`(assignments.existsByUniform_IdAndReturnedAtIsNull(25L)).thenReturn(false)
        Mockito.`when`(assignments.save(Mockito.any(PersonUniform::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<PersonUniform>(0).apply { id = 41L } }
        val assignment = PersonUniform().apply {
            id = 41L
            this.person = person
            this.uniform = uniform
            assignedByUser = admin
        }
        Mockito.`when`(assignments.findByUniform_IdAndReturnedAtIsNull(25L)).thenReturn(assignment)
        val assigned = ItemStatus().apply { id = 2L; name = "ASSIGNED" }
        val statuses = Mockito.mock(ItemStatusRepository::class.java)
        Mockito.`when`(statuses.findByNameAndActiveTrue("ASSIGNED")).thenReturn(assigned)
        val history = Mockito.mock(ItemHistoryRepository::class.java)
        val service = InventoryOperationsService(
            Mockito.mock(InstrumentRepository::class.java),
            uniforms,
            Mockito.mock(PersonInstrumentRepository::class.java),
            assignments,
            people,
            statuses,
            Mockito.mock(LocationRepository::class.java),
            history
        )

        val response = service.assignUniform(8L, 25L)

        assertEquals(41L, response.id)
        assertEquals(admin.id, response.assignedById)
        assertEquals(admin.email, response.assignedByName)
        assertEquals(assigned, uniform.status)
        val assignmentCaptor = ArgumentCaptor.forClass(PersonUniform::class.java)
        Mockito.verify(assignments).save(assignmentCaptor.capture())
        assertEquals(admin, assignmentCaptor.value.assignedByUser)
        assertEquals(null, assignmentCaptor.value.assignedBy)
        Mockito.`when`(statuses.findByNameAndActiveTrue("AVAILABLE"))
            .thenReturn(ItemStatus().apply { id = 1L; name = "AVAILABLE" })

        val returned = service.returnUniform(8L, 25L)

        org.junit.jupiter.api.Assertions.assertNotNull(returned.returnedAt)
        assertEquals(admin.id, returned.assignedById)
        assertEquals(admin.email, returned.assignedByName)
        assertEquals("AVAILABLE", uniform.status.name)
        val historyCaptor = ArgumentCaptor.forClass(ItemHistory::class.java)
        Mockito.verify(history, Mockito.times(2)).save(historyCaptor.capture())
        assertEquals(listOf(ItemHistoryAction.ASSIGNED, ItemHistoryAction.UNASSIGNED), historyCaptor.allValues.map { it.action })
        assertEquals(person, historyCaptor.allValues.first().member)
        assertEquals(person, historyCaptor.allValues.last().member)
    }

    private fun instrument(statusName: String) = Instrument().apply {
        id = 22L
        name = "Clarinet"
        serialCode = 103L
        category = com.treintaytres.inventory.models.Category().apply {
            id = 4L
            code = "CL"
            name = "Clarinets"
            type = com.treintaytres.inventory.models.ItemCategory.INSTRUMENT
        }
        status = ItemStatus().apply { id = 2L; name = statusName }
    }

    private fun service(
        instruments: InstrumentRepository,
        assignments: PersonInstrumentRepository,
        people: PersonRepository,
        history: ItemHistoryRepository,
        statuses: ItemStatusRepository = Mockito.mock(ItemStatusRepository::class.java),
        locations: LocationRepository = Mockito.mock(LocationRepository::class.java)
    ) = InventoryOperationsService(
        instruments,
        Mockito.mock(UniformRepository::class.java),
        assignments,
        Mockito.mock(UniformAssignmentRepository::class.java),
        people,
        statuses,
        locations,
        history
    )

    private fun authenticateAs(person: Person) {
        val user = User().apply {
            id = 19L
            email = "admin@example.test"
            this.person = person
        }
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(user, null)
    }
}
