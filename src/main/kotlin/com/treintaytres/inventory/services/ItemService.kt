package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.InstrumentCreationDto
import com.treintaytres.inventory.dtos.ItemRemovedResponse
import com.treintaytres.inventory.dtos.ItemsListResponse
import com.treintaytres.inventory.dtos.ItemsOverviewResponse
import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.Item
import com.treintaytres.inventory.models.Uniform
import com.treintaytres.inventory.repositories.CategoryRepository
import com.treintaytres.inventory.repositories.ItemRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import java.time.Instant

@Service
class ItemService (
    val itemRepository : ItemRepository,
    val categoryRepository : CategoryRepository,
) {

    fun listAll(): ItemsListResponse {
        return itemRepository.getAll().map {
            val (assignedTo, assignedAt) = getAssignedData(it)
            ItemsOverviewResponse(
                it.id,
                it.category.code,
                it.name,
                it.category.name,
                it.status.name,
                assignedTo,
                assignedAt,
            )
        }
    }

    fun filterByNameOrCode(value: String): ItemsListResponse {
        return itemRepository.findItemByNameOrCode(value).map {
            val (assignedTo, assignedAt) = getAssignedData(it)
            ItemsOverviewResponse(
                it.id,
                it.category.code,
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

        val instrumentCreated = itemRepository.save(
            Instrument().apply {
                this.category = category
                this.name = instrument.name
                this.brand = instrument.brand
            }
        )

        return ItemsOverviewResponse(
            instrumentCreated.id,
            "${category.code}-${instrumentCreated.serialCode}",
            instrumentCreated.name,
            "INSTRUMENT",
            instrumentCreated.status.name,
            null,
            null
        )

    }

    fun deleteInstrument(id: Long): ItemRemovedResponse {
        val instrumentRemoved = itemRepository.removeById(id)
            ?: throw EntityNotFoundException("Instrument with id $id not found")

        return ItemRemovedResponse(
            instrumentRemoved.id,
            instrumentRemoved.name,
        )
    }

    private fun getAssignedData(item: Item): Pair<String?, Instant?> {
        return when (item) {
            is Instrument -> {
                item.personInstruments.first {
                    it.returnedAt == null
                }.let {
                    return Pair(it.person.fullName, it.assignedAt)
                }
            }
            is Uniform -> {
                item.personUniforms.first {
                    it.returnedAt == null
                }.let {
                    return Pair(it.person.fullName, it.assignedAt)
                }
            }
            else -> Pair(null, null)
        }
    }

}