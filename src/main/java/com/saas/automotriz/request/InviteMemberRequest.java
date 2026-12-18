package com.saas.automotriz.request;

import com.saas.automotriz.model.BusinessRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** Petición para invitar a un usuario a la empresa con un rol interno (E2). */
@Data
public class InviteMemberRequest {

    @NotBlank
    @Email
    private String email;

    @NotNull
    private BusinessRole role;
}
