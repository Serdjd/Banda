package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.CatalogEntryRequest
import com.treintaytres.inventory.dtos.CatalogEntryResponse
import com.treintaytres.inventory.services.CatalogManagementService
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class CatalogController(private val catalogService: CatalogManagementService) {
    @GetMapping("/locations")
    fun locations(): List<CatalogEntryResponse> = catalogService.listLocations()

    @PostMapping("/locations")
    @PreAuthorize("hasRole('ADMIN')")
    fun createLocation(@RequestBody request: CatalogEntryRequest): ResponseEntity<CatalogEntryResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createLocation(request))

    @PutMapping("/locations/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun updateLocation(
        @PathVariable id: Long,
        @RequestBody request: CatalogEntryRequest
    ): CatalogEntryResponse = catalogService.updateLocation(id, request)

    @DeleteMapping("/locations/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun deactivateLocation(@PathVariable id: Long): CatalogEntryResponse = catalogService.deactivateLocation(id)

    @GetMapping("/statuses")
    fun statuses(): List<CatalogEntryResponse> = catalogService.listStatuses()

    @PostMapping("/statuses")
    @PreAuthorize("hasRole('ADMIN')")
    fun createStatus(@RequestBody request: CatalogEntryRequest): ResponseEntity<CatalogEntryResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createStatus(request))

    @PutMapping("/statuses/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun updateStatus(
        @PathVariable id: Long,
        @RequestBody request: CatalogEntryRequest
    ): CatalogEntryResponse = catalogService.updateStatus(id, request)

    @DeleteMapping("/statuses/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun deactivateStatus(@PathVariable id: Long): CatalogEntryResponse = catalogService.deactivateStatus(id)

    @GetMapping("/tags")
    fun tags(): List<CatalogEntryResponse> = catalogService.listTags()

    @PostMapping("/tags")
    @PreAuthorize("hasRole('ADMIN')")
    fun createTag(@RequestBody request: CatalogEntryRequest): ResponseEntity<CatalogEntryResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createTag(request))

    @PutMapping("/tags/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun updateTag(
        @PathVariable id: Long,
        @RequestBody request: CatalogEntryRequest
    ): CatalogEntryResponse = catalogService.updateTag(id, request)

    @DeleteMapping("/tags/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun deactivateTag(@PathVariable id: Long): CatalogEntryResponse = catalogService.deactivateTag(id)

    /**
     * Public on purpose: the registration page picks the played instrument types before the
     * visitor has an account. Only active entries are listed, the same list a member sees.
     */
    @SecurityRequirements
    @GetMapping("/played-instrument-types")
    fun playedInstrumentTypes(): List<CatalogEntryResponse> = catalogService.listPlayedInstrumentTypes()

    @PostMapping("/played-instrument-types")
    @PreAuthorize("hasRole('ADMIN')")
    fun createPlayedInstrumentType(
        @RequestBody request: CatalogEntryRequest
    ): ResponseEntity<CatalogEntryResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createPlayedInstrumentType(request))

    @PutMapping("/played-instrument-types/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun updatePlayedInstrumentType(
        @PathVariable id: Long,
        @RequestBody request: CatalogEntryRequest
    ): CatalogEntryResponse = catalogService.updatePlayedInstrumentType(id, request)

    @DeleteMapping("/played-instrument-types/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun deactivatePlayedInstrumentType(@PathVariable id: Long): CatalogEntryResponse =
        catalogService.deactivatePlayedInstrumentType(id)

    @GetMapping("/admin/catalogs/{catalog}")
    @PreAuthorize("hasRole('ADMIN')")
    fun allEntries(@PathVariable catalog: String): List<CatalogEntryResponse> = catalogService.listAll(catalog)
}
