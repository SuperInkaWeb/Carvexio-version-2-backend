package com.saas.automotriz.dto;

import com.saas.automotriz.model.BusinessMemberStatus;
import com.saas.automotriz.model.BusinessRole;
import lombok.AllArgsConstructor;
import lombok.Data;

/** Miembro de una empresa, para el panel de equipo (E2). */
@Data
@AllArgsConstructor
public class TeamMemberDTO {
    private Long userId;
    private String name;
    private String email;
    private BusinessRole role;
    private BusinessMemberStatus status;
    private boolean owner;
}
