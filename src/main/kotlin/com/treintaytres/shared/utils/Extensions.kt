package com.treintaytres.shared.utils

import com.treintaytres.user.models.User
import org.springframework.security.core.context.SecurityContextHolder

fun currentUser() = SecurityContextHolder.getContext().authentication?.principal as User
