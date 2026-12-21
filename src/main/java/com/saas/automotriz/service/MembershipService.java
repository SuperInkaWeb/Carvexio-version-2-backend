package com.saas.automotriz.service;

import com.saas.automotriz.model.*;
import com.saas.automotriz.repository.BusinessInvitationRepository;
import com.saas.automotriz.repository.BusinessMemberRepository;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Resuelve y administra la pertenencia de usuarios a sus empresas (E2 - Multiempresa).
 *
 * <p>La autorización (rol de plataforma EMPRESA y rol interno ADMIN_EMPRESA) se aplica en el
 * controlador mediante {@code BusinessAccessGuard}; este servicio asume que el {@code businessId}
 * ya fue autorizado y se ocupa de la lógica y las invariantes de negocio.
 *
 * <p>Compatibilidad: mientras existan empresas con el modelo antiguo de {@code owner} único sin
 * fila en {@code business_members}, el owner se trata como {@link BusinessRole#ADMIN_EMPRESA}
 * mediante una membresía sintetizada (no persistida). El backfill de la migración V2 cubre los
 * datos existentes; {@link #ensureOwnerMembership(Long)} persiste al owner cuando se opera sobre
 * el equipo, para que aparezca y sea gestionable.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class MembershipService {

    private static final int INVITATION_TTL_DAYS = 7;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final BusinessMemberRepository memberRepository;
    private final BusinessInvitationRepository invitationRepository;
    private final BusinessRepository businessRepository;
    private final UserRepository userRepository;
    private final Auth0ManagementService auth0ManagementService;
    private final EmailService emailService;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    // ---------------------------------------------------------------------
    // Resolución de membresía (usado por el guard de autorización)
    // ---------------------------------------------------------------------

    /** Membresías activas del usuario (con fallback al owner si aún no tiene fila). */
    @Transactional(readOnly = true)
    public List<BusinessMember> findActiveMemberships(User user) {
        List<BusinessMember> members =
                memberRepository.findByUser_IdAndStatus(user.getId(), BusinessMemberStatus.ACTIVE);
        if (!members.isEmpty()) {
            return members;
        }
        return businessRepository.findByOwnerId(user.getId())
                .map(business -> List.of(synthesizeOwnerMembership(business, user)))
                .orElseGet(List::of);
    }

    /** Empresa activa del usuario (la primera membresía activa), si tiene alguna. */
    @Transactional(readOnly = true)
    public Optional<BusinessMember> resolveActiveMembership(User user) {
        List<BusinessMember> memberships = findActiveMemberships(user);
        return memberships.isEmpty() ? Optional.empty() : Optional.of(memberships.get(0));
    }

    /** Membresía activa del usuario en una empresa concreta (con fallback al owner). */
    @Transactional(readOnly = true)
    public Optional<BusinessMember> membershipFor(User user, Long businessId) {
        Optional<BusinessMember> stored = memberRepository
                .findByBusiness_IdAndUser_Id(businessId, user.getId())
                .filter(member -> member.getStatus() == BusinessMemberStatus.ACTIVE);
        if (stored.isPresent()) {
            return stored;
        }
        return businessRepository.findByOwnerId(user.getId())
                .filter(business -> business.getId().equals(businessId))
                .map(business -> synthesizeOwnerMembership(business, user));
    }

    // ---------------------------------------------------------------------
    // Administración del equipo (panel de empresa)
    // ---------------------------------------------------------------------

    /** Miembros de una empresa (persiste primero al owner si aún no tenía fila). */
    @Transactional
    public List<BusinessMember> listMembers(Long businessId) {
        ensureOwnerMembership(businessId);
        return memberRepository.findByBusiness_Id(businessId);
    }

    /** Invitaciones de una empresa. */
    @Transactional(readOnly = true)
    public List<BusinessInvitation> listInvitations(Long businessId) {
        return invitationRepository.findByBusiness_Id(businessId);
    }

    /** Crea una invitación para un email con un rol interno. */
    @Transactional
    public BusinessInvitation invite(Long businessId, String email, BusinessRole role) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Empresa no encontrada"));

        userRepository.findFirstByEmailIgnoreCase(normalizedEmail).ifPresent(existing -> {
            if (memberRepository.existsByBusiness_IdAndUser_Id(businessId, existing.getId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese usuario ya pertenece a la empresa");
            }
        });
        invitationRepository
                .findByBusiness_IdAndEmailIgnoreCaseAndStatus(businessId, normalizedEmail, BusinessInvitationStatus.PENDING)
                .ifPresent(pending -> {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya hay una invitación pendiente para ese email");
                });

        BusinessInvitation invitation = new BusinessInvitation();
        invitation.setBusiness(business);
        invitation.setEmail(normalizedEmail);
        invitation.setRole(role);
        invitation.setToken(generateToken());
        invitation.setStatus(BusinessInvitationStatus.PENDING);
        invitation.setExpiresAt(LocalDateTime.now().plusDays(INVITATION_TTL_DAYS));
        BusinessInvitation saved = invitationRepository.save(invitation);

        // El invitado recibe el token por correo, con el link de aceptación al frontend.
        // Un fallo de correo no invalida la invitación (queda PENDING y se puede reenviar).
        sendInvitationEmail(saved, business.getName());
        return saved;
    }

    /** Correo con el link de aceptación para el invitado. El token viaja solo en este correo. */
    private void sendInvitationEmail(BusinessInvitation invitation, String businessName) {
        String base = frontendUrl == null ? "" : frontendUrl.replaceAll("/+$", "");
        String acceptUrl = base + "/invitaciones/aceptar?token=" + invitation.getToken();
        String subject = "Te invitaron a unirte a " + businessName + " en Carvexio";
        String html = "<p>Hola,</p>"
                + "<p>Has sido invitado a unirte a <strong>" + businessName + "</strong> en Carvexio "
                + "con el rol <strong>" + invitation.getRole().name() + "</strong>.</p>"
                + "<p>Para aceptar la invitación, haz clic en el siguiente enlace:</p>"
                + "<p><a href=\"" + acceptUrl + "\">Aceptar invitación</a></p>"
                + "<p>Este enlace vence el " + invitation.getExpiresAt().toLocalDate() + ".</p>";
        try {
            emailService.sendHtmlEmail(invitation.getEmail(), subject, html);
        } catch (Exception e) {
            log.warn("No se pudo enviar el correo de invitación a {}: {}", invitation.getEmail(), e.getMessage());
        }
    }

    /** Revoca una invitación de la empresa (verifica que le pertenezca: anti cross-tenant). */
    @Transactional
    public void revokeInvitation(Long businessId, Long invitationId) {
        BusinessInvitation invitation = invitationRepository.findById(invitationId)
                .filter(inv -> inv.getBusiness().getId().equals(businessId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invitación no encontrada"));
        invitation.setStatus(BusinessInvitationStatus.REVOKED);
        invitationRepository.save(invitation);
    }

    /** Cambia el rol interno de un miembro (no se puede tocar al dueño de la empresa). */
    @Transactional
    public BusinessMember changeMemberRole(Long businessId, Long targetUserId, BusinessRole newRole) {
        assertNotOwner(businessId, targetUserId, "No se puede cambiar el rol del dueño de la empresa");
        BusinessMember member = memberRepository.findByBusiness_IdAndUser_Id(businessId, targetUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "El usuario no es miembro de la empresa"));
        member.setRole(newRole);
        return memberRepository.save(member);
    }

    /** Quita a un miembro de la empresa (no se puede quitar al dueño). */
    @Transactional
    public void removeMember(Long businessId, Long targetUserId) {
        assertNotOwner(businessId, targetUserId, "No se puede quitar al dueño de la empresa");
        BusinessMember member = memberRepository.findByBusiness_IdAndUser_Id(businessId, targetUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "El usuario no es miembro de la empresa"));
        memberRepository.delete(member);
    }

    /**
     * El usuario autenticado acepta una invitación mediante su token: se crea su membresía activa
     * y se eleva su rol global de plataforma a EMPRESA (local + Auth0), para que pueda acceder al
     * panel de empresa. El cambio en Auth0 se refleja al renovar el token (nuevo login).
     */
    @Transactional
    public BusinessMember acceptInvitation(User user, String token) {
        BusinessInvitation invitation = invitationRepository.findByToken(token)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invitación no válida"));

        if (invitation.getStatus() != BusinessInvitationStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La invitación ya no está disponible");
        }
        if (invitation.getExpiresAt().isBefore(LocalDateTime.now())) {
            invitation.setStatus(BusinessInvitationStatus.EXPIRED);
            invitationRepository.save(invitation);
            throw new ResponseStatusException(HttpStatus.GONE, "La invitación ha expirado");
        }
        if (!invitation.getEmail().equalsIgnoreCase(user.getEmail())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La invitación no corresponde a tu cuenta");
        }

        Long businessId = invitation.getBusiness().getId();
        BusinessMember member = memberRepository.findByBusiness_IdAndUser_Id(businessId, user.getId())
                .orElseGet(BusinessMember::new);
        member.setBusiness(invitation.getBusiness());
        member.setUser(user);
        member.setRole(invitation.getRole());
        member.setStatus(BusinessMemberStatus.ACTIVE);
        memberRepository.save(member);

        invitation.setStatus(BusinessInvitationStatus.ACCEPTED);
        invitationRepository.save(invitation);

        elevateToBusinessRole(user);
        return member;
    }

    /** Persiste al owner como ADMIN_EMPRESA si todavía no tiene fila (self-heal idempotente). */
    @Transactional
    public void ensureOwnerMembership(Long businessId) {
        Business business = businessRepository.findById(businessId).orElse(null);
        if (business == null || business.getOwner() == null) {
            return;
        }
        Long ownerId = business.getOwner().getId();
        if (!memberRepository.existsByBusiness_IdAndUser_Id(businessId, ownerId)) {
            BusinessMember owner = new BusinessMember();
            owner.setBusiness(business);
            owner.setUser(business.getOwner());
            owner.setRole(BusinessRole.ADMIN_EMPRESA);
            owner.setStatus(BusinessMemberStatus.ACTIVE);
            memberRepository.save(owner);
        }
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private void assertNotOwner(Long businessId, Long targetUserId, String message) {
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Empresa no encontrada"));
        if (business.getOwner() != null && business.getOwner().getId().equals(targetUserId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, message);
        }
    }

    private void elevateToBusinessRole(User user) {
        if (user.getRole() != Role.EMPRESA) {
            user.setRole(Role.EMPRESA);
            userRepository.save(user);
        }
        auth0ManagementService.updateUserRoleInAuth0(user.getEmail(), Role.EMPRESA.name());
    }

    private BusinessMember synthesizeOwnerMembership(Business business, User owner) {
        BusinessMember membership = new BusinessMember();
        membership.setBusiness(business);
        membership.setUser(owner);
        membership.setRole(BusinessRole.ADMIN_EMPRESA);
        membership.setStatus(BusinessMemberStatus.ACTIVE);
        return membership;
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
