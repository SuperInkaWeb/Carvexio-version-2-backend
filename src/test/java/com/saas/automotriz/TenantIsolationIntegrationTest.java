package com.saas.automotriz;

import com.saas.automotriz.model.*;
import com.saas.automotriz.repository.*;
import com.saas.automotriz.service.Auth0ManagementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * E2-08: aislamiento entre empresas (el taller B no toca nada del taller A) y permisos
 * de los roles que TeamApiIntegrationTest no cubre (TECNICO, CAJERO).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@Transactional
class TenantIsolationIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @TestConfiguration
    static class TestBeans {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> {
                throw new UnsupportedOperationException("JwtDecoder no usado en test");
            };
        }
    }

    @MockitoBean Auth0ManagementService auth0ManagementService;

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired BusinessRepository businesses;
    @Autowired BusinessMemberRepository members;
    @Autowired ProductRepository products;
    @Autowired ServiceRepository services;
    @Autowired BranchRepository branches;
    @Autowired BookingRepository bookings;
    @Autowired OrderRepository orders;

    private User ownerA;
    private User ownerB;
    private Business tallerA;
    private Business tallerB;
    private Product productA;
    private AutoService serviceA;
    private Branch branchA;

    @BeforeEach
    void setUp() {
        ownerA = user("a@aislamiento.test", Role.EMPRESA);
        ownerB = user("b@aislamiento.test", Role.EMPRESA);
        tallerA = business("Taller A", ownerA);
        tallerB = business("Taller B", ownerB);

        productA = new Product();
        productA.setName("Filtro de A");
        productA.setPrice(10.0);
        productA.setStock(5);
        productA.setBusiness(tallerA);
        productA = products.save(productA);

        serviceA = new AutoService();
        serviceA.setName("Cambio de aceite A");
        serviceA.setPrice(30.0);
        serviceA.setBusiness(tallerA);
        serviceA = services.save(serviceA);

        branchA = new Branch();
        branchA.setName("Sede A");
        branchA.setBusiness(tallerA);
        branchA = branches.save(branchA);
    }

    // ---------- aislamiento entre empresas ----------

    @Test
    void otroTaller_noEditaNiBorraMisProductos() throws Exception {
        mvc.perform(body(put("/api/products/" + productA.getId()), "{\"price\":1.0}").with(empresa(ownerB)))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/products/" + productA.getId()).with(empresa(ownerB)))
                .andExpect(status().isForbidden());
        Product after = products.findById(productA.getId()).orElseThrow();
        assertEquals(10.0, after.getPrice());
        assertEquals(Boolean.TRUE, after.getActive());
    }

    @Test
    void otroTaller_noCambiaMiStockNiVeMiInventario() throws Exception {
        mvc.perform(put("/api/inventory/" + productA.getId() + "/stock").param("quantity", "0").with(empresa(ownerB)))
                .andExpect(status().isForbidden());
        assertEquals(5, products.findById(productA.getId()).orElseThrow().getStock());
        mvc.perform(get("/api/inventory").with(empresa(ownerB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/products/my").with(empresa(ownerB)))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void otroTaller_noEditaNiBorraMisServicios() throws Exception {
        mvc.perform(body(put("/api/services/" + serviceA.getId()), "{\"price\":1.0}").with(empresa(ownerB)))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/services/" + serviceA.getId()).with(empresa(ownerB)))
                .andExpect(status().isForbidden());
        assertEquals(30.0, services.findById(serviceA.getId()).orElseThrow().getPrice());
    }

    @Test
    void otroTaller_noTocaMisSedes() throws Exception {
        mvc.perform(body(put("/api/branches/me/" + branchA.getId()), "{\"name\":\"Robada\"}").with(empresa(ownerB)))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/branches/me/" + branchA.getId()).with(empresa(ownerB)))
                .andExpect(status().isNotFound());
        assertEquals("Sede A", branches.findById(branchA.getId()).orElseThrow().getName());
    }

    @Test
    void otroTaller_noGestionaMisCitasNiPedidos() throws Exception {
        User client = user("cliente@aislamiento.test", Role.CLIENTE);
        Booking booking = new Booking();
        booking.setBusiness(tallerA);
        booking.setClient(client);
        booking.setService(serviceA);
        booking = bookings.save(booking);
        Order order = new Order();
        order.setBusiness(tallerA);
        order.setClient(client);
        order = orders.save(order);

        mvc.perform(put("/api/bookings/" + booking.getId() + "/confirm").with(empresa(ownerB)))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/bookings/" + booking.getId() + "/cancel-business").with(empresa(ownerB)))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/orders/" + order.getId() + "/status").param("status", "CANCELLED").with(empresa(ownerB)))
                .andExpect(status().isForbidden());
    }

    @Test
    void otroTaller_noTocaMiEquipo() throws Exception {
        User empleado = member("empleado@aislamiento.test", tallerA, BusinessRole.VENDEDOR);

        mvc.perform(body(put("/api/team/members/" + empleado.getId() + "/role"), "{\"role\":\"ADMIN_EMPRESA\"}")
                        .with(empresa(ownerB)))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/team/members/" + empleado.getId()).with(empresa(ownerB)))
                .andExpect(status().isNotFound());
        assertEquals(BusinessRole.VENDEDOR,
                members.findByBusiness_IdAndUser_Id(tallerA.getId(), empleado.getId()).orElseThrow().getRole());
    }

    @Test
    void noPuedoAsignarAMiServicioUnaSedeDeOtroTaller() throws Exception {
        AutoService serviceB = new AutoService();
        serviceB.setName("Servicio de B");
        serviceB.setPrice(5.0);
        serviceB.setBusiness(tallerB);
        serviceB = services.save(serviceB);

        mvc.perform(body(put("/api/services/" + serviceB.getId()), "{\"localId\":" + branchA.getId() + "}")
                .with(empresa(ownerB)))
                .andExpect(status().isOk());

        Branch assigned = services.findById(serviceB.getId()).orElseThrow().getBranch();
        assertNull(assigned, "Un servicio de B quedo apuntando a una sede de A");
    }

    // ---------- permisos por rol (TECNICO y CAJERO) ----------

    @Test
    void tecnico_gestionaServiciosPeroNoInventarioNiVentas() throws Exception {
        User tecnico = member("tecnico@aislamiento.test", tallerA, BusinessRole.TECNICO);
        mvc.perform(get("/api/services").with(empresa(tecnico))).andExpect(status().isOk());
        mvc.perform(get("/api/inventory").with(empresa(tecnico))).andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/business").with(empresa(tecnico))).andExpect(status().isForbidden());
    }

    @Test
    void cajero_vePedidosPeroNoInventarioNiServicios() throws Exception {
        User cajero = member("cajero@aislamiento.test", tallerA, BusinessRole.CAJERO);
        mvc.perform(get("/api/orders/business").with(empresa(cajero))).andExpect(status().isOk());
        mvc.perform(get("/api/inventory").with(empresa(cajero))).andExpect(status().isForbidden());
        mvc.perform(get("/api/services").with(empresa(cajero))).andExpect(status().isForbidden());
    }

    @Test
    void quienNoEsAdministrador_noVeReportesNiEquipo() throws Exception {
        User cajero = member("cajero2@aislamiento.test", tallerA, BusinessRole.CAJERO);
        mvc.perform(get("/api/reports").param("start", "2026-12-01").param("end", "2026-12-31").with(empresa(cajero))).andExpect(status().isForbidden());
        mvc.perform(get("/api/dashboard").with(empresa(cajero))).andExpect(status().isForbidden());
        mvc.perform(get("/api/team/members").with(empresa(cajero))).andExpect(status().isForbidden());
    }

    @Test
    void quienNoEsAdministrador_noBorraSedes() throws Exception {
        User cajero = member("cajero3@aislamiento.test", tallerA, BusinessRole.CAJERO);
        mvc.perform(delete("/api/branches/me/" + branchA.getId()).with(empresa(cajero)))
                .andExpect(status().isForbidden());
    }

    // ---------- ayudas ----------

    private User user(String email, Role role) {
        User u = new User();
        u.setEmail(email);
        u.setName(email);
        u.setRole(role);
        return users.save(u);
    }

    private Business business(String name, User owner) {
        Business b = new Business();
        b.setName(name);
        b.setOwner(owner);
        return businesses.save(b);
    }

    private User member(String email, Business business, BusinessRole role) {
        User u = user(email, Role.EMPRESA);
        BusinessMember m = new BusinessMember();
        m.setBusiness(business);
        m.setUser(u);
        m.setRole(role);
        m.setStatus(BusinessMemberStatus.ACTIVE);
        members.save(m);
        return u;
    }

    private RequestPostProcessor empresa(User user) {
        return authentication(new UsernamePasswordAuthenticationToken(
                user, null, List.of(new SimpleGrantedAuthority("EMPRESA"))));
    }

    private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, String json) {
        return request.contentType(MediaType.APPLICATION_JSON).content(json);
    }
}
