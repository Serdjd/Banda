package com.treintaytres.shared.deserializers

import com.fasterxml.jackson.core.JsonGenerator
import com.fasterxml.jackson.databind.JsonSerializer
import com.fasterxml.jackson.databind.SerializerProvider
import org.postgresql.geometric.PGpoint

class PgPointSerializer : JsonSerializer<PGpoint>() {

    override fun serialize(
        value: PGpoint,
        gen: JsonGenerator,
        serializers: SerializerProvider?,
    ) {
        gen.writeStartObject()
        gen.writeNumberField("x", value.x)
        gen.writeNumberField("y", value.y)
        gen.writeEndObject()
    }
}