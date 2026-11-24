package com.treintaytres.user.services

import com.treintaytres.user.dtos.UserProfileResponse
import com.treintaytres.user.models.User

interface UserService {

    fun allUsers(): List<User>

    fun profile(userId: Long): UserProfileResponse

}
