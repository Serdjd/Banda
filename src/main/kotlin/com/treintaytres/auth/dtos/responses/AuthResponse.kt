package com.treintaytres.auth.dtos.responses

import io.swagger.v3.oas.annotations.media.Schema

/**
 * What a successful login or refresh answers.
 *
 * `tokenExpiresIn` is **milliseconds**, not seconds, and the document says so: the value is
 * `spring.security.jwt.expiration-time` passed straight to `Date(now + expiration)` when the
 * token is signed, so a token whose `exp - iat` is 3600 seconds answers `3600000`. The unit is
 * not changing while clients are live — a client that reads it as seconds sees an expiry 41 days
 * out and never rotates — so the field carries its unit instead of leaving the reader to guess.
 */
data class AuthResponse(
    val token: String,
    @param:Schema(
        description = "Milliseconds until `token` expires (not seconds). A one-hour token " +
            "answers `3600000`, and the token's own `exp - iat` is 3600 seconds.",
        example = "3600000",
        minimum = "0"
    )
    val tokenExpiresIn: Long,
    val refreshToken: String,
)