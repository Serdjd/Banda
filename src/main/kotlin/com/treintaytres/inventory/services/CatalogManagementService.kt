package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.CatalogEntryRequest
import com.treintaytres.inventory.dtos.CatalogEntryResponse
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.models.Location
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.LocationRepository
import com.treintaytres.shared.models.CatalogEntry
import com.treintaytres.shared.models.Tag
import com.treintaytres.shared.repositories.TagRepository
import com.treintaytres.user.models.PlayedInstrumentType
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class CatalogManagementService(
    private val locationRepository: LocationRepository,
    private val itemStatusRepository: ItemStatusRepository,
    private val tagRepository: TagRepository,
    private val playedInstrumentTypeRepository: PlayedInstrumentTypeRepository
) {
    @Transactional(readOnly = true)
    fun listLocations(includeInactive: Boolean = false) = list(locationRepository, includeInactive)

    @Transactional
    fun createLocation(request: CatalogEntryRequest) = create(locationRepository, request, ::Location)

    @Transactional
    fun updateLocation(id: Long, request: CatalogEntryRequest) = update(locationRepository, "location", id, request)

    @Transactional
    fun deactivateLocation(id: Long) = deactivate(locationRepository, "location", id)

    @Transactional(readOnly = true)
    fun listStatuses(includeInactive: Boolean = false) = list(
        itemStatusRepository, includeInactive, protected = { it.isProtected }
    )

    @Transactional
    fun createStatus(request: CatalogEntryRequest) = create(
        itemStatusRepository, request, ::ItemStatus, protected = { it.isProtected }
    )

    @Transactional
    fun updateStatus(id: Long, request: CatalogEntryRequest) = update(
        itemStatusRepository, "status", id, request, protected = { it.isProtected }
    )

    @Transactional
    fun deactivateStatus(id: Long) = deactivate(
        itemStatusRepository, "status", id, protected = { it.isProtected }
    )

    @Transactional(readOnly = true)
    fun listTags(includeInactive: Boolean = false) = list(tagRepository, includeInactive)

    @Transactional
    fun createTag(request: CatalogEntryRequest) = create(tagRepository, request, ::Tag)

    @Transactional
    fun updateTag(id: Long, request: CatalogEntryRequest) = update(tagRepository, "tag", id, request)

    @Transactional
    fun deactivateTag(id: Long) = deactivate(tagRepository, "tag", id)

    @Transactional(readOnly = true)
    fun listPlayedInstrumentTypes(includeInactive: Boolean = false) = list(
        playedInstrumentTypeRepository, includeInactive
    )

    @Transactional
    fun createPlayedInstrumentType(request: CatalogEntryRequest) = create(
        playedInstrumentTypeRepository, request, ::PlayedInstrumentType
    )

    @Transactional
    fun updatePlayedInstrumentType(id: Long, request: CatalogEntryRequest) = update(
        playedInstrumentTypeRepository, "played instrument type", id, request
    )

    @Transactional
    fun deactivatePlayedInstrumentType(id: Long) = deactivate(
        playedInstrumentTypeRepository, "played instrument type", id
    )

    @Transactional(readOnly = true)
    fun listAll(catalog: String): List<CatalogEntryResponse> = when (catalog.lowercase()) {
        "locations" -> listLocations(includeInactive = true)
        "statuses" -> listStatuses(includeInactive = true)
        "tags" -> listTags(includeInactive = true)
        "played-instrument-types" -> listPlayedInstrumentTypes(includeInactive = true)
        else -> throw EntityNotFoundException("Catalog '$catalog' not found")
    }

    private fun <T : CatalogEntry> list(
        repository: JpaRepository<T, Long>,
        includeInactive: Boolean,
        protected: (T) -> Boolean = { false }
    ): List<CatalogEntryResponse> = repository.findAll()
        .asSequence()
        .filter { includeInactive || it.active }
        .map { CatalogEntryResponse(it.id, it.name, it.active, protected(it)) }
        .toList()

    private fun <T : CatalogEntry> create(
        repository: JpaRepository<T, Long>,
        request: CatalogEntryRequest,
        factory: () -> T,
        protected: (T) -> Boolean = { false }
    ): CatalogEntryResponse {
        val normalizedName = requireName(request.name)
        val entity = factory()
        entity.name = normalizedName
        entity.active = request.active ?: true
        val saved = repository.save(entity)
        return CatalogEntryResponse(saved.id, saved.name, saved.active, protected(saved))
    }

    private fun <T : CatalogEntry> update(
        repository: JpaRepository<T, Long>,
        entityName: String,
        id: Long,
        request: CatalogEntryRequest,
        protected: (T) -> Boolean = { false }
    ): CatalogEntryResponse {
        val entity = repository.findById(id).orElseThrow {
            EntityNotFoundException("${entityName.replaceFirstChar(Char::uppercase)} with id $id not found")
        }
        val newName = requireName(request.name)
        if (protected(entity) && (newName != entity.name || request.active == false)) {
            throw IllegalArgumentException("Protected ${entityName} entries cannot be renamed or deactivated")
        }
        entity.name = newName
        request.active?.let { entity.active = it }
        val saved = repository.save(entity)
        return CatalogEntryResponse(saved.id, saved.name, saved.active, protected(saved))
    }

    private fun <T : CatalogEntry> deactivate(
        repository: JpaRepository<T, Long>,
        entityName: String,
        id: Long,
        protected: (T) -> Boolean = { false }
    ): CatalogEntryResponse {
        val entity = repository.findById(id).orElseThrow {
            EntityNotFoundException("${entityName.replaceFirstChar(Char::uppercase)} with id $id not found")
        }
        if (protected(entity)) throw IllegalArgumentException("Protected ${entityName} entries cannot be deactivated")
        entity.active = false
        val saved = repository.save(entity)
        return CatalogEntryResponse(saved.id, saved.name, saved.active, protected(saved))
    }

    private fun requireName(name: String): String {
        require(name.isNotBlank()) { "Catalog name must not be blank" }
        return name.trim()
    }
}
