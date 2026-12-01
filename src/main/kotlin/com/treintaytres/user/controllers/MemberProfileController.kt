package com.treintaytres.user.controllers

import com.treintaytres.user.dtos.MemberProfileResponse
import com.treintaytres.user.services.MemberProfileService
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * A member's profile, in its own and in somebody else's (S8).
 *
 * Two routes, one shape: `/members/me/profile` resolves the member from the authenticated
 * user, and `/members/{id}/profile` names one. Neither carries a `@PreAuthorize` role list:
 * the rule is not a role, it is "yourself, `ADMIN` or `GROUP_LEADER`", and a leader is
 * allowed to read every profile, so the decision needs the target and lives in the service
 * where the target is known.
 *
 * The literal path wins over the templated one, so `me` is never parsed as an id.
 */
@RestController
@RequestMapping("/members")
class MemberProfileController(private val memberProfileService: MemberProfileService) {

    @GetMapping("/me/profile")
    fun ownProfile(): ResponseEntity<MemberProfileResponse> =
        ResponseEntity.ok(memberProfileService.ownProfile())

    @GetMapping("/{id}/profile")
    fun memberProfile(@PathVariable id: Long): ResponseEntity<MemberProfileResponse> =
        ResponseEntity.ok(memberProfileService.profileOf(id))
}
