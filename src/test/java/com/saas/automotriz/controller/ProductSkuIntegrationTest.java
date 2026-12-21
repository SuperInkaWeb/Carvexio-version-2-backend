package com.saas.automotriz.controller;

import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Role;
import com.saas.automotriz.model.User;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.repository.UserRepository;
import com.saas.automotriz.service.Auth0ManagementService;
import com.saas.automotriz.service.EmailService;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E3-01: SKU y codigo de barras en productos.
 * Prueba de integracion hermetica: levanta su propio Postgres (Testcontainers), igual que las pruebas de E2.
 * Cada prueba se revierte al terminar (@Transactional).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
@Testcontainers
class ProductSkuIntegrationTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @TestConfiguration
    static class TestBeans {
        // Evita la validacion real de tokens (sin red). La autenticacion se inyecta en cada request.
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> {
                throw new UnsupportedOperationException("JwtDecoder no usado en test");
            };
        }
    }

    @MockitoBean Auth0ManagementService auth0ManagementService;
    @MockitoBean EmailService emailService;

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired BusinessRepository businesses;

    private RequestPostProcessor ownerA;
    private RequestPostProcessor ownerB;

    @BeforeEach
    void setUp() {
        ownerA = empresa("sku-a@test.local", "Taller A");
        ownerB = empresa("sku-b@test.local", "Taller B");
    }

    private RequestPostProcessor empresa(String email, String nombre) {
        User u = new User();
        u.setEmail(email);
        u.setName(nombre);
        u.setRole(Role.EMPRESA);
        u = users.save(u);
        Business b = new Business();
        b.setName(nombre);
        b.setOwner(u);
        businesses.save(b);
        return authentication(new UsernamePasswordAuthenticationToken(
                u, null, List.of(new SimpleGrantedAuthority("EMPRESA"))));
    }

    private String json(String name, String sku, String barcode) {
        return "{\"name\":\"" + name + "\",\"price\":10.0,\"stock\":5"
                + (sku != null ? ",\"sku\":\"" + sku + "\"" : "")
                + (barcode != null ? ",\"barcode\":\"" + barcode + "\"" : "") + "}";
    }

    private org.springframework.test.web.servlet.ResultActions crear(RequestPostProcessor dueno, String body) throws Exception {
        return mvc.perform(post("/api/products").with(dueno)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long crearOk(RequestPostProcessor dueno, String body) throws Exception {
        String res = crear(dueno, body).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    @Test
    void crearConSkuYCodigoDeBarrasLosGuardaYLosDevuelve() throws Exception {
        crear(ownerA, json("Aceite", "ACE-10W40", "7750000000017"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("ACE-10W40"))
                .andExpect(jsonPath("$.barcode").value("7750000000017"));
    }

    @Test
    void recortaEspaciosYVacioEquivaleASinCodigo() throws Exception {
        crear(ownerA, json("Filtro", "  FIL-01  ", "   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("FIL-01"))
                .andExpect(jsonPath("$.barcode").doesNotExist());
    }

    @Test
    void productosSinSkuSiguenFuncionandoYPuedenSerVarios() throws Exception {
        crear(ownerA, json("Viejo 1", null, null)).andExpect(status().isOk()).andExpect(jsonPath("$.sku").doesNotExist());
        crear(ownerA, json("Viejo 2", null, null)).andExpect(status().isOk());
    }

    @Test
    void skuRepetidoEnElMismoNegocioDa409SinDistinguirMayusculas() throws Exception {
        crear(ownerA, json("Uno", "ABC-1", null)).andExpect(status().isOk());
        crear(ownerA, json("Dos", "abc-1", null)).andExpect(status().isConflict());
    }

    @Test
    void elMismoSkuEnOtroNegocioSiSePermite() throws Exception {
        crear(ownerA, json("Uno", "ABC-1", null)).andExpect(status().isOk());
        crear(ownerB, json("Uno", "ABC-1", null)).andExpect(status().isOk());
    }

    @Test
    void skuMuyLargoDa400() throws Exception {
        crear(ownerA, json("Largo", "X".repeat(65), null)).andExpect(status().isBadRequest());
        crear(ownerA, json("Largo", null, "9".repeat(65))).andExpect(status().isBadRequest());
    }

    @Test
    void editarConservandoSuPropioSkuEsValidoPeroTomarElDeOtroDa409() throws Exception {
        long idUno = crearOk(ownerA, json("Uno", "UNO", null));
        crearOk(ownerA, json("Dos", "DOS", null));
        mvc.perform(put("/api/products/" + idUno).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\":\"UNO\",\"price\":12.0}")).andExpect(status().isOk());
        mvc.perform(put("/api/products/" + idUno).with(ownerA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\":\"dos\"}")).andExpect(status().isConflict());
    }

    @Test
    void buscarPorCodigoEncuentraPorSkuOPorCodigoDeBarras() throws Exception {
        crearOk(ownerA, json("Aceite", "ACE-1", "111"));
        crearOk(ownerA, json("Filtro", "FIL-1", "222"));
        mvc.perform(get("/api/products/my").param("code", "ace-1").with(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Aceite"));
        mvc.perform(get("/api/products/my").param("code", "222").with(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("Filtro"));
        mvc.perform(get("/api/products/my").param("code", "no-existe").with(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/products/my").param("code", "ACE-1").with(ownerB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void cargaMasivaConSkuRepetidoEnElLoteDa409() throws Exception {
        String lote = "[" + json("A", "REP", null) + "," + json("B", "rep", null) + "]";
        mvc.perform(post("/api/products/bulk").with(ownerA)
                .contentType(MediaType.APPLICATION_JSON).content(lote)).andExpect(status().isConflict());
    }
}
