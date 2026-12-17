package com.saas.automotriz.controller;

import com.saas.automotriz.dto.TeamMemberDTO;
import com.saas.automotriz.model.BusinessMember;
import com.saas.automotriz.model.User;
import com.saas.automotriz.request.AcceptInvitationRequest;
import com.saas.automotriz.service.MembershipService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Aceptación de invitaciones (E2). Fuera de {@code /api/team/**} a propósito: el invitado puede
 * no tener aún rol de plataforma EMPRESA, por lo que este endpoint solo exige estar autenticado.
 */
@RestController
@RequestMapping("/api/invitations")
@RequiredArgsConstructor
public class InvitationController {

    private final MembershipService membershipService;

    @PostMapping("/accept")
    public ResponseEntity<TeamMemberDTO> accept(@AuthenticationPrincipal User user,
                                                @Valid @RequestBody AcceptInvitationRequest request) {
        BusinessMember member = membershipService.acceptInvitation(user, request.getToken());
        TeamMemberDTO result = new TeamMemberDTO(
                user.getId(),
                user.getName(),
                user.getEmail(),
                member.getRole(),
                member.getStatus(),
                false);
        return ResponseEntity.ok(result);
    }
}
