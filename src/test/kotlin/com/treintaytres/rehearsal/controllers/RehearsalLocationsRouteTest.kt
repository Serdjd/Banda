package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.inventory.controllers.CatalogController
import com.treintaytres.inventory.dtos.CatalogEntryResponse
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * The rehearsal venue catalog (S1).
 *
 * A venue carries a name and an optional point; the name is what the client renders and the
 * point is what the device's map app is opened at. The catalog is separate from the item
 * `location` catalog on purpose — the owner's words were «no hay que mezclar ubicaciones, son
 * distintas» — so these tests also prove that the item catalog answers exactly as it did.
 */
@SpringBootTest
@Transactional
class RehearsalLocationsRouteTest {

    @Autowired
    private lateinit var rehearsalLocationController: RehearsalLocationController

    @Autowired
    private lateinit var catalogController: CatalogController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    private lateinit var mvc: MockMvc
    private lateinit var catalogMvc: MockMvc

    @BeforeEach
    fun setUp() {
        val mapper = jacksonObjectMapper().findAndRegisterModules()
        mvc = MockMvcBuilders.standaloneSetup(rehearsalLocationController)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(MappingJackson2HttpMessageConverter(mapper))
            .build()
        catalogMvc = MockMvcBuilders.standaloneSetup(catalogController)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(MappingJackson2HttpMessageConverter(mapper))
            .build()
        authenticateAs("ROLE_ADMIN")
    }

    @AfterEach
    fun clearState() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `a created venue is listed with its name and point`() {
        val created = create("""{"name":"Sala A","point":{"x":-3.7038,"y":40.4168}}""")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.name").value("Sala A"))
            .andExpect(jsonPath("$.point.x").value(-3.7038))
            .andExpect(jsonPath("$.point.y").value(40.4168))
            .andReturn()
        val id = body(created).get("id").asLong()
        entityManager.flush()

        // Selected by id, not by position: the catalog is sorted by name and this database also
        // holds real venues, so the created one is not necessarily first.
        val listed = listedVenues().single { it.get("id").asLong() == id }
        assertEquals("Sala A", listed.get("name").asText())
        assertEquals(-3.7038, listed.get("point").get("x").asDouble())
        assertEquals(40.4168, listed.get("point").get("y").asDouble())
        assertEquals(true, listed.get("active").asBoolean())

        assertEquals(1L, countVenues("Sala A"))
    }

    @Test
    fun `a venue created without a point and without active is active and has no point`() {
        val created = create("""{"name":"Local sin mapa"}""")
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.point").doesNotExist())
            .andExpect(jsonPath("$.id").isNumber)
            .andReturn()
        entityManager.flush()

        val row = jdbc.queryForMap(
            "SELECT point, active FROM rehearsal_location WHERE id = ?",
            body(created).get("id").asLong()
        )
        assertNull(row["point"], "a venue without coordinates stores no point")
        assertEquals(true, row["active"], "`active` omitted on creation means active")
    }

    /**
     * The only way to say "no coordinates" is to omit the point or send `null` (S13).
     *
     * A body that sends the class's own `isNull` flag is not a point: the deserializer needs
     * `x` and `y`, so it is a 400 and nothing is stored.
     */
    @Test
    fun `a body that sends isNull instead of coordinates is rejected`() {
        create("""{"name":"Sala isNull","point":{"isNull":true}}""")
            .andExpect(status().isBadRequest)

        assertEquals(0L, countVenues("Sala isNull"), "a rejected point stores no venue")
    }

    @Test
    fun `a null point is accepted and stores no coordinates`() {
        val created = create("""{"name":"Sala null","point":null}""")
            .andExpect(status().isCreated)
            .andReturn()
        entityManager.flush()

        assertNull(
            jdbc.queryForMap("SELECT point FROM rehearsal_location WHERE id = ?", body(created).get("id").asLong())["point"],
            "point: null means the venue has no coordinates"
        )
    }

    @Test
    fun `a duplicate name is rejected and no second row exists`() {
        create("""{"name":"Sala A"}""").andExpect(status().isCreated)

        create("""{"name":"Sala A"}""")
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.detail").value("A rehearsal location named 'Sala A' already exists"))

        assertEquals(1L, countVenues("Sala A"), "the rejected creation must not store a second row")
    }

