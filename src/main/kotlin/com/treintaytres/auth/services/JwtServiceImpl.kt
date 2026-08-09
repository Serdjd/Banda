package com.treintaytres.auth.services

import com.treintaytres.user.models.User
import io.jsonwebtoken.Claims
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.io.Decoders
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.stereotype.Service
import java.util.Date
import javax.crypto.SecretKey

@Service
class JwtServiceImpl(
    @param:Value("\${spring.security.jwt.secret-key}")
    private val secretKey: String,

    @param:Value("\${spring.security.jwt.expiration-time}")
    private val jwtExpiration: Long
) : JwtService  {

    override fun extractUserName(token: String): String? {
        return extractClaim(token, Claims::getSubject)
    }

    override fun <T> extractClaim(token: String, claimsResolver: (claims: Claims) -> T) : T {
        val claims = extractAllClaims(token)
        return claimsResolver.invoke(claims)
    }

    override fun generateToken(user: User): String {
        return generateToken(HashMap(), user)
    }

    override fun generateToken(extraClaims: Map<String, Any>, user: User): String {
        return buildToken(extraClaims, user ,this.jwtExpiration)
    }

    override fun expirationTime() = jwtExpiration

    override fun buildToken(
        extraClaims: Map<String, Any>,
        user: User,
        expiration: Long,
    ): String = Jwts.builder()
        .claims(extraClaims)
        .subject(user.username)
        .issuedAt(Date(System.currentTimeMillis()))
        .expiration(Date(System.currentTimeMillis() + expiration))
        .signWith(getSignInKey(), Jwts.SIG.HS512)
        .compact()

    override fun isTokenValid(token: String, user: UserDetails): Boolean {
        val userName = extractUserName(token)
        return (userName == user.username) && !isTokenExpired(token)
    }

    override fun isTokenExpired(token: String) = extractExpiration(token)
        .before(Date(System.currentTimeMillis()))

    override fun extractExpiration(token: String): Date = extractClaim(token, Claims::getExpiration)

    override fun extractAllClaims(token: String): Claims = Jwts.parser()
        .verifyWith(getSignInKey())
        .build()
        .parseSignedClaims(token)
        .payload

    override fun getSignInKey(): SecretKey {
        val key = Decoders.BASE64.decode(secretKey)
        return Keys.hmacShaKeyFor(key)
    }
}