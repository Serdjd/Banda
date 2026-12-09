package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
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
            "#/components/schemas/PGpoint",
            refOf(document.at("/components/schemas/RehearsalLocationResponse/properties/point")),
            "and the venue carries its point when it has one"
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
        assertEquals("1.1.0", document().at("/info/version").asText())
    }

    /**
     * The named schema a property points at.
     *
     * A nullable property is documented as `oneOf: [{$ref}, {type: null}]` in OpenAPI 3.1, so the
     * reference lives one level down in that case.
     */
    private fun refOf(node: JsonNode): String? =
        node.get(REF)?.asText() ?: node.at("/oneOf/0/$REF").takeIf { !it.isMissingNode }?.asText()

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
