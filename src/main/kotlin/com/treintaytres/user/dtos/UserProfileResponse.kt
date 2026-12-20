package com.treintaytres.user.dtos

import com.treintaytres.user.models.Role

/**
 * Who is calling: the login, and the person and section behind it.
 *
 * The sheet decides with these three facts what the client may do — `mayMark = role == ADMIN ||
 * (role == GROUP_LEADER && groupId != null && rehearsal.groupIds.contains(groupId))` is exactly
 * what `takeAttendance` enforces — and which row of the convocation is the caller's own.
 *
 * `personId` and `groupId` are nullable on purpose: the owner creates the person and the person
 * registers later, so an account can exist before it is linked. A login without a person is
 * answered with two nulls instead of failing the profile.
 *
 * `active` mirrors the account's own flag, so the staff list can tell a retired login from a
 * live one without asking the backend per row.
 */
data class UserProfileResponse(
    val id: Long,
    val name: String,
    val email: String,
    val role: Role,
    val active: Boolean,
    val personId: Long?,
    val groupId: Long?,
)
