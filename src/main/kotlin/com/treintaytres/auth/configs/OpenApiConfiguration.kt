package com.treintaytres.auth.configs

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.media.Content
import io.swagger.v3.oas.models.media.IntegerSchema
import io.swagger.v3.oas.models.media.MediaType
import io.swagger.v3.oas.models.media.ObjectSchema
import io.swagger.v3.oas.models.media.Schema
import io.swagger.v3.oas.models.media.StringSchema
import io.swagger.v3.oas.models.Operation
import io.swagger.v3.oas.models.responses.ApiResponse
import io.swagger.v3.oas.models.responses.ApiResponses
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Describes the API as clients need to consume it: a bearer access token on every
 * operation except the authentication endpoints, which opt out per operation with
 * `@SecurityRequirements`.
 */
@Configuration
class OpenApiConfiguration {

    @Bean
    fun inventoryApiDescription(): OpenAPI = OpenAPI()
        .info(
            Info()
                .title("Inventory API")
                .version("1.0.0")
                .description(
                    """
                    JSON API for the band inventory, people, groups and rehearsals.

                    Every operation except `/auth/**` requires `Authorization: Bearer <token>`.
                    Failures answer `application/problem+json` with a stable `detail` field:
                    401 when the token is missing or invalid, 403 when it is valid but the role
                    is insufficient, 400 for an invalid request, 404 for an unknown resource.
                    """.trimIndent()
                )
        )
        .components(
            Components()
                .addSecuritySchemes(
                    BEARER_AUTH,
                    SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("Access token returned by `POST /auth/login`.")
                )
        )
        .addSecurityItem(SecurityRequirement().addList(BEARER_AUTH))

    private fun problemDetailSchema(): Schema<Any> = ObjectSchema()
        .description("Stable failure body. `detail` is always present; the client reads it directly.")
        .addProperty("type", StringSchema().example("about:blank"))
        .addProperty("title", StringSchema().example("Forbidden"))
        .addProperty("status", IntegerSchema().example(403))
        .addProperty("detail", StringSchema().example("Access Denied"))
        .addProperty("instance", StringSchema().example("/items/4"))
        .addProperty("description", StringSchema().example("You are not allowed to access this resource"))
        .required(listOf("status", "detail"))

    /**
     * Declares the failure contract on every authenticated operation. A class-level
     * `@ApiResponses` would replace the inferred success response, so the failures are
     * merged here instead and the documented 200/201 keeps its schema.
     */
    @Bean
    fun failureResponsesCustomizer(): OpenApiCustomizer = OpenApiCustomizer { openApi ->
        val paths = openApi.paths ?: return@OpenApiCustomizer

        // springdoc replaces the components it computes, so the referenced error schema is
        // registered here: declared after that pass, and an unregistered ref dangles.
        val components = openApi.components ?: Components().also { openApi.components = it }
        if (!components.schemas.orEmpty().containsKey(PROBLEM_SCHEMA)) {
            components.addSchemas(PROBLEM_SCHEMA, problemDetailSchema())
        }

        for (pathItem in paths.values) {
            for (operation in pathItem.readOperations()) {
                if (!operation.requiresBearerToken()) continue

                val responses = operation.responses ?: ApiResponses().also { operation.responses = it }
                for ((code, description) in FAILURE_RESPONSES) {
                    if (!responses.containsKey(code)) {
                        responses.addApiResponse(code, problemResponse(description))
                    }
                }
            }
        }
    }

    private fun Operation.requiresBearerToken(): Boolean = security == null || security.isNotEmpty()

    private fun problemResponse(description: String): ApiResponse = ApiResponse()
        .description(description)
        .content(
            Content().addMediaType(
                PROBLEM_JSON,
                MediaType().schema(Schema<Any>().`$ref`("#/components/schemas/$PROBLEM_SCHEMA"))
            )
        )

    companion object {
        const val BEARER_AUTH = "bearerAuth"
        const val PROBLEM_SCHEMA = "ProblemDetail"
        private const val PROBLEM_JSON = "application/problem+json"

        private val FAILURE_RESPONSES = linkedMapOf(
            "400" to "The request body or a parameter is invalid",
            "401" to "The access token is missing or invalid",
            "403" to "The token is valid but the role is not allowed to perform this operation",
            "404" to "The requested resource does not exist"
        )
    }
}
