package com.treintaytres.user.services

import com.treintaytres.user.models.User

interface UserService {

    fun allUsers(): List<User>

}