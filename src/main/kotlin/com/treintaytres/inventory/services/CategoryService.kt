package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.CategoryCreateRequest
import com.treintaytres.inventory.dtos.CategoryListResponse
import com.treintaytres.inventory.dtos.CategoryRemovedResponse
import com.treintaytres.inventory.dtos.CategoryResponse
import com.treintaytres.inventory.dtos.CategoryUpdateRequest
import com.treintaytres.inventory.models.Category
import com.treintaytres.inventory.repositories.CategoryRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service

@Service
class CategoryService (
    val categoryRepository: CategoryRepository
) {

    fun listCategories(includeInactive: Boolean = false): CategoryListResponse = categoryRepository.findAll()
        .asSequence()
        .filter { includeInactive || it.active }
        .map(::toResponse)
        .toList()

    fun createCategory(request: CategoryCreateRequest): CategoryResponse {
        val code = requireValue(request.code, "Category code")
        val name = requireValue(request.name, "Category name")
        require(!categoryRepository.existsCategoryByCode(code)) { "Category code already exists" }

        val category = categoryRepository.save(Category().apply {
            this.code = code
            this.name = name
            type = request.type
        })
        return toResponse(category)
    }

    fun updateCategory(id: Long, request: CategoryUpdateRequest): CategoryResponse {
        val category = categoryRepository.findById(id).orElseThrow {
            EntityNotFoundException("Category with id $id not found")
        }

        val code = requireValue(request.code, "Category code")
        val name = requireValue(request.name, "Category name")
        if (category.code != code && categoryRepository.existsCategoryByCode(code)) {
            throw IllegalArgumentException("Category code already exists")
        }

        category.code = code
        category.name = name
        request.active?.let { category.active = it }
        return toResponse(categoryRepository.save(category))
    }

    fun deleteCategory(id: Long) : CategoryRemovedResponse {
        val category = categoryRepository.findById(id).orElseThrow {
            EntityNotFoundException("Category with id $id not found")
        }
        category.active = false
        val deactivated = categoryRepository.save(category)
        return CategoryRemovedResponse(deactivated.id, deactivated.name)
    }

    private fun toResponse(category: Category) = CategoryResponse(
        category.id,
        category.code,
        category.name,
        category.type,
        category.active
    )

    private fun requireValue(value: String, label: String): String {
        require(value.isNotBlank()) { "$label must not be blank" }
        return value.trim()
    }
}
