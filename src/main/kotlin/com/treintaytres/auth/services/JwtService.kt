package com.treintaytres.auth.services

import com.treintaytres.user.models.User
import io.jsonwebtoken.Claims
import org.springframework.security.core.userdetails.UserDetails
import java.util.Date
import javax.crypto.SecretKey

interface JwtService {

    fun extractUserName(token: String): String?

    fun <T> extractClaim(token: String, claimsResolver: (claims: Claims) -> T): T

    fun generateToken(user: User): String

    fun generateToken(extraClaims: Map<String, Any>, user: User): String

    fun expirationTime(): Long

    fun buildToken(
        extraClaims: Map<String, Any>,
        user: User,
        expiration: Long,
    ): String

    fun isTokenValid(token: String, user: UserDetails): Boolean

    fun isTokenExpired(token: String): Boolean

    fun extractExpiration(token: String): Date

    fun extractAllClaims(token: String): Claims

    fun getSignInKey(): SecretKey
}