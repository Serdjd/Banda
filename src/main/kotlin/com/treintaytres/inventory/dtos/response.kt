package com.treintaytres.inventory.dtos

import com.treintaytres.inventory.models.ItemCategory
import java.time.Instant

data class CategoryResponse(
    val id: Long,
    val code: String,
    val name: String,
    val type: ItemCategory,
    val active: Boolean
)

data class CategoryRemovedResponse(
    val id: Long,
    val name: String
)

typealias CategoryListResponse = List<CategoryResponse>

data class ItemsOverviewResponse(
    val id: Long,
    val code: String,
    val name: String,
    val category: String,
    val status: String,
    val assignedTo: String?,
    val assignedAt: Instant?,
)

data class CatalogReferenceResponse(val id: Long, val name: String)

data class PersonResponseDto(
    val id: Long,
    val fullName: String,
    val phone: String?,
    val photoPath: String?,
    val federated: Boolean,
    val groupId: Long,
    val groupName: String,
    val tags: List<CatalogReferenceResponse>,
    val playedInstrumentTypes: List<CatalogReferenceResponse>
)

data class InventoryItemResponse(
    val id: Long,
    val code: String,
    val name: String,
    val itemType: String,
    val categoryId: Long,
    val category: String,
    val statusId: Long,
    val status: String,
    val locationId: Long?,
    val location: String?,
    val brand: String?,
    val size: String?,
    val tags: List<CatalogReferenceResponse>,
    val assignedToId: Long? = null,
    val assignedTo: String?,
    val assignedAt: Instant?
)

data class AssignmentResponse(
    val id: Long,
    val personId: Long,
    val personName: String,
    val itemId: Long,
    val itemCode: String,
    val assignedAt: Instant,
    val returnedAt: Instant?,
    val assignedById: Long,
    val assignedByName: String
)

data class ItemHistoryResponse(
    val id: Long,
    val changedAt: Instant,
    val action: String,
    val memberId: Long?,
    val memberName: String?,
    val locationId: Long?,
    val location: String?,
    val statusId: Long?,
    val status: String?,
    val note: String?
)

typealias ItemsListResponse = List<ItemsOverviewResponse>

data class ItemRemovedResponse(
    val id: Long,
    val name: String
)

data class PersonOverviewResponse(
    val id: Long,
    val fullName: String,
    val instrument: String,
    val suit: String,
    val itemsAssigned: Int
)

typealias PeopleListResponse = List<PersonOverviewResponse>
