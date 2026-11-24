package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.exceptions.TokenAlreadyUsedException
import com.treintaytres.auth.models.Token
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.transaction.annotation.Transactional

class AuthenticationServiceTransactionContractTest {
    @Test
    fun `signup rolls back when conditional invitation claim loses race`() {
        val method = AuthenticationService::class.java.getDeclaredMethod(
            "signUp",
            RegisterUserRequest::class.java,
            Token::class.java
        )
        val transaction = method.getAnnotation(Transactional::class.java)
        val claimException = TokenAlreadyUsedException::class.java
        val rollbackCoversClaimFailure =
            RuntimeException::class.java.isAssignableFrom(claimException) ||
                transaction.rollbackFor.any { it.java.isAssignableFrom(claimException) } ||
                transaction.rollbackForClassName.any {
                    it == claimException.name || it == Exception::class.java.name
                }

        assertTrue(
            rollbackCoversClaimFailure,
            "Signup must roll back Person, User, and refresh-token writes if the invitation claim fails"
        )
    }
}
