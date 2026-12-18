package com.saas.automotriz.service;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.User;
import com.saas.automotriz.security.BusinessAccessGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class BusinessService {

    private final BusinessAccessGuard accessGuard;

    /** Empresa activa del usuario autenticado (dueño o miembro). Membership-aware (E2). */
    public Business getCurrentBusiness() {
        User user = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return accessGuard.requireActiveBusiness(user);
    }
}
