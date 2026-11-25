package com.treintaytres.auth.exceptions

import io.jsonwebtoken.ExpiredJwtException
import io.jsonwebtoken.security.SignatureException
import org.springframework.http.HttpStatus
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.HttpMediaTypeNotAcceptableException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.http.ProblemDetail
import org.springframework.security.authentication.AccountStatusException
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class GlobalExceptionHandler {

    @ExceptionHandler(Exception::class)
    fun handleException(e: Exception): ProblemDetail {

        val errorDetail: ProblemDetail?

        e.printStackTrace()

        when (e) {
            is BadCredentialsException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.message)
                errorDetail.setProperty("description", "The username or password is incorrect")
            }
            is AccountStatusException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message)
                errorDetail.setProperty("description", "The account is locked")
            }
            is AccessDeniedException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message)
                errorDetail.setProperty("description", "You are not allowed to access this resource")
            }
            is SignatureException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message)
                errorDetail.setProperty("description", "The JWT signature is incorrect")
            }
            is InvalidRequestException -> {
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
            is HttpMessageNotReadableException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message)
                errorDetail.setProperty("description", "The request body is missing or unreadable")
            }
            is ExpiredJwtException -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message)
                errorDetail.setProperty("description", "The JWT token has expired")
            }
            else -> {
                errorDetail = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, e.message)
                errorDetail.setProperty("description", "Unknown internal server error")
            }
        }

        return errorDetail
    }

}