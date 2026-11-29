package com.treintaytres.auth.configs

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.Operation
import io.swagger.v3.oas.models.PathItem
import io.swagger.v3.oas.models.Paths
import io.swagger.v3.oas.models.responses.ApiResponse
import io.swagger.v3.oas.models.responses.ApiResponses
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The published document must declare the failures the client has to tell apart and keep
 * the inferred success response of every operation.
 */
class OpenApiConfigurationTest {

    private val configuration = OpenApiConfiguration()

    @Test
    fun `bearer auth is declared globally`() {
        val openApi = configuration.inventoryApiDescription()

        val scheme = openApi.components.securitySchemes[OpenApiConfiguration.BEARER_AUTH]
        assertNotNull(scheme)
        assertEquals("http", scheme.type.toString())
        assertEquals("bearer", scheme.scheme)
        assertEquals("JWT", scheme.bearerFormat)
        assertEquals(listOf(OpenApiConfiguration.BEARER_AUTH), openApi.security.map { it.keys.single() })

    }

    @Test
    fun `authenticated operations declare the failures and keep their success response`() {
        val openApi = openApiWith(protectedPut = true, publicLogin = true)

        configuration.failureResponsesCustomizer().customise(openApi)

        val put = openApi.paths["/items/{id}"]!!.put.responses
        assertTrue(put.containsKey("200"), "the inferred success response must survive")
        for (code in listOf("400", "401", "403", "404")) {
            assertTrue(put.containsKey(code), "missing declared $code response")
            assertEquals(
                "application/problem+json",
                put[code]!!.content.keys.single(),
                "the $code response must document the problem body"
            )
        }
    }

    @Test
    fun `every declared failure response resolves to a declared schema`() {
        val openApi = openApiWith(protectedPut = true, publicLogin = true)

        configuration.failureResponsesCustomizer().customise(openApi)

        val schemas = openApi.components.schemas.keys
        val refs = openApi.paths["/items/{id}"]!!.put.responses.values
            .flatMap { it.content?.values.orEmpty() }
            .mapNotNull { it.schema?.`$ref` }

        assertEquals(
            setOf("status", "detail"),
            openApi.components.schemas[OpenApiConfiguration.PROBLEM_SCHEMA]?.required?.toSet()
        )
        assertTrue(refs.isNotEmpty(), "the failure responses must document a body schema")
        for (ref in refs) {
            val name = ref.substringAfterLast('/')
            assertTrue(schemas.contains(name), "dangling reference in the document: $ref")
        }
    }

    @Test
    fun `public operations keep no failure contract of their own`() {
        val openApi = openApiWith(protectedPut = false, publicLogin = true)

        configuration.failureResponsesCustomizer().customise(openApi)

        val login = openApi.paths["/auth/login"]!!.post.responses
        assertFalse(login.containsKey("403"), "a public operation has no permission failure")
    }

    private fun openApiWith(protectedPut: Boolean, publicLogin: Boolean): OpenAPI {
        val paths = Paths()

        if (protectedPut) {
            paths.addPathItem(
                "/items/{id}",
                PathItem().put(
                    Operation()
                        .responses(ApiResponses().addApiResponse("200", ApiResponse().description("OK")))
                )
            )
        }

        if (publicLogin) {
            paths.addPathItem(
                "/auth/login",
                PathItem().post(
                    Operation()
                        .security(emptyList())
                        .responses(ApiResponses().addApiResponse("200", ApiResponse().description("OK")))
                )
            )
        }

        return configuration.inventoryApiDescription().paths(paths)
    }
}
