package com.saas.automotriz.controller;

import com.saas.automotriz.request.UpdateProfileRequest;
import com.saas.automotriz.dto.UserDTO;
import com.saas.automotriz.model.Role;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.UserRepository;
import com.saas.automotriz.service.Auth0ManagementService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private static final Set<String> SELF_ASSIGNABLE_ROLES = Set.of("CLIENTE", "EMPRESA");
    private static final Set<String> CONFIGURED_ROLE_CLAIMS = Set.of("ADMIN", "CLIENTE", "EMPRESA");

    private final UserRepository userRepository;
    private final Auth0ManagementService auth0ManagementService;

    @GetMapping("/me")
    public ResponseEntity<UserDTO> getProfile(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(toDto(user));
    }

    @PutMapping("/me")
    public ResponseEntity<UserDTO> updateProfile(@AuthenticationPrincipal User user,
            @RequestBody UpdateProfileRequest request) {
        if (request.getName() != null)
            user.setName(request.getName());
        if (request.getPhone() != null)
            user.setPhone(request.getPhone());

        User updated = userRepository.save(user);
        return ResponseEntity.ok(toDto(updated));
    }

    /**
     * Seleccion de rol en el onboarding. Self-service y por unica vez:
     * solo se permite mientras el token del usuario aun no tenga un rol configurado.
     * La escritura se hace primero en Auth0 (fuente de verdad); si falla, la BD no se toca.
     */
    @PutMapping("/me/role")
    public ResponseEntity<?> setOwnRole(@AuthenticationPrincipal User user,
            Authentication authentication,
            @RequestParam String role) {
        String normalizedRole = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);

        if (!SELF_ASSIGNABLE_ROLES.contains(normalizedRole)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Rol no valido"));
        }

        if (hasConfiguredRole(authentication)) {
            return ResponseEntity.status(409).body(Map.of("error", "El rol de la cuenta ya fue configurado"));
        }

        boolean synced = auth0ManagementService.updateUserRoleInAuth0(user.getEmail(), normalizedRole);
        if (!synced) {
            return ResponseEntity.status(502)
                    .body(Map.of("error", "No se pudo completar la configuracion de la cuenta"));
        }

        user.setRole(Role.valueOf(normalizedRole));
        User updated = userRepository.save(user);
        return ResponseEntity.ok(toDto(updated));
    }

    private boolean hasConfiguredRole(Authentication authentication) {
        if (authentication == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(java.util.Objects::nonNull)
                .map(authority -> authority.toUpperCase(Locale.ROOT))
                .anyMatch(CONFIGURED_ROLE_CLAIMS::contains);
    }

    private UserDTO toDto(User user) {
        UserDTO dto = new UserDTO();
        dto.setId(user.getId());
        dto.setName(user.getName());
        dto.setEmail(user.getEmail());
        dto.setPhone(user.getPhone());
        dto.setRole(user.getRole().name());
        return dto;
    }
}
