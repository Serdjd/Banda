package com.treintaytres.shared.types

import org.hibernate.engine.spi.SharedSessionContractImplementor
import org.hibernate.usertype.UserType
import org.postgresql.geometric.PGpoint
import java.io.Serializable
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

class PgPointUserType : UserType<PGpoint> {

    override fun getSqlType(): Int = Types.OTHER

    override fun returnedClass() = PGpoint::class.java

    override fun equals(p0: PGpoint?, p1: PGpoint?) = p0 == p1

    override fun hashCode(p0: PGpoint?) = p0?.hashCode() ?: 0

    override fun nullSafeGet(
        rs: ResultSet?,
        position: Int,
        session: SharedSessionContractImplementor?,
        owner: Any?,
    ): PGpoint? {
        val obj = rs?.getObject(position) ?: return null
        return obj as? PGpoint
    }

    override fun nullSafeSet(
        st: PreparedStatement,
        value: PGpoint?,
        index: Int,
        session: SharedSessionContractImplementor?,
    ) {
        if (value == null) {
            st.setNull(index, Types.OTHER)
        } else {
            st.setObject(index, value, Types.OTHER)
        }
    }

    override fun deepCopy(value: PGpoint?) = value?.let { PGpoint(it.x, it.y) }

    override fun isMutable() = false

    override fun disassemble(value: PGpoint?): Serializable? = value

    override fun assemble(cached: Serializable?, owner: Any?) = cached as? PGpoint
}