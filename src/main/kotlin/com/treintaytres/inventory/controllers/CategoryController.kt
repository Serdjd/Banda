package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.CategoryCreateRequest
import com.treintaytres.inventory.dtos.CategoryListResponse
import com.treintaytres.inventory.dtos.CategoryRemovedResponse
import com.treintaytres.inventory.dtos.CategoryResponse
import com.treintaytres.inventory.dtos.CategoryUpdateRequest
import com.treintaytres.inventory.services.CategoryService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class CategoryController(private val categoryService: CategoryService) {
    @GetMapping("/categories")
    fun categories(): CategoryListResponse = categoryService.listCategories()

    @GetMapping("/admin/categories")
    @PreAuthorize("hasRole('ADMIN')")
    fun allCategories(): CategoryListResponse = categoryService.listCategories(includeInactive = true)

    @PostMapping("/categories")
    @PreAuthorize("hasRole('ADMIN')")
    fun createCategory(@RequestBody request: CategoryCreateRequest): ResponseEntity<CategoryResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(categoryService.createCategory(request))

    @PutMapping("/categories/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun updateCategory(
        @PathVariable id: Long,
        @RequestBody request: CategoryUpdateRequest
    ): CategoryResponse = categoryService.updateCategory(id, request)

    @DeleteMapping("/categories/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun deactivateCategory(@PathVariable id: Long): CategoryRemovedResponse = categoryService.deleteCategory(id)
}
