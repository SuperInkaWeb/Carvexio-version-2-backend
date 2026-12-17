package com.saas.automotriz.security;

import com.saas.automotriz.model.BusinessMember;
import com.saas.automotriz.model.BusinessRole;
import com.saas.automotriz.model.User;
import com.saas.automotriz.service.MembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Guard de autorización multiempresa (E2).
 *
 * <p>Complementa a {@code hasAuthority("EMPRESA")} de {@code SecurityConfig}: aquella solo
 * comprueba que el usuario tenga rol de plataforma EMPRESA, pero NO que el recurso pertenezca
 * a su empresa. Este guard verifica la pertenencia (y, opcionalmente, el rol interno) antes de
 * operar sobre datos de una empresa, cerrando el riesgo de acceso entre empresas (OWASP A01).
 */
@Component
@RequiredArgsConstructor
public class BusinessAccessGuard {

    private final MembershipService membershipService;

    /** Exige que el usuario pertenezca a la empresa indicada; devuelve su membresía. */
    public BusinessMember requireMember(User user, Long businessId) {
        return membershipService.membershipFor(user, businessId)
                .orElseThrow(() -> new AccessDeniedException("No perteneces a esta empresa"));
    }

    /** Exige pertenencia y que el rol interno esté entre los permitidos. */
    public BusinessMember requireRole(User user, Long businessId, BusinessRole... allowedRoles) {
        BusinessMember membership = requireMember(user, businessId);
        if (allowedRoles != null && allowedRoles.length > 0) {
            boolean allowed = Arrays.stream(allowedRoles).anyMatch(role -> role == membership.getRole());
            if (!allowed) {
                throw new AccessDeniedException("Tu rol no permite esta operación");
            }
        }
        return membership;
    }

    /** Empresa activa del usuario; útil para endpoints "me" que no reciben businessId explícito. */
    public Long requireActiveBusinessId(User user) {
        return membershipService.resolveActiveMembership(user)
                .map(membership -> membership.getBusiness().getId())
                .orElseThrow(() -> new AccessDeniedException("No tienes una empresa asociada"));
    }
}
