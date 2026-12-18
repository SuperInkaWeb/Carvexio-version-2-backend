package com.saas.automotriz.dto;

import com.saas.automotriz.model.BusinessInvitationStatus;
import com.saas.automotriz.model.BusinessRole;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;

/** Invitación a unirse a una empresa, para el panel de equipo (E2). */
@Data
@AllArgsConstructor
public class InvitationDTO {
    private Long id;
    private String email;
    private BusinessRole role;
    private BusinessInvitationStatus status;
    private LocalDateTime expiresAt;
}
