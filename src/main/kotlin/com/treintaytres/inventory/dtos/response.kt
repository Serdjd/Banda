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
