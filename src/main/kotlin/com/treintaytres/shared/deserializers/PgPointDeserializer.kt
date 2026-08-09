package com.treintaytres.shared.deserializers

import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.JsonNode
import org.postgresql.geometric.PGpoint

class PgPointDeserializer : JsonDeserializer<PGpoint>() {
    override fun deserialize(
        p: JsonParser,
        ctxt: DeserializationContext?,
    ): PGpoint {
        val node = p.readValueAsTree<JsonNode>()
        val x = node.get("x")?.asDouble() ?: throw IllegalArgumentException("Missing x coordinate")
        val y = node.get("y")?.asDouble() ?: throw IllegalArgumentException("Missing y coordinate")
        return PGpoint(x, y)
    }
}