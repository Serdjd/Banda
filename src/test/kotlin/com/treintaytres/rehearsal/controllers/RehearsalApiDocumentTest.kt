package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.util.TreeSet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

/**
 * The document the client generates from, read from the running application (S6, S7).
 *
 * Everything here is asserted on the real `/v3/api-docs` output — the same bytes springdoc serves
 * to `vdc_react` — and not on a document assembled by hand: the point of the checks is that the
 * generation step carries the contract, not that the contract exists in a source file.
 */
@SpringBootTest
class RehearsalApiDocumentTest {

    @Autowired
    private lateinit var webContext: WebApplicationContext

    private val mapper = jacksonObjectMapper()

    @Test
    fun `the rehearsal operations declare their operation ids`() {
        val paths = document().get("paths")

        EXPECTED_OPERATIONS.forEach { (location, operationId) ->
            val operation = paths.at(location.pointer)
            assertTrue(
                !operation.isMissingNode,
                "${location.method.uppercase()} ${location.path} is missing from the generated document"
            )
            assertEquals(
                operationId,
                operation.get("operationId")?.asText(),
                "operationId of ${location.method.uppercase()} ${location.path}"
            )
        }
    }

    @Test
    fun `every rehearsal operation declares the failure contract`() {
        val document = document()
        val paths = document.get("paths")

        val problem = document.at("/components/schemas/ProblemDetail")
        assertTrue(!problem.isMissingNode, "ProblemDetail must be a declared schema")
        assertEquals(setOf("status", "detail"), problem.get("required").map { it.asText() }.toSet())

        EXPECTED_OPERATIONS.keys.forEach { location ->
            val responses = paths.at(location.pointer).get("responses")
            listOf("400", "401", "403", "404").forEach { code ->
                val response = responses.get(code)
                assertTrue(
                    response != null,
                    "${location.method.uppercase()} ${location.path} does not declare $code"
                )
                val mediaType = response.get("content")?.get("application/problem+json")
                assertNotNull(
                    mediaType,
                    "${location.method.uppercase()} ${location.path} $code must document the problem body"
                )
                assertEquals("#/components/schemas/ProblemDetail", mediaType!!.at("/schema/$REF").asText())
            }
        }
    }

    @Test
    fun `the document declares the fourteen operation ids and no rehearsal PGpoint`() {
        val document = document()
        val request = document.at("/components/schemas/RehearsalRequestDto")
        val response = document.at("/components/schemas/RehearsalResponseDto")

        assertTrue(request.at("/properties/locationId") != null && !request.at("/properties/locationId").isMissingNode,
            "a rehearsal names its venue by id")
        assertTrue(
            request.at("/properties/location").isMissingNode,
            "and no longer submits a bare point"
        )
        assertTrue(
            !response.at("/properties/groupIds").isMissingNode,
            "the detail carries the recorded convocation"
        )
        assertEquals(
            "#/components/schemas/RehearsalLocationResponse",
            refOf(response.at("/properties/location")),
            "the response carries the venue as a named object, nullable when it has none"
        )
        assertEquals(
            setOf("x", "y"),
            fieldNames(pointShapeOf(document, "/components/schemas/RehearsalLocationResponse/properties/point").get("properties")),
            "and the venue carries its point when it has one, as the two coordinates"
        )
    }

    /**
     * The point, as the generated document types it (S13).
     *
     * The venue's point is the only geometric value the client reads, and it reads it to open
     * the device's map app: `x` is the longitude and `y` the latitude. The class's own
     * `isNull`/`value`/`type`/`location` properties are not part of that, and a client that
     * generated them had no way to build a point the deserializer accepts.
     */
    @Test
    fun `the point is documented as longitude and latitude`() {
        val document = document()
        val point = document.at("/components/schemas/PGpoint")

        assertEquals(
            setOf("x", "y"),
            fieldNames(point.get("properties")),
            "the point carries exactly the two coordinates: $point"
        )
        assertEquals("object", point.get("type").asText())
        assertEquals("number", point.at("/properties/x/type").asText())
        assertEquals("double", point.at("/properties/x/format").asText())
        assertEquals("number", point.at("/properties/y/type").asText())
        assertEquals("double", point.at("/properties/y/format").asText())
        assertEquals(setOf("x", "y"), point.get("required").map { it.asText() }.toSet(), "both are required")
        assertTrue(point.get("description").asText().contains("longitude"), "x is the longitude")
        assertTrue(point.get("description").asText().contains("latitude"), "y is the latitude")

        // The request body is the same two numbers: a client that generates the type from the
        // document must be able to build the body the deserializer accepts.
        assertEquals(
            setOf("x", "y"),
            fieldNames(pointShapeOf(document, "/components/schemas/RehearsalLocationRequestDto/properties/point").get("properties")),
            "the venue that is submitted carries the same two coordinates"
        )
    }

