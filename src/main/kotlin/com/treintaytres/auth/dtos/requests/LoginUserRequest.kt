package com.treintaytres.auth.dtos.requests

import jakarta.validation.constraints.Size

data class LoginUserRequest(
    val email: String,
    /** Same bounds as `RegisterUserRequest.password`: 8 to 72, BCrypt's input limit. */
    @field:Size(min = 8, max = 72) val password: String,
)
