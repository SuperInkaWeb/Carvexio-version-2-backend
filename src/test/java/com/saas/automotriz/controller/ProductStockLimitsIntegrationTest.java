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
 * E3-03: stock minimo/maximo y alertas de reposicion.
 * Prueba de integracion hermetica: levanta su propio Postgres (Testcontainers), igual que las pruebas de E2.
 * Cada prueba se revierte (@Transactional).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
@Testcontainers
class ProductStockLimitsIntegrationTest {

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

    private RequestPostProcessor owner;

    @BeforeEach
    void setUp() {
        User u = new User();
        u.setEmail("stocklimits@test.local");
        u.setName("Taller Stock");
        u.setRole(Role.EMPRESA);
        u = users.save(u);
        Business b = new Business();
        b.setName("Taller Stock");
        b.setOwner(u);
        businesses.save(b);
        owner = authentication(new UsernamePasswordAuthenticationToken(
                u, null, List.of(new SimpleGrantedAuthority("EMPRESA"))));
    }

    private String body(String name, int stock, Integer min, Integer max) {
        return "{\"name\":\"" + name + "\",\"price\":10.0,\"stock\":" + stock
                + (min != null ? ",\"minStock\":" + min : "")
                + (max != null ? ",\"maxStock\":" + max : "") + "}";
    }

    private org.springframework.test.web.servlet.ResultActions crear(String body) throws Exception {
        return mvc.perform(post("/api/products").with(owner)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long crearOk(String body) throws Exception {
        String res = crear(body).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    @Test
    void guardaMinimoYMaximoYCalculaReposicion() throws Exception {
        crear(body("Aceite", 3, 5, 20))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minStock").value(5))
                .andExpect(jsonPath("$.maxStock").value(20))
                .andExpect(jsonPath("$.lowStock").value(true))
                .andExpect(jsonPath("$.reorderQuantity").value(17));
    }

    @Test
    void stockSuficienteNoEsBajo() throws Exception {
        crear(body("Filtro", 10, 5, 20))
                .andExpect(jsonPath("$.lowStock").value(false))
                .andExpect(jsonPath("$.reorderQuantity").value(10));
    }

    @Test
    void sinMinimoNiMaximoNoHayAlertaPropia() throws Exception {
        crear(body("Libre", 1, null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lowStock").value(false))
                .andExpect(jsonPath("$.reorderQuantity").doesNotExist());
    }

    @Test
    void alertasUsanElMinimoDeCadaProducto() throws Exception {
        crearOk(body("Bajo con minimo 10", 8, 10, 30));   // 8 <= 10 -> alerta
        crearOk(body("Ok con minimo 2", 8, 2, 30));       // 8 > 2  -> sin alerta
        crearOk(body("Sin minimo y stock 4", 4, null, null)); // 4 <= 5 (defecto) -> alerta
        crearOk(body("Sin minimo y stock 9", 9, null, null)); // 9 > 5 -> sin alerta
        mvc.perform(get("/api/inventory/alerts").with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.name=='Bajo con minimo 10')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.name=='Sin minimo y stock 4')]").isNotEmpty());
    }

    @Test
    void alertasConUmbralExplicitoMantienenElComportamientoAnterior() throws Exception {
        crearOk(body("A", 8, 2, null));
        crearOk(body("B", 20, 2, null));
        mvc.perform(get("/api/inventory/alerts").with(owner).param("minStock", "10"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("A"));
    }

    @Test
    void alertaIncluyeLosDatosDeReposicion() throws Exception {
        crearOk(body("Bateria", 1, 4, 10));
        mvc.perform(get("/api/inventory/alerts").with(owner))
                .andExpect(jsonPath("$[0].minStock").value(4))
                .andExpect(jsonPath("$[0].maxStock").value(10))
                .andExpect(jsonPath("$[0].lowStock").value(true))
                .andExpect(jsonPath("$[0].reorderQuantity").value(9));
    }

    @Test
    void rechazaNegativosYMinimoMayorQueMaximo() throws Exception {
        crear(body("X", 1, -1, null)).andExpect(status().isBadRequest());
        crear(body("X", 1, null, -5)).andExpect(status().isBadRequest());
        crear(body("X", 1, 10, 5)).andExpect(status().isBadRequest());
    }

    @Test
    void editarValidaContraLosValoresYaGuardados() throws Exception {
        long id = crearOk(body("Filtro", 5, 2, 10));
        // subir el minimo por encima del maximo guardado -> 400
        mvc.perform(put("/api/products/" + id).with(owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"minStock\":15}"))
                .andExpect(status().isBadRequest());
        // cambiar solo el maximo a un valor valido -> OK
        mvc.perform(put("/api/products/" + id).with(owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxStock\":50}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minStock").value(2))
                .andExpect(jsonPath("$.maxStock").value(50));
    }

    @Test
    void inventarioTambienMuestraMinimoMaximoYCodigos() throws Exception {
        crearOk("{\"name\":\"Con codigos\",\"price\":1.0,\"stock\":2,\"minStock\":3,\"sku\":\"S-1\"}");
        mvc.perform(get("/api/inventory").with(owner))
                .andExpect(jsonPath("$[0].minStock").value(3))
                .andExpect(jsonPath("$[0].lowStock").value(true))
                .andExpect(jsonPath("$[0].sku").value("S-1"));
    }
}
