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

    /**
     * Built once, here, so a blank or too short key fails when the service is created and
     * not on the first request that needs a token.
     */
    private val signInKey: SecretKey = buildSigningKey(secretKey)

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

    override fun getSignInKey(): SecretKey = signInKey

    companion object {
        /**
         * The service signs with `Jwts.SIG.HS512`, which needs a 512-bit key: anything shorter
         * would start the application and only fail later, on the first token, with a
         * `WeakKeyException`.
         */
        private const val MIN_KEY_BYTES = 64

        private fun buildSigningKey(secretKey: String): SecretKey {
            val bytes = try {
                Decoders.BASE64.decode(secretKey)
            } catch (failure: Exception) {
                throw IllegalArgumentException(
                    "spring.security.jwt.secret-key is not valid Base64; HS512 needs at least " +
                        "$MIN_KEY_BYTES decoded bytes (${MIN_KEY_BYTES * 8} bits), so generate one " +
                        "with `openssl rand -base64 64`",
                    failure
                )
            }
            require(bytes.size >= MIN_KEY_BYTES) {
                "spring.security.jwt.secret-key must decode to at least $MIN_KEY_BYTES bytes " +
                    "(${MIN_KEY_BYTES * 8} bits) for HS512, but decodes to ${bytes.size} bytes; " +
                    "generate one with `openssl rand -base64 64`"
            }
            return Keys.hmacShaKeyFor(bytes)
        }
    }
}