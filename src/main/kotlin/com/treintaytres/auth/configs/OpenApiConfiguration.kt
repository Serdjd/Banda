package com.treintaytres.auth.configs

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.media.Content
import io.swagger.v3.oas.models.media.IntegerSchema
import io.swagger.v3.oas.models.media.MediaType
import io.swagger.v3.oas.models.media.NumberSchema
import io.swagger.v3.oas.models.media.ObjectSchema
import io.swagger.v3.oas.models.media.Schema
import io.swagger.v3.oas.models.media.StringSchema
import io.swagger.v3.oas.models.Operation
import io.swagger.v3.oas.models.responses.ApiResponse
import io.swagger.v3.oas.models.responses.ApiResponses
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springdoc.core.utils.SpringDocUtils
import org.postgresql.geometric.PGpoint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Instant
import java.time.LocalTime

/**
 * Describes the API as clients need to consume it: a bearer access token on every
 * operation except the authentication endpoints and the public played-instrument-type and
 * active-section reads, which opt out per operation with `@SecurityRequirements`.
 */
@Configuration
class OpenApiConfiguration {

    init {
        // springdoc derives nothing useful for these three types on its own: `Instant` came out as
        // `type: object` with no properties — which the client generates as `Record<string, never>`
        // and then has to cast — a duration came out as a plain string, so the client could not
        // tell it from any other text, and a `PGpoint` came out as the driver class's own
        // properties (`isNull`, `value`, `type` and a deprecated nested `location`), none of which
        // is a coordinate. All three are replaced here, before any document is computed, so every
        // property of these types (not just the rehearsal ones) carries the real wire shape.
        SpringDocUtils.getConfig()
            .replaceWithSchema(Instant::class.java, instantSchema())
            .replaceWithSchema(LocalTime::class.java, durationSchema())
            .replaceWithSchema(PGpoint::class.java, pointSchema())
    }

    @Bean
    fun inventoryApiDescription(): OpenAPI = OpenAPI()
        .info(
            Info()
                .title("Inventory API")
                .version("1.3.0")
                .description(
                    """
                    JSON API for the band inventory, people, groups and rehearsals.

                    Every operation except `/auth/**`, `GET /played-instrument-types` and
                    `GET /groups` requires `Authorization: Bearer <token>`.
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

    /**
     * The wire shape of `Instant`.
     *
     * The example is not decoration: it is the exact form the application answers, captured from a
     * real response. An offset form is accepted and normalised to it, and the numeric epoch form is
     * also accepted by this configuration — observed, not assumed — but the string is the form the
     * server produces, so it is the one documented.
     */
    private fun instantSchema(): Schema<*> = StringSchema()
        .description(
            "ISO-8601 instant in UTC, with a trailing `Z`. Example: `2026-12-08T20:00:00Z`. " +
                "An offset form such as `2026-12-08T21:00:00+01:00` is also accepted and stored as " +
                "the same instant. A numeric epoch is accepted as epoch seconds too."
        )
        .format("date-time")
        .example(INSTANT_EXAMPLE)

    /**
     * The wire shape of `LocalTime`, used by `duration`.
     *
     * `01:30:00` is what a real response carries: a rehearsal lasting ninety minutes is answered
     * as `01:30:00`, and read as a `time without time zone`. The shorter `01:30` is accepted on
     * input, but the response form is the one documented here.
     */
    private fun durationSchema(): Schema<*> = StringSchema()
        .description(
            "Time of day in `HH:mm:ss`. Example: `01:30:00` for a ninety-minute rehearsal; " +
                "`01:30` is accepted on input."
        )
        .format("partial-time")
        .example(DURATION_EXAMPLE)

    /**
     * The wire shape of `PGpoint`, which is a venue's coordinates.
     *
     * The value is built as `PGpoint(longitude, latitude)` and PostgreSQL stores it as `(x, y)`, so
     * `x` is the longitude and `y` the latitude. The order is the whole point of documenting it:
     * the client hands the pair to the device's map app, and swapping them opens the map on the
     * other side of the world.
     *
     * "No coordinates" is an omitted or `null` point. The class's own `isNull` flag is not a wire
     * form: a body that sends `{"isNull": true}` is refused by the deserializer, which requires
     * both numbers.
     */
    private fun pointSchema(): Schema<*> = ObjectSchema()
        .description(
            "A geographic point of the rehearsal venue. `x` is the longitude and `y` is the " +
                "latitude, in decimal degrees. Both are required. An omitted point or `null` means " +
                "the venue has no coordinates; a body sending `{\"isNull\": true}` is rejected."
        )
        .addProperty("x", NumberSchema().format("double").description("Longitude, in decimal degrees."))
        .addProperty("y", NumberSchema().format("double").description("Latitude, in decimal degrees."))
        .required(listOf("x", "y"))

    /**
     * Registers the wire types as named schemas as well as inline ones.
     *
     * A client that resolves types by component name — which is what generating from this
     * document means — reads `Instant` from here; leaving it out is how the previous document
     * ended up with an empty object for it.
     */
    @Bean
    fun wireFormatsCustomizer(): OpenApiCustomizer = OpenApiCustomizer { openApi ->
        val components = openApi.components ?: Components().also { openApi.components = it }
        components.addSchemas(INSTANT_SCHEMA, instantSchema())
        components.addSchemas(DURATION_SCHEMA, durationSchema())
        components.addSchemas(POINT_SCHEMA, pointSchema())
    }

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
        const val INSTANT_SCHEMA = "Instant"
        const val DURATION_SCHEMA = "LocalTime"
        const val POINT_SCHEMA = "PGpoint"
        const val INSTANT_EXAMPLE = "2026-12-08T20:00:00Z"
        const val DURATION_EXAMPLE = "01:30:00"
        private const val PROBLEM_JSON = "application/problem+json"

        private val FAILURE_RESPONSES = linkedMapOf(
            "400" to "The request body or a parameter is invalid",
            "401" to "The access token is missing or invalid",
            "403" to "The token is valid but the role is not allowed to perform this operation",
            "404" to "The requested resource does not exist"
        )
    }
}
