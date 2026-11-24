package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.InstrumentCreationDto
import com.treintaytres.inventory.dtos.ItemRemovedResponse
import com.treintaytres.inventory.dtos.ItemsListResponse
import com.treintaytres.inventory.dtos.ItemsOverviewResponse
import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.Item
import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.models.Uniform
import com.treintaytres.inventory.repositories.CategoryRepository
import com.treintaytres.inventory.repositories.ItemRepository
import com.treintaytres.inventory.repositories.ItemStatusRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class ItemService (
    val itemRepository : ItemRepository,
    val categoryRepository : CategoryRepository,
    val itemStatusRepository: ItemStatusRepository,
) {

    @Transactional(readOnly = true)
    fun listAll(): ItemsListResponse {
        return itemRepository.getAll().map {
            val (assignedTo, assignedAt) = getAssignedData(it)
            ItemsOverviewResponse(
                it.id,
                visibleCode(it),
                it.name,
                it.category.name,
                it.status.name,
                assignedTo,
                assignedAt,
            )
        }
    }

    @Transactional(readOnly = true)
    fun filterByNameOrCode(value: String): ItemsListResponse {
        return itemRepository.findItemByNameOrCode(value).map {
            val (assignedTo, assignedAt) = getAssignedData(it)
            ItemsOverviewResponse(
                it.id,
                visibleCode(it),
                it.name,
                it.category.name,
                it.status.name,
                assignedTo,
                assignedAt,
            )
        }
    }

    fun addInstrument(instrument: InstrumentCreationDto): ItemsOverviewResponse {

        val category = categoryRepository.findById(instrument.categoryId).orElseThrow {
            EntityNotFoundException("Category with id ${instrument.categoryId} not found")
        }
        require(category.active) { "Inactive categories cannot be assigned to new inventory items" }
        if (category.type != ItemCategory.INSTRUMENT) {
            throw IllegalArgumentException("Instrument category ${category.id} must have type INSTRUMENT")
        }
        val availableStatus = itemStatusRepository.findByNameAndActiveTrue("AVAILABLE")
            ?: throw EntityNotFoundException("Status AVAILABLE not found")

        val instrumentCreated = itemRepository.save(
            Instrument().apply {
                this.category = category
                this.name = instrument.name
                this.brand = instrument.brand
                this.serialCode = itemRepository.nextSerialCode()
                this.status = availableStatus
            }
        )

        return ItemsOverviewResponse(
            instrumentCreated.id,
            "${category.code}-${instrumentCreated.serialCode}",
            instrumentCreated.name,
            category.name,
            instrumentCreated.status.name,
            null,
            null
        )

    }

    @Transactional
    fun deleteInstrument(id: Long): ItemRemovedResponse {
        val item = itemRepository.findById(id).orElseThrow {
            EntityNotFoundException("Instrument with id $id not found")
        }
        val instrumentRemoved = item as? Instrument
            ?: throw IllegalArgumentException("Item with id $id is not an instrument")
        itemRepository.delete(instrumentRemoved)

        return ItemRemovedResponse(
            instrumentRemoved.id,
            instrumentRemoved.name,
        )
    }

    private fun getAssignedData(item: Item): Pair<String?, Instant?> {
        return when (item) {
            is Instrument -> {
                item.personInstruments.firstOrNull {
                    it.returnedAt == null
                }?.let { it.person.fullName to it.assignedAt } ?: (null to null)
            }
            is Uniform -> {
                item.personUniforms.firstOrNull {
                    it.returnedAt == null
                }?.let { it.person.fullName to it.assignedAt } ?: (null to null)
            }
            else -> Pair(null, null)
        }
    }

    private fun visibleCode(item: Item): String = "${item.category.code}-${item.serialCode}"

}
