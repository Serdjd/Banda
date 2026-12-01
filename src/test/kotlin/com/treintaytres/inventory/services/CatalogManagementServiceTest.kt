package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.CatalogEntryRequest
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.LocationRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.shared.repositories.TagRepository
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.util.Optional

class CatalogManagementServiceTest {
    @Test
    fun `protected statuses cannot be renamed or deactivated`() {
        val status = ItemStatus().apply {
            id = 1L
            name = "AVAILABLE"
            isProtected = true
        }
        val statuses = Mockito.mock(ItemStatusRepository::class.java)
        Mockito.`when`(statuses.findById(1L)).thenReturn(Optional.of(status))
        val service = service(statuses)

        assertThrows(IllegalArgumentException::class.java) {
            service.updateStatus(1L, CatalogEntryRequest("IN_STOCK"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            service.deactivateStatus(1L)
        }
        Mockito.verify(statuses, Mockito.never()).save(status)
    }

    private fun service(statuses: ItemStatusRepository) = CatalogManagementService(
        Mockito.mock(LocationRepository::class.java),
        statuses,
        Mockito.mock(TagRepository::class.java),
        Mockito.mock(PlayedInstrumentTypeRepository::class.java),
        Mockito.mock(PersonRepository::class.java)
    )
}
