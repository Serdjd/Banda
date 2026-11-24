package com.treintaytres.inventory.dtos

import java.time.Instant

data class CategoryDto(val code: String, val name: String)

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
