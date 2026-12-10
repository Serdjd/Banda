package com.treintaytres.user.services

import com.treintaytres.user.dtos.UserProfileResponse

interface UserService {

    /**
     * Every login, in the same shape the caller's own profile has.
     *
     * The list answers the same four facts for everybody — who the login is, which role it
     * carries, which person it is linked to and that person's section — because those are what
     * a screen needs to decide what to offer. It answers DTOs, not entities: serialising a
     * `User` walks `person` and back through `Person.user`, and an account with no linked person
     * has an uninitialised `lateinit` there.
     */
    fun allUsers(): List<UserProfileResponse>

    fun profile(userId: Long): UserProfileResponse

}
