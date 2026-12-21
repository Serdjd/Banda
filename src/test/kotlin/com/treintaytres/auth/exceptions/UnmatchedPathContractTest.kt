package com.treintaytres.auth.exceptions

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import jakarta.persistence.EntityNotFoundException
import java.util.TreeSet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

/**
 * A request no handler answers is a 404, never a server fault.
 *
 * The advice has one branch per expected failure and a catch-all for everything else, and the
 * exception an unmatched path raises was reaching the catch-all: the client received 500
 * "Unexpected server error" for a URL that simply does not exist, which says the server broke
 * when the truth is that the resource is not there.
 *
 * The body has to be the same `ProblemDetail` shape the other 404s answer with, so a client
 * reads one contract whichever side produced the 404. The second case pins that shape against
 * the advice's own `EntityNotFoundException` branch, so the two cannot drift apart.
 *
 * The request is driven through the real `DispatcherServlet`, handler mappings and exception
 * resolution of this context — that is where the defect lives. The security filter chain is
 * not part of the MVC dispatch and answers 401 for an anonymous request before the servlet
 * runs, so it is out of scope here.
 */
@SpringBootTest
class UnmatchedPathContractTest {

    @Autowired
    private lateinit var webContext: WebApplicationContext

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(webContext).build()
    }

    @Test
    fun `a path with no handler answers 404 with the standard problem body`() {
        val result = mvc.perform(get(UNMATCHED_PATH))
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.title").value("Not Found"))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.description").value("The requested resource does not exist"))
            .andReturn()

        val body = body(result)
        assertEquals(
            setOf("title", "status", "detail", "instance", "description"),
            fieldNames(body),
            "an unmatched path answers exactly the fields the advice gives every other 404"
        )
        assertEquals(
            UNMATCHED_PATH,
            body.get("instance").asText(),
            "the body names the request it answers"
        )
        // The detail is the framework's, so it is asserted as a containment: what the contract
        // owes the client is that the message names the request, not the sentence Spring
        // happens to build today.
        assertTrue(
            body.get("detail").asText().contains(UNMATCHED_PATH),
            "the detail names what the caller asked for and invents nothing: ${body.get("detail")}"
        )
    }

    @Test
    fun `the unmatched path 404 has the same shape as an unknown resource 404`() {
        val unmatched = body(mvc.perform(get(UNMATCHED_PATH)).andExpect(status().isNotFound).andReturn())
        val missingResource = GlobalExceptionHandler().handleException(
            EntityNotFoundException("Item 7 not found"),
            MockHttpServletRequest("GET", UNMATCHED_PATH)
        )

        assertEquals(fieldNames(unmatched), setOf("title", "status", "detail", "instance", "description"))
        assertEquals(404, unmatched.get("status").asInt())
        assertEquals("Not Found", unmatched.get("title").asText())

        assertEquals(missingResource.status, unmatched.get("status").asInt(), "both are the same status")
        assertEquals(missingResource.title, unmatched.get("title").asText(), "both carry the same title")
        assertEquals(
            missingResource.properties!!["description"],
            unmatched.get("description").asText(),
            "both carry the advice's description"
        )
        assertEquals(
            "The requested resource does not exist",
            unmatched.get("description").asText(),
            "the description a client reads is the 404 contract's own wording"
        )
    }

    private fun body(result: MvcResult): JsonNode =
        jacksonObjectMapper().readTree(result.response.contentAsString)

    private fun fieldNames(node: JsonNode): Set<String> {
        val names = TreeSet<String>()
        node.fieldNames().forEachRemaining { names.add(it) }
        return names
    }

    private companion object {
        const val UNMATCHED_PATH = "/this/path/has/no/handler"
    }
}
