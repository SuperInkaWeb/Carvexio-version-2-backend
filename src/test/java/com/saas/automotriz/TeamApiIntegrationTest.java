package com.saas.automotriz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saas.automotriz.model.*;
import com.saas.automotriz.repository.BusinessInvitationRepository;
import com.saas.automotriz.repository.BusinessMemberRepository;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.repository.UserRepository;
import com.saas.automotriz.service.Auth0ManagementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Prueba en caliente de los endpoints de equipo (E2) contra un Postgres real (Testcontainers).
 * Solo se mockea el decodificador del token de Auth0 (para no llamar a red) y la sincronización
 * con Auth0; la autenticación se inyecta tal como lo haría el token ya validado.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class TeamApiIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @TestConfiguration
    static class TestBeans {
        // Evita la validación real de tokens (sin red). La autenticación se inyecta en cada request.
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> {
                throw new UnsupportedOperationException("JwtDecoder no usado en test");
            };
        }
    }

    @MockitoBean
    Auth0ManagementService auth0ManagementService;

    @MockitoBean
    com.saas.automotriz.service.EmailService emailService;

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository userRepository;
    @Autowired BusinessRepository businessRepository;
    @Autowired BusinessMemberRepository memberRepository;
    @Autowired BusinessInvitationRepository invitationRepository;

    private User owner;
    private User invitee;
    private User outsider;
    private Business business;

    @BeforeEach
    void setUp() {
        memberRepository.deleteAll();
        invitationRepository.deleteAll();
        businessRepository.deleteAll();
        userRepository.deleteAll();

        owner = newUser("owner@test.com", "Dueño", Role.EMPRESA);
        invitee = newUser("invitee@test.com", "Invitado", Role.CLIENTE);
        outsider = newUser("outsider@test.com", "Externo", Role.CLIENTE);

        business = new Business();
        business.setName("Taller Uno");
        business.setOwner(owner);
        business = businessRepository.save(business);
    }

    @Test
    void listMembers_devuelveAlDuenoYAutopersisteSuMembresia() throws Exception {
        mockMvc.perform(get("/api/team/members").with(as(owner, "EMPRESA")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].email").value("owner@test.com"))
                .andExpect(jsonPath("$[0].role").value("ADMIN_EMPRESA"))
                .andExpect(jsonPath("$[0].owner").value(true));

        // self-heal: el owner quedó persistido como miembro
        assertThat(memberRepository.findAll()).hasSize(1);
    }

    @Test
    void flujoCompleto_invitarAceptarCambiarRolQuitar() throws Exception {
        // invitar
        mockMvc.perform(post("/api/team/invitations").with(as(owner, "EMPRESA"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("email", "invitee@test.com", "role", "VENDEDOR")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("invitee@test.com"))
                .andExpect(jsonPath("$.role").value("VENDEDOR"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        String token = invitationRepository.findAll().get(0).getToken();

        // el token se entrega al invitado por correo (link de aceptación con el token)
        verify(emailService).sendHtmlEmail(eq("invitee@test.com"), anyString(), contains(token));

        // aceptar (como el invitado, aún sin rol EMPRESA)
        mockMvc.perform(post("/api/invitations/accept").with(as(invitee, "CLIENTE"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("token", token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("VENDEDOR"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // membresía creada + rol de plataforma elevado (local + Auth0)
        BusinessMember member = memberRepository
                .findByBusiness_IdAndUser_Id(businessId(), invitee.getId()).orElseThrow();
        assertThat(member.getRole()).isEqualTo(BusinessRole.VENDEDOR);
        assertThat(member.getStatus()).isEqualTo(BusinessMemberStatus.ACTIVE);
        assertThat(userRepository.findById(invitee.getId()).orElseThrow().getRole()).isEqualTo(Role.EMPRESA);
        verify(auth0ManagementService).updateUserRoleInAuth0(eq("invitee@test.com"), eq("EMPRESA"));

        // ahora el equipo tiene 2
        mockMvc.perform(get("/api/team/members").with(as(owner, "EMPRESA")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // cambiar rol
        mockMvc.perform(put("/api/team/members/" + invitee.getId() + "/role").with(as(owner, "EMPRESA"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("role", "CAJERO")))
                .andExpect(status().isNoContent());
        assertThat(memberRepository.findByBusiness_IdAndUser_Id(businessId(), invitee.getId())
                .orElseThrow().getRole()).isEqualTo(BusinessRole.CAJERO);

        // quitar
        mockMvc.perform(delete("/api/team/members/" + invitee.getId()).with(as(owner, "EMPRESA")))
                .andExpect(status().isNoContent());
        assertThat(memberRepository.findByBusiness_IdAndUser_Id(businessId(), invitee.getId())).isEmpty();
    }

    @Test
    void noSePuedeCambiarElRolDelDueno() throws Exception {
        mockMvc.perform(put("/api/team/members/" + owner.getId() + "/role").with(as(owner, "EMPRESA"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("role", "VENDEDOR")))
                .andExpect(status().isConflict());
    }

    @Test
    void aceptarConEmailQueNoCoincide_esProhibido() throws Exception {
        mockMvc.perform(post("/api/team/invitations").with(as(owner, "EMPRESA"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("email", "invitee@test.com", "role", "VENDEDOR")))
                .andExpect(status().isCreated());
        String token = invitationRepository.findAll().get(0).getToken();

        mockMvc.perform(post("/api/invitations/accept").with(as(outsider, "CLIENTE"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("token", token)))
                .andExpect(status().isForbidden());
    }

    @Test
    void usuarioSinEmpresa_noAccedeAlEquipo() throws Exception {
        mockMvc.perform(get("/api/team/members").with(as(outsider, "EMPRESA")))
                .andExpect(status().isForbidden());
    }

    @Test
    void sinAutoridadEmpresa_elMatcherBloquea() throws Exception {
        mockMvc.perform(get("/api/team/members").with(as(owner, "CLIENTE")))
                .andExpect(status().isForbidden());
    }

    // ---- Rebanada C: aislamiento por rol interno (opción B) ----

    @Test
    void miembroAlmacenero_accedeAlInventario_peroNoAVentas() throws Exception {
        addActiveMember(invitee, BusinessRole.ALMACENERO);

        mockMvc.perform(get("/api/inventory").with(as(invitee, "EMPRESA")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/orders/business").with(as(invitee, "EMPRESA")))
                .andExpect(status().isForbidden());
    }

    @Test
    void miembroVendedor_accedeAVentas_peroNoAlInventario() throws Exception {
        addActiveMember(invitee, BusinessRole.VENDEDOR);

        mockMvc.perform(get("/api/orders/business").with(as(invitee, "EMPRESA")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/inventory").with(as(invitee, "EMPRESA")))
                .andExpect(status().isForbidden());
    }

    @Test
    void duenoComoAdminEmpresa_accedeAInventarioYVentas() throws Exception {
        mockMvc.perform(get("/api/inventory").with(as(owner, "EMPRESA")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/orders/business").with(as(owner, "EMPRESA")))
                .andExpect(status().isOk());
    }

    @Test
    void miembroDeshabilitado_noResuelveEmpresa() throws Exception {
        BusinessMember member = new BusinessMember();
        member.setBusiness(business);
        member.setUser(invitee);
        member.setRole(BusinessRole.ADMIN_EMPRESA);
        member.setStatus(BusinessMemberStatus.DISABLED);
        memberRepository.save(member);

        mockMvc.perform(get("/api/inventory").with(as(invitee, "EMPRESA")))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private void addActiveMember(User user, BusinessRole role) {
        BusinessMember member = new BusinessMember();
        member.setBusiness(business);
        member.setUser(user);
        member.setRole(role);
        member.setStatus(BusinessMemberStatus.ACTIVE);
        memberRepository.save(member);
    }

    private User newUser(String email, String name, Role role) {
        User user = new User();
        user.setEmail(email);
        user.setName(name);
        user.setRole(role);
        return userRepository.save(user);
    }

    private Long businessId() {
        return businessRepository.findByOwnerId(owner.getId()).orElseThrow().getId();
    }

    private RequestPostProcessor as(User user, String... authorities) {
        var granted = List.of(authorities).stream().map(SimpleGrantedAuthority::new).toList();
        return authentication(new UsernamePasswordAuthenticationToken(user, null, granted));
    }

    private String json(String... keyValues) throws Exception {
        var map = new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put(keyValues[i], keyValues[i + 1]);
        }
        return objectMapper.writeValueAsString(map);
    }
}
