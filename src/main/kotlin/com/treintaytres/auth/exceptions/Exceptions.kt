package com.treintaytres.auth.exceptions

class InvalidTokenException : Exception()
class TokenAlreadyUsedException : Exception()
class TokenExpiredException : Exception()
class InvalidRequestException(message: String) : Exception(message)