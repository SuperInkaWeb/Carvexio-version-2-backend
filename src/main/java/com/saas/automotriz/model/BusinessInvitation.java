package com.saas.automotriz.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Invitación para que un usuario (identificado por email) se una a una empresa con un rol
 * interno concreto (E2). El {@code token} es aleatorio, de un solo uso y con expiración.
 */
@Data
@Entity
@Table(
    name = "business_invitations",
    indexes = {
        @Index(name = "idx_invitation_business", columnList = "business_id"),
        @Index(name = "idx_invitation_token", columnList = "token")
    }
)
public class BusinessInvitation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "business_id", nullable = false)
    private Business business;

    @Column(nullable = false)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private BusinessRole role;

    @Column(nullable = false, unique = true, length = 64)
    private String token;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BusinessInvitationStatus status = BusinessInvitationStatus.PENDING;

    @Column(nullable = false)
    private LocalDateTime expiresAt;

    @CreationTimestamp
    private LocalDateTime createdAt;
}