    @Test
    fun `a blank name is rejected and stores nothing`() {
        create("""{"name":"   "}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.detail").value("Rehearsal location name must not be blank"))

        assertEquals(0L, countBlankNamedVenues(), "a rejected creation stores nothing")
    }

    @Test
    fun `editing renames, keeps an omitted active flag and clears an omitted point`() {
        val created = create("""{"name":"Sala A","point":{"x":1.0,"y":2.0},"active":true}""")
            .andExpect(status().isCreated)
            .andReturn()
        val id = body(created).get("id").asLong()

        mvc.perform(
            put("/rehearsal-locations/$id")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Sala B"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(id))
            .andExpect(jsonPath("$.name").value("Sala B"))
            .andExpect(jsonPath("$.point").doesNotExist())
        entityManager.flush()

        val renamed = jdbc.queryForMap("SELECT name, point, active FROM rehearsal_location WHERE id = ?", id)
        assertEquals("Sala B", renamed["name"])
        assertNull(renamed["point"], "an omitted point is a cleared point: the body is a full replace")
        assertEquals(true, renamed["active"], "an omitted active flag leaves the stored value untouched")

        mvc.perform(
            put("/rehearsal-locations/$id")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Sala B","point":{"x":9.0,"y":8.0},"active":false}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.point.x").value(9.0))
            .andExpect(jsonPath("$.active").value(false))
        entityManager.flush()

        assertEquals(
            false,
            jdbc.queryForMap("SELECT active FROM rehearsal_location WHERE id = ?", id)["active"],
            "a retired venue keeps its row and is marked inactive"
        )
        // The list is a picker: a retired venue stays listed and is flagged, so the leader can
        // find it again and reopen it.
        val listed = listedVenues().single { it.get("id").asLong() == id }
        assertEquals("Sala B", listed.get("name").asText())
        assertEquals(false, listed.get("active").asBoolean())
    }

    @Test
    fun `renaming onto the name another venue already has is rejected`() {
        create("""{"name":"Sala A"}""").andExpect(status().isCreated)
        val second = create("""{"name":"Sala B"}""").andExpect(status().isCreated).andReturn()
        val secondId = body(second).get("id").asLong()

        mvc.perform(
            put("/rehearsal-locations/$secondId")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Sala A"}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail").value("A rehearsal location named 'Sala A' already exists"))
        entityManager.flush()

        assertEquals("Sala B", jdbc.queryForObject("SELECT name FROM rehearsal_location WHERE id = ?", String::class.java, secondId))
    }

    @Test
    fun `an unknown venue id answers 404 and names it`() {
        mvc.perform(
            put("/rehearsal-locations/$UNKNOWN_ID")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Sala Z"}""")
        )
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Rehearsal location with id $UNKNOWN_ID not found"))

        assertEquals(0L, countVenues("Sala Z"), "a 404 must not create the venue it could not find")
    }

    @Test
    fun `musicians may read the venue catalog but not write it`() {
        create("""{"name":"Sala A"}""").andExpect(status().isCreated)

        authenticateAs("ROLE_MUSICIAN")

        mvc.perform(get("/rehearsal-locations")).andExpect(status().isOk)

        create("""{"name":"Sala Músico"}""")
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.status").value(403))

        mvc.perform(
            put("/rehearsal-locations/1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Sala Músico"}""")
        ).andExpect(status().isForbidden)

        assertEquals(0L, countVenues("Sala Músico"), "a denied write stores nothing")
        assertEquals(1L, countVenues("Sala A"), "and does not touch what the caller could read")
    }

    @Test
    fun `the item location catalog answers as before and shares no row with the venue catalog`() {
        jdbc.update("INSERT INTO location (id, name, active) VALUES (?, ?, true)", ITEM_LOCATION_ID, "Almacén")
        create("""{"name":"Sala A"}""").andExpect(status().isCreated)
        entityManager.flush()

        val result = catalogMvc.perform(get("/locations")).andExpect(status().isOk).andReturn()
        val entries: List<CatalogEntryResponse> =
            jacksonObjectMapper().findAndRegisterModules().readValue(result.response.contentAsString)

        val stored = entries.single { it.id == ITEM_LOCATION_ID }
        assertEquals(
            CatalogEntryResponse(id = ITEM_LOCATION_ID, name = "Almacén", active = true, protected = false),
            stored,
            "an item location still answers id, name and active, and nothing else"
        )
        assertTrue(
            entries.none { it.name == "Sala A" },
            "no rehearsal venue leaks into the item catalog; it listed ${entries.map { it.name }}"
        )
        assertEquals(0L, pointColumnCount("location"), "the item catalog gained no coordinates")
        assertEquals(0L, rehearsalColumnsIn("location"), "the item catalog schema is untouched")
    }

    private fun create(json: String): ResultActions = mvc.perform(
        post("/rehearsal-locations").contentType(MediaType.APPLICATION_JSON).content(json)
    )

    private fun listedVenues(): List<JsonNode> {
        val result = mvc.perform(get("/rehearsal-locations")).andExpect(status().isOk).andReturn()
        return body(result).toList()
    }

    private fun body(result: org.springframework.test.web.servlet.MvcResult): JsonNode =
        jacksonObjectMapper().readTree(result.response.contentAsString)

    private fun authenticateAs(role: String) {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "venue-caller",
            null,
            listOf(SimpleGrantedAuthority(role))
        )
    }

    /**
     * No test here counts the whole table: the suite runs against a database that also holds real
     * rehearsals and venues, so "the table is empty" is only true on a machine nobody uses. Every
     * assertion counts what the case itself named or created.
     */
    private fun countBlankNamedVenues(): Long = jdbc.queryForObject(
        "SELECT count(*) FROM rehearsal_location WHERE trim(name) = ''",
        Long::class.java
    )!!

    private fun countVenues(name: String): Long = jdbc.queryForObject(
        "SELECT count(*) FROM rehearsal_location WHERE name = ?",
        Long::class.java,
        name
    )!!

    private fun pointColumnCount(table: String): Long = jdbc.queryForObject(
        "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'public' " +
            "AND table_name = ? AND column_name = 'point'",
        Long::class.java,
        table
    )!!

    private fun rehearsalColumnsIn(table: String): Long = jdbc.queryForObject(
        "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'public' " +
            "AND table_name = ? AND column_name = 'location_id'",
        Long::class.java,
        table
    )!!

    private companion object {
        const val UNKNOWN_ID = 999_999L
        const val ITEM_LOCATION_ID = 990_001L
    }
}
