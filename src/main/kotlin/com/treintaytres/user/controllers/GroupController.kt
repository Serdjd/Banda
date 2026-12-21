package com.treintaytres.user.controllers

import com.treintaytres.inventory.dtos.GroupLeaderRequest
import com.treintaytres.inventory.dtos.GroupRequest
import com.treintaytres.inventory.dtos.GroupResponse
import com.treintaytres.user.services.GroupManagementService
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
import org.springframework.web.bind.annotation.RestController

@RestController
class GroupController(private val groupService: GroupManagementService) {
    /**
     * The active sections, readable without a session so the signup wizard can offer them (S3).
     * Inactive sections stay in the admin listing and every write stays ADMIN-only.
     */
    @GetMapping("/groups")
    @SecurityRequirements
    fun groups(): List<GroupResponse> = groupService.listGroups()

    @GetMapping("/admin/groups")
    @PreAuthorize("hasRole('ADMIN')")
    fun allGroups(): List<GroupResponse> = groupService.listGroups(includeInactive = true)

    @PostMapping("/groups")
    @PreAuthorize("hasRole('ADMIN')")
    fun createGroup(@RequestBody request: GroupRequest): ResponseEntity<GroupResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(groupService.createGroup(request))

    @PutMapping("/groups/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun updateGroup(@PathVariable id: Long, @RequestBody request: GroupRequest): GroupResponse =
        groupService.updateGroup(id, request)

    @DeleteMapping("/groups/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    fun deactivateGroup(@PathVariable id: Long): GroupResponse = groupService.deactivateGroup(id)

    @PutMapping("/groups/{id}/leader")
    @PreAuthorize("hasRole('ADMIN')")
    fun appointLeader(
        @PathVariable id: Long,
        @RequestBody request: GroupLeaderRequest
    ): GroupResponse = groupService.appointLeader(id, request.personId)

    @DeleteMapping("/groups/{id}/leader")
    @PreAuthorize("hasRole('ADMIN')")
    fun removeLeader(@PathVariable id: Long): GroupResponse = groupService.removeLeader(id)
}
