package com.saas.automotriz.request;

import com.saas.automotriz.model.BusinessRole;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** Petición para cambiar el rol interno de un miembro de la empresa (E2). */
@Data
public class ChangeMemberRoleRequest {

    @NotNull
    private BusinessRole role;
}
