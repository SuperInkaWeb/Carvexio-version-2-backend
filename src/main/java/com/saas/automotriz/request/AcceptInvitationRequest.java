package com.saas.automotriz.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** Petición para aceptar una invitación mediante su token (E2). */
@Data
public class AcceptInvitationRequest {

    @NotBlank
    private String token;
}
