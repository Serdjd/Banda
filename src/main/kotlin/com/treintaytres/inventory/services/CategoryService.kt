package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.CategoryDto
import com.treintaytres.inventory.dtos.CategoryListResponse
import com.treintaytres.inventory.dtos.CategoryRemovedResponse
import com.treintaytres.inventory.dtos.CategoryResponse
import com.treintaytres.inventory.models.Category
import com.treintaytres.inventory.repositories.CategoryRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service

@Service
class CategoryService (
    val categoryRepository: CategoryRepository
) {

    fun listCategories(): CategoryListResponse {
        val categories = categoryRepository.findAll().map {
            CategoryResponse(
                it.id,
                it.code,
                it.name
            )
        }

        return categories
    }

    fun createCategory(categoryDto: CategoryDto): CategoryResponse {
        val category =  categoryRepository.save(
            Category().apply {
                code = categoryDto.code
                name = categoryDto.name
            }
        )
        return CategoryResponse(
            category.id,
            category.code,
            category.name
        )
    }

    fun updateCategory(id: Long ,categoryDto: CategoryDto): CategoryResponse {
        var category = categoryRepository.findById(id).orElseThrow {
            EntityNotFoundException("Category with id $id not found")
        }

        if (category.code != categoryDto.code && categoryRepository.existsCategoryByCode(categoryDto.code))
            throw IllegalArgumentException("${category.name} already exists")

        category.code = categoryDto.code
        category.name = categoryDto.name

        category = categoryRepository.save(category)

        return CategoryResponse(
            category.id,
            category.code,
            category.name
        )
    }

    fun deleteCategory(id: Long) : CategoryRemovedResponse {
        val removedCategory =
            categoryRepository.removeById(id) ?: throw EntityNotFoundException("Category with id $id not found")

        return CategoryRemovedResponse(
            removedCategory.id,
            removedCategory.name
        )
    }
}