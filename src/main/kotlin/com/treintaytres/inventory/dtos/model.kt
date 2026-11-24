package com.treintaytres.inventory.dtos

import com.fasterxml.jackson.annotation.JsonAnySetter
import com.fasterxml.jackson.databind.JsonNode
import com.treintaytres.inventory.models.ItemCategory
import java.time.Instant

data class CategoryCreateRequest(val code: String, val name: String, val type: ItemCategory)

data class CategoryUpdateRequest(val code: String, val name: String, val active: Boolean? = null) {
    @JsonAnySetter
    fun rejectUnsupportedProperty(name: String, value: JsonNode?) {
        throw IllegalArgumentException("Unsupported category update property '$name'")
    }
}

data class CatalogEntryRequest(val name: String, val active: Boolean? = null)

data class CatalogEntryResponse(
    val id: Long,
    val name: String,
    val active: Boolean,
    val protected: Boolean = false
)

data class GroupRequest(val name: String, val active: Boolean? = null)

data class GroupResponse(
    val id: Long,
    val name: String,
    val active: Boolean,
    val leaderPersonId: Long? = null,
    val leaderName: String? = null
)

data class GroupLeaderRequest(val personId: Long)

data class PersonUpsertRequest(
    val fullName: String,
    val groupId: Long,
    val phone: String? = null,
    val federated: Boolean = false,
    val tagIds: Set<Long> = emptySet(),
    val playedInstrumentTypeIds: Set<Long> = emptySet()
)

data class InstrumentUpdateRequest(
    val name: String,
    val brand: String,
    val categoryId: Long,
    val locationId: Long? = null,
    val tagIds: Set<Long> = emptySet()
)

data class UniformUpdateRequest(
    val name: String,
    val size: String,
    val categoryId: Long,
    val locationId: Long? = null,
    val tagIds: Set<Long> = emptySet()
)

data class ItemUpdateRequest(
    val name: String,
    val categoryId: Long,
    val locationId: Long? = null,
    val tagIds: Set<Long> = emptySet(),
    val brand: String? = null,
    val size: String? = null
)

data class PersonItemAssignmentRequest(val personId: Long, val itemId: Long)

data class LocationChangeRequest(val locationId: Long?, val note: String? = null)

data class StatusChangeRequest(val statusId: Long, val note: String? = null)

data class ItemDto(
    val id: Long,
    val code: String,
    val name: String,
    val category: String,
    val assignedTo: String,
    val assignedAt: Instant,
    val status: String
)

typealias ItemListDto = List<ItemDto>

data class InstrumentCreationDto(
    val categoryId: Long,
    val name: String,
    val brand: String,
    val locationId: Long? = null,
    val tagIds: Set<Long> = emptySet()
)

data class UniformCreationDto(
    val categoryId: Long,
    val name: String,
    val size: String,
    val locationId: Long? = null,
    val tagIds: Set<Long> = emptySet()
)

data class PersonDto(
    val id: Long,
    val fullName: String,
    val items: List<ItemDto>,
)

data class PersonOverviewDto(
    val id: Long,
    val fullName: String,
    val instrument: String,
    val suit: String,
    val itemsAssigned: Int
)

typealias PeopleListDto = List<PersonOverviewDto>

data class PersonToAddDto(
    val fullName: String,
    val phone: String,
    val federated: Boolean,
)
