package com.treintaytres.shared.types

import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.models.Status
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.MemberResponse
import com.treintaytres.rehearsal.models.State
import com.treintaytres.user.models.Role
import org.hibernate.type.descriptor.WrapperOptions
import org.hibernate.usertype.UserType
import java.io.Serializable
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

sealed class EnumBdType<T : Enum<T>>(private val enumClass: Class<T>) : UserType<T> {

    override fun getSqlType(): Int = Types.OTHER
    override fun returnedClass() = enumClass
    override fun equals(a: T?, b: T?) = a == b
    override fun hashCode(a: T?) = a?.hashCode() ?: 0
    override fun isMutable() = false
    override fun deepCopy(value: T?) = value
    override fun disassemble(value: T?): Serializable? = value as? Serializable
    override fun assemble(cached: Serializable?, owner: Any?) = cached?.let { enumClass.cast(it) }

    override fun nullSafeGet(rs: ResultSet?, position: Int, options: WrapperOptions): T? {
        val obj = rs?.getString(position) ?: return null
        return java.lang.Enum.valueOf(enumClass, obj)
    }

    override fun nullSafeSet(st: PreparedStatement, value: T?, index: Int, options: WrapperOptions) {
        if (value == null) st.setNull(index, Types.OTHER)
        else st.setObject(index, value.name, Types.OTHER)
    }

    class RoleUserType : EnumBdType<Role>(Role::class.java)
    class MemberResponseUserType : EnumBdType<MemberResponse>(MemberResponse::class.java)
    class AttendanceUserType : EnumBdType<Attendance>(Attendance::class.java)
    class StateUserType : EnumBdType<State>(State::class.java)
    class StatusItemType: EnumBdType<Status>(Status::class.java)
    class ItemCategoryType: EnumBdType<ItemCategory>(ItemCategory::class.java)
}