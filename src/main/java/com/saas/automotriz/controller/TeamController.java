package com.saas.automotriz.controller;

import com.saas.automotriz.dto.InvitationDTO;
import com.saas.automotriz.dto.TeamMemberDTO;
import com.saas.automotriz.model.BusinessInvitation;
import com.saas.automotriz.model.BusinessMember;
import com.saas.automotriz.model.BusinessRole;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.request.ChangeMemberRoleRequest;
import com.saas.automotriz.request.InviteMemberRequest;
import com.saas.automotriz.security.BusinessAccessGuard;
import com.saas.automotriz.service.MembershipService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Gestión del equipo de una empresa (E2 - Multiempresa).
 * El acceso de plataforma (EMPRESA) lo exige {@code SecurityConfig}; aquí se exige además
 * pertenencia y rol interno ADMIN_EMPRESA, y se opera siempre sobre la empresa del que llama
 * (resuelta desde su membresía), nunca sobre un id arbitrario → cierra el riesgo de cruce (A01).
 */
@RestController
@RequestMapping("/api/team")
@RequiredArgsConstructor
public class TeamController {

    private final BusinessAccessGuard accessGuard;
    private final MembershipService membershipService;
    private final BusinessRepository businessRepository;

    @GetMapping("/members")
    public List<TeamMemberDTO> listMembers(@AuthenticationPrincipal User user) {
        Long businessId = requireAdminBusiness(user);
        Long ownerId = ownerIdOf(businessId);
        return membershipService.listMembers(businessId).stream()
                .map(member -> toDto(member, ownerId))
                .toList();
    }

    @GetMapping("/invitations")
    public List<InvitationDTO> listInvitations(@AuthenticationPrincipal User user) {
        Long businessId = requireAdminBusiness(user);
        return membershipService.listInvitations(businessId).stream()
                .map(this::toDto)
                .toList();
    }

    @PostMapping("/invitations")
    public ResponseEntity<InvitationDTO> invite(@AuthenticationPrincipal User user,
                                                @Valid @RequestBody InviteMemberRequest request) {
        Long businessId = requireAdminBusiness(user);
        BusinessInvitation invitation = membershipService.invite(businessId, request.getEmail(), request.getRole());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(invitation));
    }

    @DeleteMapping("/invitations/{invitationId}")
    public ResponseEntity<Void> revokeInvitation(@AuthenticationPrincipal User user,
                                                 @PathVariable Long invitationId) {
        Long businessId = requireAdminBusiness(user);
        membershipService.revokeInvitation(businessId, invitationId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/members/{userId}/role")
    public ResponseEntity<Void> changeRole(@AuthenticationPrincipal User user,
                                           @PathVariable Long userId,
                                           @Valid @RequestBody ChangeMemberRoleRequest request) {
        Long businessId = requireAdminBusiness(user);
        membershipService.changeMemberRole(businessId, userId, request.getRole());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/members/{userId}")
    public ResponseEntity<Void> removeMember(@AuthenticationPrincipal User user,
                                             @PathVariable Long userId) {
        Long businessId = requireAdminBusiness(user);
        membershipService.removeMember(businessId, userId);
        return ResponseEntity.noContent().build();
    }

    /** Resuelve la empresa activa del usuario y exige que sea ADMIN_EMPRESA en ella. */
    private Long requireAdminBusiness(User user) {
        Long businessId = accessGuard.requireActiveBusinessId(user);
        accessGuard.requireRole(user, businessId, BusinessRole.ADMIN_EMPRESA);
        return businessId;
    }

    private Long ownerIdOf(Long businessId) {
        return businessRepository.findById(businessId)
                .map(business -> business.getOwner() != null ? business.getOwner().getId() : null)
                .orElse(null);
    }

    private TeamMemberDTO toDto(BusinessMember member, Long ownerId) {
        User memberUser = member.getUser();
        boolean isOwner = ownerId != null && ownerId.equals(memberUser.getId());
        return new TeamMemberDTO(
                memberUser.getId(),
                memberUser.getName(),
                memberUser.getEmail(),
                member.getRole(),
                member.getStatus(),
                isOwner);
    }

    private InvitationDTO toDto(BusinessInvitation invitation) {
        return new InvitationDTO(
                invitation.getId(),
                invitation.getEmail(),
                invitation.getRole(),
                invitation.getStatus(),
                invitation.getExpiresAt());
    }
}
