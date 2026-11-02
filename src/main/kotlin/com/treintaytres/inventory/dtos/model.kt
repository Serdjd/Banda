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
)

data class UniformCreationDto(
    val categoryId: Long,
    val name: String,
    val size: String,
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