    /**
     * The document carries what this change added to the two shapes the client reads (S12, S14).
     *
     * The month row gains the rehearsal's own counts, and the profile gains the role and the
     * person behind the login. Everything else in both schemas is unchanged.
     */
    @Test
    fun `the month row and the profile carry the fields this change added`() {
        val document = document()

        val row = document.at("/components/schemas/PersonRehearsalResponseDto")
        assertEquals("integer", row.at("/properties/convoked/type").asText())
        assertEquals("int32", row.at("/properties/convoked/format").asText())
        assertEquals("integer", row.at("/properties/marked/type").asText())
        assertEquals("boolean", row.at("/properties/attendanceRecorded/type").asText())
        assertTrue(
            row.get("required").map { it.asText() }.toSet().containsAll(
                setOf("convoked", "marked", "attendanceRecorded")
            ),
            "the three new fields are always present: $row"
        )

        val profile = document.at("/components/schemas/UserProfileResponse")
        assertEquals(
            setOf("id", "name", "email", "role", "active", "personId", "groupId"),
            fieldNames(profile.get("properties")),
            "the profile answers the caller's identity, its active flag and nothing else"
        )
        assertEquals("string", profile.at("/properties/role/type").asText(), "the role is the stored enum name")
        assertEquals("boolean", profile.at("/properties/active/type").asText(), "the account flag is a boolean")
        assertEquals(
            "{\"type\":[\"integer\",\"null\"],\"format\":\"int64\"}",
            profile.at("/properties/personId").toString(),
            "a login created before the person registers answers null, so the field is nullable"
        )
        assertEquals(
            profile.at("/properties/personId").toString(),
            profile.at("/properties/groupId").toString(),
            "the section is null exactly when the person is"
        )
        assertEquals(
            setOf("ADMIN", "GROUP_LEADER", "MUSICIAN"),
            profile.at("/properties/role/enum").map { it.asText() }.toSet()
        )
        assertEquals(
            setOf("active", "email", "id", "name", "role"),
            profile.get("required").map { it.asText() }.toSet(),
            "the two nullable fields are not required"
        )
    }

    @Test
    fun `Instant and duration are documented as the wire actually is`() {
        val document = document()
        val instant = document.at("/components/schemas/Instant")

        assertEquals("string", instant.get("type")?.asText(), "Instant is a string, not an empty object")
        assertEquals("date-time", instant.get("format")?.asText())
        assertEquals(INSTANT_EXAMPLE, instant.get("example")?.asText())

        listOf("/components/schemas/RehearsalRequestDto/properties", "/components/schemas/RehearsalResponseDto/properties")
            .forEach { pointer ->
                val properties = document.at(pointer)
                assertEquals("date-time", properties.at("/date/format").asText(), "$pointer date format")
                assertEquals(INSTANT_EXAMPLE, properties.at("/date/example").asText(), "$pointer date example")
                assertEquals("partial-time", properties.at("/duration/format").asText(), "$pointer duration format")
                assertEquals(DURATION_EXAMPLE, properties.at("/duration/example").asText(), "$pointer duration example")
            }
    }

    @Test
    fun `the document version is bumped for the client`() {
        assertEquals("1.3.0", document().at("/info/version").asText())
    }

    /**
     * The named schema a property points at.
     *
     * A nullable property is documented as `oneOf: [{$ref}, {type: null}]` in OpenAPI 3.1, so the
     * reference lives one level down in that case.
     */
    private fun refOf(node: JsonNode): String? =
        node.get(REF)?.asText() ?: node.at("/oneOf/0/$REF").takeIf { !it.isMissingNode }?.asText()

    private fun fieldNames(node: JsonNode): Set<String> {
        val names = TreeSet<String>()
        node.fieldNames().forEachRemaining { names.add(it) }
        return names
    }

    /**
     * The schema the venue's `point` property carries.
     *
     * A replaced wire type is documented where it is used, and the same schema is also registered
     * under its own component name for the client to resolve by name — the same arrangement
     * `Instant` has. Either form is read here, so the assertion is about the shape and not about
     * which of the two places carried it.
     */
    private fun pointShapeOf(document: JsonNode, pointer: String): JsonNode {
        val property = document.at(pointer)
        refOf(property)?.let { return document.at("/components/schemas/${it.substringAfterLast('/')}") }
        return property.at("/oneOf/0").takeIf { !it.isMissingNode } ?: property
    }

    private fun document(): JsonNode {
        val mvc = MockMvcBuilders.webAppContextSetup(webContext).build()
        val result = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk).andReturn()
        return mapper.readTree(result.response.contentAsString)
    }

    private data class Route(val method: String, val path: String) {
        val pointer: String
            get() = "/${path.replace("/", "~1")}/${method.lowercase()}"
    }

    private companion object {
        const val REF = "\$ref"
        const val INSTANT_EXAMPLE = "2026-12-08T20:00:00Z"
        const val DURATION_EXAMPLE = "01:30:00"

        val EXPECTED_OPERATIONS: Map<Route, String> = linkedMapOf(
            Route("post", "/rehearsals") to "createRehearsal",
            Route("get", "/rehearsals") to "listRehearsals",
            Route("get", "/rehearsals/{id}") to "getRehearsal",
            Route("put", "/rehearsals/{id}") to "updateRehearsal",
            Route("delete", "/rehearsals/{id}") to "deleteRehearsal",
            Route("put", "/rehearsals/{id}/state") to "updateRehearsalState",
            Route("put", "/rehearsals/{id}/attendance") to "takeAttendance",
            Route("put", "/rehearsals/{id}/response") to "respondToRehearsal",
            Route("get", "/rehearsals/{id}/members") to "listRehearsalMembers",
            Route("put", "/rehearsals/add/{id}") to "addRehearsalMembers",
            Route("put", "/rehearsals/remove/{id}") to "removeRehearsalMembers",
            Route("get", "/rehearsal-locations") to "listRehearsalLocations",
            Route("post", "/rehearsal-locations") to "createRehearsalLocation",
            Route("put", "/rehearsal-locations/{id}") to "updateRehearsalLocation"
        )
    }
}
