package com.treintaytres.user.models

import com.treintaytres.shared.types.EnumBdType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.SequenceGenerator
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import jakarta.persistence.Transient
import org.hibernate.annotations.ColumnDefault
import org.hibernate.annotations.CreationTimestamp
import org.hibernate.annotations.Type
import org.hibernate.annotations.UpdateTimestamp
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.userdetails.UserDetails
import java.time.Instant

@Entity
@Table(name = "\"user\"")
class User: UserDetails {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "user_id_gen")
    @SequenceGenerator(name = "user_id_gen", sequenceName = "user_id_seq", allocationSize = 1)
    @Column(name = "id", nullable = false)
    var id: Long? = null

    @Column(name = "email", unique = true, nullable = false)
    var email: String? = null

    @Column(name = "password", nullable = false)
    var pass: String? = null

    @Enumerated(EnumType.STRING)
    @Type(EnumBdType.RoleUserType::class)
    @Column(name = "role", nullable = false, columnDefinition = "role")
    var role: Role = Role.ADMIN

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    lateinit var createdAt: Instant

    @UpdateTimestamp
    @Column(name = "update_at")
    lateinit var updateAt: Instant

    @ColumnDefault("true")
    @Column(name = "active", nullable = false)
    var active: Boolean = false

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id")
    lateinit var person: Person


    override fun getAuthorities(): Collection<GrantedAuthority> = listOf(
        SimpleGrantedAuthority("ROLE_${role.name}")
    )

    override fun getPassword(): String? {
        return pass
    }

    override fun getUsername(): String {
        return email!!
    }

    override fun isAccountNonExpired(): Boolean = true

    override fun isAccountNonLocked(): Boolean = true

    override fun isCredentialsNonExpired(): Boolean = true

    override fun isEnabled(): Boolean = true

    fun isAdmin() = role == Role.ADMIN

    fun personOrNull(): Person? = if (this::person.isInitialized) person else null

    @get:Transient
    val name: String
        get() = personOrNull()?.fullName ?: email.orEmpty()

    fun acronym(): String {
        val fullName = personOrNull()?.fullName?.trim().orEmpty()
        if (fullName.isBlank()) return email?.take(2)?.uppercase().orEmpty()

        return fullName.split(Regex("\\s+"))
            .mapNotNull { it.firstOrNull() }
            .take(2)
            .joinToString("")
            .uppercase()
    }

}
