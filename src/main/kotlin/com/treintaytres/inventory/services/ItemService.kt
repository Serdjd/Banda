package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.CatalogReferenceResponse
import com.treintaytres.inventory.dtos.InstrumentCreationDto
import com.treintaytres.inventory.dtos.InventoryItemResponse
import com.treintaytres.inventory.dtos.ItemRemovedResponse
import com.treintaytres.inventory.dtos.ItemUpdateRequest
import com.treintaytres.inventory.dtos.ItemsListResponse
import com.treintaytres.inventory.dtos.ItemsOverviewResponse
import com.treintaytres.inventory.dtos.UniformCreationDto
import com.treintaytres.inventory.models.Category
import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.Item
import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.models.Location
import com.treintaytres.inventory.models.Uniform
import com.treintaytres.inventory.repositories.CategoryRepository
import com.treintaytres.inventory.repositories.ItemRepository
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.LocationRepository
import com.treintaytres.shared.models.Tag
import com.treintaytres.shared.repositories.TagRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class ItemService(
    val itemRepository: ItemRepository,
    val categoryRepository: CategoryRepository,
    val itemStatusRepository: ItemStatusRepository,
    private val locationRepository: LocationRepository? = null,
    private val tagRepository: TagRepository? = null,
    private val inventoryOperationsService: InventoryOperationsService? = null,
) {

    @Transactional(readOnly = true)
    fun listAll(): ItemsListResponse = itemRepository.getAll().map(::toOverviewResponse)

    @Transactional(readOnly = true)
    fun filterByNameOrCode(value: String): ItemsListResponse =
        itemRepository.findItemByNameOrCode(value).map(::toOverviewResponse)

    @Transactional(readOnly = true)
    fun listItems(): List<InventoryItemResponse> = itemRepository.getAll().map(::toInventoryResponse)

    @Transactional(readOnly = true)
    fun listInstruments(): List<InventoryItemResponse> =
        itemRepository.getAllInstruments().map(::toInventoryResponse)

    @Transactional(readOnly = true)
    fun listUniforms(): List<InventoryItemResponse> =
        itemRepository.getAllUniforms().map(::toInventoryResponse)

    @Transactional(readOnly = true)
    fun getItem(id: Long): InventoryItemResponse = toInventoryResponse(findItem(id))

    @Transactional(readOnly = true)
    fun getInstrument(id: Long): InventoryItemResponse = itemRepository.findById(id).orElseThrow {
        EntityNotFoundException("Instrument with id $id not found")
    }.let { item ->
        val instrument = item as? Instrument ?: throw IllegalArgumentException("Item with id $id is not an instrument")
        toInventoryResponse(instrument)
    }

    @Transactional(readOnly = true)
    fun getUniform(id: Long): InventoryItemResponse = itemRepository.findById(id).orElseThrow {
        EntityNotFoundException("Uniform with id $id not found")
    }.let { item ->
        val uniform = item as? Uniform ?: throw IllegalArgumentException("Item with id $id is not a uniform")
        toInventoryResponse(uniform)
    }

    @Transactional
    fun createInstrument(request: InstrumentCreationDto): InventoryItemResponse =
        getInstrument(addInstrument(request).id)

    @Transactional
    fun createUniform(request: UniformCreationDto): InventoryItemResponse =
        getUniform(addUniform(request).id)

    @Transactional
    fun updateItem(id: Long, request: ItemUpdateRequest): InventoryItemResponse {
        itemRepository.lockById(id) ?: throw EntityNotFoundException("Item with id $id not found")
        val item = findItem(id)
        val expectedType = when (item) {
            is Instrument -> {
                require(request.size == null) { "Uniform size cannot be supplied for an instrument" }
                val brand = request.brand ?: throw IllegalArgumentException("Instrument brand is required")
                item.brand = requiredName(brand, "Instrument brand")
                ItemCategory.INSTRUMENT
            }
            is Uniform -> {
                require(request.brand == null) { "Instrument brand cannot be supplied for a uniform" }
                val size = request.size ?: throw IllegalArgumentException("Uniform size is required")
                require(UNIFORM_SIZE_PATTERN.matches(size)) { "Uniform size is not a supported universal size" }
                item.size = size
                ItemCategory.UNIFORM
            }
            else -> throw IllegalArgumentException("Unsupported inventory item type")
        }
        item.category = categoryForUpdate(request.categoryId, expectedType, item.category)
        item.name = requiredName(request.name, "Item name")
        val currentLocationId = item.location?.id
        item.tags = resolveTags(request.tagIds, item.tags.map { it.id }.toSet()).toMutableSet()
        itemRepository.save(item)
        if (request.locationId != currentLocationId) {
            (inventoryOperationsService ?: throw IllegalStateException("Inventory operations service is unavailable"))
                .changeLocation(id, request.locationId)
        }
        return toInventoryResponse(item)
    }

    @Transactional
    fun addInstrument(instrument: InstrumentCreationDto): ItemsOverviewResponse {
        val category = activeCategory(instrument.categoryId, ItemCategory.INSTRUMENT)
        val name = requiredName(instrument.name, "Instrument name")
        val brand = requiredName(instrument.brand, "Instrument brand")
        val availableStatus = itemStatusRepository.findByNameAndActiveTrue("AVAILABLE")
            ?: throw EntityNotFoundException("Status AVAILABLE not found")

        val instrumentCreated = itemRepository.save(
            Instrument().apply {
                this.category = category
                this.name = name
                this.brand = brand
                this.serialCode = itemRepository.nextSerialCode()
                this.status = availableStatus
                this.location = resolveLocation(instrument.locationId)
                this.tags = resolveTags(instrument.tagIds).toMutableSet()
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
    fun addUniform(uniform: UniformCreationDto): ItemsOverviewResponse {
        val category = activeCategory(uniform.categoryId, ItemCategory.UNIFORM)
        require(UNIFORM_SIZE_PATTERN.matches(uniform.size)) { "Uniform size is not a supported universal size" }
        val name = requiredName(uniform.name, "Uniform name")
        val availableStatus = itemStatusRepository.findByNameAndActiveTrue("AVAILABLE")
            ?: throw EntityNotFoundException("Status AVAILABLE not found")
        val saved = itemRepository.save(Uniform().apply {
            this.category = category
            this.name = name
            size = uniform.size
            serialCode = itemRepository.nextSerialCode()
            status = availableStatus
            location = resolveLocation(uniform.locationId)
            tags = resolveTags(uniform.tagIds).toMutableSet()
        })
        return ItemsOverviewResponse(
            saved.id,
            "${category.code}-${saved.serialCode}",
            saved.name,
            category.name,
            saved.status.name,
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

    @Transactional
    fun deleteUniform(id: Long): ItemRemovedResponse {
        val item = itemRepository.findById(id).orElseThrow {
            EntityNotFoundException("Uniform with id $id not found")
        }
        val uniform = item as? Uniform ?: throw IllegalArgumentException("Item with id $id is not a uniform")
        itemRepository.delete(uniform)
        return ItemRemovedResponse(uniform.id, uniform.name)
    }

    private fun findItem(id: Long): Item = itemRepository.findById(id).orElseThrow {
        EntityNotFoundException("Item with id $id not found")
    }

    private fun toOverviewResponse(item: Item): ItemsOverviewResponse {
        val (_, assignedTo, assignedAt) = getAssignedData(item)
        return ItemsOverviewResponse(
            item.id,
            visibleCode(item),
            item.name,
            item.category.name,
            item.status.name,
            assignedTo,
            assignedAt,
        )
    }

    private fun toInventoryResponse(item: Item): InventoryItemResponse {
        val (assignedToId, assignedTo, assignedAt) = getAssignedData(item)
        val tags = item.tags.map { CatalogReferenceResponse(it.id, it.name) }.sortedBy { it.name }
        return InventoryItemResponse(
            id = item.id,
            code = visibleCode(item),
            name = item.name,
            itemType = when (item) {
                is Instrument -> "instrument"
                is Uniform -> "costume"
                else -> throw IllegalArgumentException("Unsupported inventory item type")
            },
            categoryId = item.category.id,
            category = item.category.name,
            statusId = item.status.id,
            status = item.status.name,
            locationId = item.location?.id,
            location = item.location?.name,
            brand = (item as? Instrument)?.brand,
            size = (item as? Uniform)?.size,
            tags = tags,
            assignedToId = assignedToId,
            assignedTo = assignedTo,
            assignedAt = assignedAt
        )
    }

    private fun activeCategory(id: Long, expectedType: ItemCategory) = categoryRepository.findById(id).orElseThrow {
        EntityNotFoundException("Category with id $id not found")
    }.also {
        require(it.active) { "Inactive categories cannot be assigned to new inventory items" }
        require(it.type == expectedType) { "Category $id must have type $expectedType" }
    }

    private fun categoryForUpdate(id: Long, expectedType: ItemCategory, current: Category): Category =
        categoryRepository.findById(id).orElseThrow { EntityNotFoundException("Category with id $id not found") }
            .also {
                require(it.type == expectedType) { "Category $id must have type $expectedType" }
                require(it.active || it.id == current.id) {
                    "Inactive categories cannot be assigned to new inventory items"
                }
            }

    private fun resolveLocation(id: Long?): Location? {
        if (id == null) return null
        val repository = locationRepository ?: throw IllegalStateException("Location repository is unavailable")
        return repository.findById(id).orElseThrow { EntityNotFoundException("Location with id $id not found") }
            .also { require(it.active) { "Inactive locations cannot be assigned to new inventory items" } }
    }

    private fun resolveTags(ids: Set<Long>, preservedInactiveIds: Set<Long> = emptySet()): List<Tag> {
        if (ids.isEmpty()) return emptyList()
        val repository = tagRepository ?: throw IllegalStateException("Tag repository is unavailable")
        val tags = repository.findAllById(ids).toList()
        require(tags.size == ids.size && tags.all { it.active || it.id in preservedInactiveIds }) {
            "All selected tags must exist and be active"
        }
        return tags
    }

    private fun requiredName(value: String, label: String): String {
        require(value.isNotBlank()) { "$label must not be blank" }
        return value.trim()
    }

    private fun getAssignedData(item: Item): Triple<Long?, String?, Instant?> =
        item.assignments.firstOrNull { it.returnedAt == null }
            ?.let { Triple(it.person.id, it.person.fullName, it.assignedAt) } ?: Triple(null, null, null)

    private fun visibleCode(item: Item): String = "${item.category.code}-${item.serialCode}"

    companion object {
        private val UNIFORM_SIZE_PATTERN = Regex("^(?:XXS|XS|S|M|L|XL|[2-9]XL)$")
    }
}
