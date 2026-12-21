package com.treintaytres.auth.exceptions

import io.jsonwebtoken.ExpiredJwtException
import io.jsonwebtoken.security.SignatureException
import jakarta.persistence.EntityNotFoundException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.HttpMediaTypeNotAcceptableException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.http.ProblemDetail
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.AccountStatusException
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.resource.NoResourceFoundException
import org.slf4j.LoggerFactory

@RestControllerAdvice
class GlobalExceptionHandler {

    private val logger = LoggerFactory.getLogger(GlobalExceptionHandler::class.java)

    @ExceptionHandler(Exception::class)
    fun handleException(e: Exception, request: HttpServletRequest): ProblemDetail {

        val errorDetail: ProblemDetail?

        when (e) {
            is BadCredentialsException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.message)
                errorDetail.setProperty("description", "The username or password is incorrect")
            }
            is AccountStatusException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message)
                errorDetail.setProperty("description", "The account is locked")
            }
            // Spring Security's own type, including AuthorizationDeniedException thrown by
            // @PreAuthorize. Without this import the branch matched kotlin.io.AccessDeniedException
            // and every denial fell through to the catch-all below as a 500.
            is AccessDeniedException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message ?: "Access Denied")
                errorDetail.setProperty("description", "You are not allowed to access this resource")
            }
            is EntityNotFoundException -> {
                errorDetail = notFound(e.message)
            }
            // A request no handler answers is resolved by the static-resource handler, which
            // raises this instead of sending 404. Without its own branch it fell to the
            // catch-all below, so a URL that simply does not exist was reported as a server
            // fault. It is the same 404 contract as an unknown entity, so it answers the same
            // shape.
            is NoResourceFoundException -> {
                errorDetail = notFound(e.message)
            }
            is MethodArgumentTypeMismatchException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(
                    HttpStatus.BAD_REQUEST,
                    "Parameter '${e.name}' must be a valid ${e.requiredType?.simpleName ?: "value"}"
                )
                errorDetail.setProperty("description", "The request is not valid")
            }
            is SignatureException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message)
                errorDetail.setProperty("description", "The JWT signature is incorrect")
            }
            is InvalidRequestException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
                errorDetail.setProperty("description", "The request is not valid")
            }
            // S1: `require(...)` throws IllegalArgumentException and is the dominant validation
            // convention in this repository (inventory, people and the catalogs), so without
            // its own branch every rejected payload was reported as a 500 server fault. It is
            // invalid input, and it answers like the one above. A genuine programming error is
            // still a 500 as long as it is not this type.
            is IllegalArgumentException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
                errorDetail.setProperty("description", "The request is not valid")
            }
            is HttpMediaTypeNotAcceptableException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_ACCEPTABLE, e.message)
                errorDetail.setProperty("description", "The requested representation is not available")
            }
            is HttpMediaTypeNotSupportedException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.UNSUPPORTED_MEDIA_TYPE, e.message)
                errorDetail.setProperty("description", "The content type is not supported")
            }
            // Bean validation on a @Valid request body raises this. Without its own branch the
            // catch-all answered 500 for a rejected field, so an out-of-range password was
            // reported as a server fault instead of a bad request. The detail names the field and
            // the constraint so the client can fix the request.
            is MethodArgumentNotValidException -> {
                val violation = e.bindingResult.fieldErrors.firstOrNull()
                val detail = if (violation != null) {
                    "Field '${violation.field}' ${violation.defaultMessage ?: "is not valid"}"
                } else {
                    "The request body is not valid"
                }
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail)
                errorDetail.setProperty("description", "The request is not valid")
            }
            is HttpMessageNotReadableException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
                errorDetail.setProperty("description", "The request body is missing or unreadable")
            }
            is ExpiredJwtException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message)
                errorDetail.setProperty("description", "The JWT token has expired")
            }
            else -> {
                // A message from an unexpected exception can carry internals: never echo it.
                errorDetail = ProblemDetail.forStatusAndDetail(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Unexpected server error"
                )
                errorDetail.setProperty("description", "Unknown internal server error")
            }
        }

        // Expected failures (denials, unknown resources, invalid input) need no stack trace;
        // a real unexpected failure does, and only the log gets to see it.
        val status = errorDetail.status
        if (status >= 500) {
            logger.error(
                "Request failed: {} {} -> {}: {}",
                request.method,
                request.requestURI,
                status,
                errorDetail.detail,
                e
            )
        } else {
            logger.warn(
                "Request rejected: {} {} -> {}: {}",
                request.method,
                request.requestURI,
                status,
                errorDetail.detail
            )
        }

        return errorDetail
    }

    /**
     * The one 404 this advice builds.
     *
     * An entity that does not exist and a path no handler answers are the same contract to a
     * client, so the status and the description live in one place; only the detail differs, and
     * it comes from whichever exception raised it.
     */
    private fun notFound(detail: String?): ProblemDetail {
        val errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, detail)
        errorDetail.setProperty("description", "The requested resource does not exist")
        return errorDetail
    }

}