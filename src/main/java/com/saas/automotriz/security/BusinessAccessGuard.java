package com.saas.automotriz.security;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.BusinessMember;
import com.saas.automotriz.model.BusinessRole;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.service.MembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Guard de autorización multiempresa (E2).
 *
 * <p>Complementa a {@code hasAuthority("EMPRESA")} de {@code SecurityConfig}: aquella solo
 * comprueba el rol de plataforma, pero no que el recurso pertenezca a la empresa del que llama
 * ni qué rol interno tiene. Aquí se resuelve la empresa del usuario (dueño o miembro) y se exige
 * el rol interno adecuado, cerrando el acceso entre empresas (OWASP A01) y aplicando least-privilege.
 *
 * <p><b>Matriz de permisos (E2 - Rebanada C):</b> es la única fuente de verdad de "qué rol puede
 * operar en qué módulo". Para cambiar la política, edita las constantes {@code *_ROLES} de abajo.
 * La granularidad aún más fina (por acción concreta) corresponde a cada épica de módulo.
 */
@Component
@RequiredArgsConstructor
public class BusinessAccessGuard {

    private final MembershipService membershipService;
    private final BusinessRepository businessRepository;

    // ---- Matriz de permisos por módulo (única fuente de verdad) ----
    private static final BusinessRole[] INVENTORY_ROLES =
            {BusinessRole.ADMIN_EMPRESA, BusinessRole.ALMACENERO};
    private static final BusinessRole[] SERVICE_CATALOG_ROLES =
            {BusinessRole.ADMIN_EMPRESA, BusinessRole.TECNICO};
    private static final BusinessRole[] SALES_ROLES =
            {BusinessRole.ADMIN_EMPRESA, BusinessRole.VENDEDOR, BusinessRole.CAJERO};
    private static final BusinessRole[] PAYMENT_ROLES =
            {BusinessRole.ADMIN_EMPRESA, BusinessRole.CAJERO};
    private static final BusinessRole[] APPOINTMENT_ROLES =
            {BusinessRole.ADMIN_EMPRESA, BusinessRole.TECNICO, BusinessRole.VENDEDOR};
    private static final BusinessRole[] WORK_ORDER_ROLES =
            {BusinessRole.ADMIN_EMPRESA, BusinessRole.TECNICO, BusinessRole.VENDEDOR};
    private static final BusinessRole[] CRM_ROLES =
            {BusinessRole.ADMIN_EMPRESA, BusinessRole.VENDEDOR};
    private static final BusinessRole[] REPORTS_ROLES =
            {BusinessRole.ADMIN_EMPRESA};
    private static final BusinessRole[] BUSINESS_ADMIN_ROLES =
            {BusinessRole.ADMIN_EMPRESA};

    // ---- API por módulo: resuelve la empresa del que llama y exige el rol adecuado ----

    public Business requireInventory(User user)      { return requireActiveBusiness(user, INVENTORY_ROLES); }
    public Business requireServiceCatalog(User user) { return requireActiveBusiness(user, SERVICE_CATALOG_ROLES); }
    public Business requireSales(User user)          { return requireActiveBusiness(user, SALES_ROLES); }
    public Business requirePayments(User user)       { return requireActiveBusiness(user, PAYMENT_ROLES); }
    public Business requireAppointments(User user)   { return requireActiveBusiness(user, APPOINTMENT_ROLES); }
    public Business requireWorkOrders(User user)     { return requireActiveBusiness(user, WORK_ORDER_ROLES); }
    public Business requireCrm(User user)            { return requireActiveBusiness(user, CRM_ROLES); }
    public Business requireReports(User user)        { return requireActiveBusiness(user, REPORTS_ROLES); }
    public Business requireBusinessAdmin(User user)  { return requireActiveBusiness(user, BUSINESS_ADMIN_ROLES); }

    // ---- Primitivas reutilizables ----

    /** Resuelve la empresa activa del usuario y exige que su rol interno esté entre los permitidos. */
    public Business requireActiveBusiness(User user, BusinessRole... allowedRoles) {
        BusinessMember membership = membershipService.resolveActiveMembership(user)
                .orElseThrow(() -> new AccessDeniedException("No tienes una empresa asociada"));
        if (allowedRoles != null && allowedRoles.length > 0
                && Arrays.stream(allowedRoles).noneMatch(role -> role == membership.getRole())) {
            throw new AccessDeniedException("Tu rol no permite esta operación");
        }
        Long businessId = membership.getBusiness().getId();
        return businessRepository.findById(businessId)
                .orElseThrow(() -> new AccessDeniedException("Empresa no encontrada"));
    }

    /** Verifica que un recurso pertenezca a la empresa del que llama (anti cross-tenant). */
    public void requireSameBusiness(Business myBusiness, Long resourceBusinessId) {
        if (resourceBusinessId == null || !resourceBusinessId.equals(myBusiness.getId())) {
            throw new AccessDeniedException("El recurso no pertenece a tu empresa");
        }
    }

    /** Exige que el usuario pertenezca a la empresa indicada; devuelve su membresía. */
    public BusinessMember requireMember(User user, Long businessId) {
        return membershipService.membershipFor(user, businessId)
                .orElseThrow(() -> new AccessDeniedException("No perteneces a esta empresa"));
    }

    /** Exige pertenencia y que el rol interno esté entre los permitidos. */
    public BusinessMember requireRole(User user, Long businessId, BusinessRole... allowedRoles) {
        BusinessMember membership = requireMember(user, businessId);
        if (allowedRoles != null && allowedRoles.length > 0
                && Arrays.stream(allowedRoles).noneMatch(role -> role == membership.getRole())) {
            throw new AccessDeniedException("Tu rol no permite esta operación");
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
