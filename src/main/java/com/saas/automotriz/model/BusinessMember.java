package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Pertenencia de un {@link User} a una {@link Business} con un {@link BusinessRole} (E2 - Multiempresa).
 * Permite que una empresa tenga varios usuarios con distintos roles internos, en lugar
 * del modelo anterior de un único {@code owner} por empresa.
 */
@Data
@Entity
@Table(
    name = "business_members",
    uniqueConstraints = @UniqueConstraint(name = "uk_business_member", columnNames = {"business_id", "user_id"}),
    indexes = {
        @Index(name = "idx_business_member_business", columnList = "business_id"),
        @Index(name = "idx_business_member_user", columnList = "user_id")
    }
)
public class BusinessMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private BusinessRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BusinessMemberStatus status = BusinessMemberStatus.ACTIVE;

    @CreationTimestamp
    private LocalDateTime createdAt;
}
