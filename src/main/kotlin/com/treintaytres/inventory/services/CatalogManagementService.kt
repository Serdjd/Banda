package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.CatalogEntryRequest
import com.treintaytres.inventory.dtos.CatalogEntryResponse
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.models.Location
import com.treintaytres.shared.models.Tag
import com.treintaytres.shared.repositories.TagRepository
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.LocationRepository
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
    fun listLocations(includeInactive: Boolean = false) = list(
        locationRepository, "location", { it.id }, { it.name }, { it.active }, includeInactive
    )

    @Transactional
    fun createLocation(request: CatalogEntryRequest) = create(
        locationRepository, "location", request, ::Location,
        { it.id }, { it.name }, { it.active },
        { entity, name -> entity.name = name }, { entity, active -> entity.active = active }
    )

    @Transactional
    fun updateLocation(id: Long, request: CatalogEntryRequest) = update(
        locationRepository, "location", id, request, { it.id }, { it.name }, { it.active },
        { entity, name -> entity.name = name }, { entity, active -> entity.active = active }, { false }
    )

    @Transactional
    fun deactivateLocation(id: Long) = deactivate(
        locationRepository, "location", id, { it.id }, { it.name }, { it.active },
        { entity, active -> entity.active = active }, { false }
    )

    @Transactional(readOnly = true)
    fun listStatuses(includeInactive: Boolean = false) = list(
        itemStatusRepository, "status", { it.id }, { it.name }, { it.active }, includeInactive, { it.isProtected }
    )

    @Transactional
    fun createStatus(request: CatalogEntryRequest) = create(
        itemStatusRepository, "status", request, ::ItemStatus,
        { it.id }, { it.name }, { it.active },
        { entity, name -> entity.name = name }, { entity, active -> entity.active = active }, { it.isProtected }
    )

    @Transactional
    fun updateStatus(id: Long, request: CatalogEntryRequest) = update(
        itemStatusRepository, "status", id, request, { it.id }, { it.name }, { it.active },
        { entity, name -> entity.name = name }, { entity, active -> entity.active = active }, { it.isProtected }
    )

    @Transactional
    fun deactivateStatus(id: Long) = deactivate(
        itemStatusRepository, "status", id, { it.id }, { it.name }, { it.active },
        { entity, active -> entity.active = active }, { it.isProtected }
    )

    @Transactional(readOnly = true)
    fun listTags(includeInactive: Boolean = false) = list(
        tagRepository, "tag", { it.id }, { it.name }, { it.active }, includeInactive
    )

    @Transactional
    fun createTag(request: CatalogEntryRequest) = create(
        tagRepository, "tag", request, ::Tag,
        { it.id }, { it.name }, { it.active },
        { entity, name -> entity.name = name }, { entity, active -> entity.active = active }
    )

    @Transactional
    fun updateTag(id: Long, request: CatalogEntryRequest) = update(
        tagRepository, "tag", id, request, { it.id }, { it.name }, { it.active },
        { entity, name -> entity.name = name }, { entity, active -> entity.active = active }, { false }
    )

    @Transactional
    fun deactivateTag(id: Long) = deactivate(
        tagRepository, "tag", id, { it.id }, { it.name }, { it.active },
        { entity, active -> entity.active = active }, { false }
    )

    @Transactional(readOnly = true)
    fun listPlayedInstrumentTypes(includeInactive: Boolean = false) = list(
        playedInstrumentTypeRepository, "played instrument type", { it.id }, { it.name }, { it.active }, includeInactive
    )

    @Transactional
    fun createPlayedInstrumentType(request: CatalogEntryRequest) = create(
        playedInstrumentTypeRepository, "played instrument type", request, ::PlayedInstrumentType,
        { it.id }, { it.name }, { it.active },
        { entity, name -> entity.name = name }, { entity, active -> entity.active = active }
    )

    @Transactional
    fun updatePlayedInstrumentType(id: Long, request: CatalogEntryRequest) = update(
        playedInstrumentTypeRepository, "played instrument type", id, request,
        { it.id }, { it.name }, { it.active },
        { entity, name -> entity.name = name }, { entity, active -> entity.active = active }, { false }
    )

    @Transactional
    fun deactivatePlayedInstrumentType(id: Long) = deactivate(
        playedInstrumentTypeRepository, "played instrument type", id,
        { it.id }, { it.name }, { it.active }, { entity, active -> entity.active = active }, { false }
    )

    @Transactional(readOnly = true)
    fun listAll(catalog: String): List<CatalogEntryResponse> = when (catalog.lowercase()) {
        "locations" -> listLocations(includeInactive = true)
        "statuses" -> listStatuses(includeInactive = true)
        "tags" -> listTags(includeInactive = true)
        "played-instrument-types" -> listPlayedInstrumentTypes(includeInactive = true)
        else -> throw EntityNotFoundException("Catalog '$catalog' not found")
    }

    private fun <T : Any> list(
        repository: JpaRepository<T, Long>,
        entityName: String,
        id: (T) -> Long,
        name: (T) -> String,
        active: (T) -> Boolean,
        includeInactive: Boolean,
        protected: (T) -> Boolean = { false }
    ): List<CatalogEntryResponse> = repository.findAll()
        .asSequence()
        .filter { includeInactive || active(it) }
        .map { CatalogEntryResponse(id(it), name(it), active(it), protected(it)) }
        .toList()

    private fun <T : Any> create(
        repository: JpaRepository<T, Long>,
        entityName: String,
        request: CatalogEntryRequest,
        factory: () -> T,
        id: (T) -> Long,
        name: (T) -> String,
        active: (T) -> Boolean,
        setName: (T, String) -> Unit,
        setActive: (T, Boolean) -> Unit,
        protected: (T) -> Boolean = { false }
    ): CatalogEntryResponse {
        val normalizedName = requireName(request.name)
        val entity = factory()
        setName(entity, normalizedName)
        setActive(entity, request.active ?: true)
        val saved = repository.save(entity)
        return CatalogEntryResponse(id(saved), name(saved), active(saved), protected(saved))
    }

    private fun <T : Any> update(
        repository: JpaRepository<T, Long>,
        entityName: String,
        id: Long,
        request: CatalogEntryRequest,
        getId: (T) -> Long,
        getName: (T) -> String,
        getActive: (T) -> Boolean,
        setName: (T, String) -> Unit,
        setActive: (T, Boolean) -> Unit,
        protected: (T) -> Boolean = { false }
    ): CatalogEntryResponse {
        val entity = repository.findById(id).orElseThrow {
            EntityNotFoundException("${entityName.replaceFirstChar(Char::uppercase)} with id $id not found")
        }
        val newName = requireName(request.name)
        if (protected(entity) && (newName != getName(entity) || request.active == false)) {
            throw IllegalArgumentException("Protected ${entityName} entries cannot be renamed or deactivated")
        }
        setName(entity, newName)
        request.active?.let { setActive(entity, it) }
        val saved = repository.save(entity)
        return CatalogEntryResponse(getId(saved), getName(saved), getActive(saved), protected(saved))
    }

    private fun <T : Any> deactivate(
        repository: JpaRepository<T, Long>,
        entityName: String,
        id: Long,
        getId: (T) -> Long,
        getName: (T) -> String,
        getActive: (T) -> Boolean,
        setActive: (T, Boolean) -> Unit,
        protected: (T) -> Boolean = { false }
    ): CatalogEntryResponse {
        val entity = repository.findById(id).orElseThrow {
            EntityNotFoundException("${entityName.replaceFirstChar(Char::uppercase)} with id $id not found")
        }
        if (protected(entity)) throw IllegalArgumentException("Protected ${entityName} entries cannot be deactivated")
        setActive(entity, false)
        val saved = repository.save(entity)
        return CatalogEntryResponse(getId(saved), getName(saved), getActive(saved), protected(saved))
    }

    private fun requireName(name: String): String {
        require(name.isNotBlank()) { "Catalog name must not be blank" }
        return name.trim()
    }
}
