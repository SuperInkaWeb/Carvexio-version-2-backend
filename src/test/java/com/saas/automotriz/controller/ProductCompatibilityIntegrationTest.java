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
 * E3-02: compatibilidad vehicular de productos (marca / modelo / rango de anos).
 * Prueba de integracion hermetica: levanta su propio Postgres (Testcontainers), igual que las pruebas de E2.
 * Cada prueba se revierte (@Transactional).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
@Testcontainers
class ProductCompatibilityIntegrationTest {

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
    @Autowired jakarta.persistence.EntityManager em;
    @Autowired com.saas.automotriz.repository.ProductRepository products;

    private RequestPostProcessor owner;

    @BeforeEach
    void setUp() {
        User u = new User();
        u.setEmail("compat@test.local");
        u.setName("Taller Compat");
        u.setRole(Role.EMPRESA);
        u = users.save(u);
        Business b = new Business();
        b.setName("Taller Compat");
        b.setOwner(u);
        businesses.save(b);
        owner = authentication(new UsernamePasswordAuthenticationToken(
                u, null, List.of(new SimpleGrantedAuthority("EMPRESA"))));
    }

    private String body(String name, String compat) {
        return "{\"name\":\"" + name + "\",\"price\":10.0,\"stock\":5"
                + (compat != null ? ",\"compatibilities\":" + compat : "") + "}";
    }

    private org.springframework.test.web.servlet.ResultActions crear(String body) throws Exception {
        return mvc.perform(post("/api/products").with(owner)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long crearOk(String body) throws Exception {
        String res = crear(body).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    private static final String COROLLA = "[{\"make\":\"Toyota\",\"model\":\"Corolla\",\"yearFrom\":2010,\"yearTo\":2015}]";

    @Test
    void crearConCompatibilidadLaGuardaYLaDevuelve() throws Exception {
        crear(body("Filtro", COROLLA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.compatibilities.length()").value(1))
                .andExpect(jsonPath("$.compatibilities[0].make").value("Toyota"))
                .andExpect(jsonPath("$.compatibilities[0].model").value("Corolla"))
                .andExpect(jsonPath("$.compatibilities[0].yearFrom").value(2010))
                .andExpect(jsonPath("$.compatibilities[0].yearTo").value(2015));
    }

    @Test
    void productoSinCompatibilidadSigueFuncionando() throws Exception {
        crear(body("Aceite", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.compatibilities.length()").value(0));
    }

    @Test
    void filtraPorMarcaModeloYAno() throws Exception {
        crearOk(body("Filtro Corolla", COROLLA));
        crearOk(body("Pastillas Hyundai",
                "[{\"make\":\"Hyundai\",\"model\":\"Accent\",\"yearFrom\":2018}]"));
        crearOk(body("Bateria universal", null));

        mvc.perform(get("/api/products/my").with(owner).param("make", "toyota").param("year", "2012"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Filtro Corolla"));
        // fuera del rango de anos
        mvc.perform(get("/api/products/my").with(owner).param("make", "Toyota").param("year", "2020"))
                .andExpect(jsonPath("$.length()").value(0));
        // modelo distinto
        mvc.perform(get("/api/products/my").with(owner).param("make", "Toyota").param("model", "Yaris"))
                .andExpect(jsonPath("$.length()").value(0));
        // ano sin limite superior
        mvc.perform(get("/api/products/my").with(owner).param("make", "Hyundai").param("model", "accent").param("year", "2030"))
                .andExpect(jsonPath("$.length()").value(1));
        // sin filtros devuelve todos
        mvc.perform(get("/api/products/my").with(owner))
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void sinModeloServeParaTodosLosModelosDeLaMarca() throws Exception {
        crearOk(body("Aceite Toyota", "[{\"make\":\"Toyota\"}]"));
        mvc.perform(get("/api/products/my").with(owner).param("make", "Toyota").param("model", "Hilux").param("year", "1999"))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void busquedaPublicaTambienFiltraPorVehiculo() throws Exception {
        crearOk(body("Filtro Corolla", COROLLA));
        mvc.perform(get("/api/products/search").with(owner).param("make", "Toyota").param("model", "Corolla").param("year", "2013"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name=='Filtro Corolla')]").isNotEmpty());
        mvc.perform(get("/api/products/search").with(owner).param("make", "Toyota").param("model", "Corolla").param("year", "2001"))
                .andExpect(jsonPath("$[?(@.name=='Filtro Corolla')]").isEmpty());
    }

    @Test
    void editarReemplazaLaListaYVaciaLaBorra() throws Exception {
        long id = crearOk(body("Filtro", COROLLA));
        mvc.perform(put("/api/products/" + id).with(owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"compatibilities\":[{\"make\":\"Kia\",\"model\":\"Rio\"},{\"make\":\"Kia\",\"model\":\"Picanto\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.compatibilities.length()").value(2))
                .andExpect(jsonPath("$.compatibilities[0].make").value("Kia"));
        // sin el campo no se toca
        mvc.perform(put("/api/products/" + id).with(owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"price\":12.5}"))
                .andExpect(jsonPath("$.compatibilities.length()").value(2));
        // lista vacia borra todo
        mvc.perform(put("/api/products/" + id).with(owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"compatibilities\":[]}"))
                .andExpect(jsonPath("$.compatibilities.length()").value(0));
    }

    @Test
    void validaMarcaYRangoDeAnos() throws Exception {
        crear(body("X", "[{\"model\":\"Corolla\"}]")).andExpect(status().isBadRequest());
        crear(body("X", "[{\"make\":\"  \"}]")).andExpect(status().isBadRequest());
        crear(body("X", "[{\"make\":\"Toyota\",\"yearFrom\":2020,\"yearTo\":2010}]")).andExpect(status().isBadRequest());
        crear(body("X", "[{\"make\":\"Toyota\",\"yearFrom\":1500}]")).andExpect(status().isBadRequest());
    }

    @Test
    void ignoraCompatibilidadesRepetidasYRecortaEspacios() throws Exception {
        crear(body("Filtro", "[{\"make\":\" Toyota \",\"model\":\"Corolla\"},{\"make\":\"toyota\",\"model\":\"COROLLA\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.compatibilities.length()").value(1))
                .andExpect(jsonPath("$.compatibilities[0].make").value("Toyota"));
    }

    // ---- Mejoras de la revision del PR #14 ----

    @Test
    void editarConCompatibilidadInvalidaNoTocaNadaDelProducto() throws Exception {
        long id = crearOk(body("Filtro", COROLLA));
        // La lista invalida se rechaza ANTES de modificar el producto: ni el nombre ni las compatibilidades cambian.
        mvc.perform(put("/api/products/" + id).with(owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nombre nuevo\",\"compatibilities\":[{\"make\":\"\"}]}"))
                .andExpect(status().isBadRequest());
        em.flush();
        em.clear();
        mvc.perform(get("/api/products/my").with(owner))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Filtro"))
                .andExpect(jsonPath("$[0].compatibilities.length()").value(1))
                .andExpect(jsonPath("$[0].compatibilities[0].make").value("Toyota"));
    }

    @Test
    void laBusquedaGlobalPorVehiculoEncuentraProductosDeVariosNegocios() throws Exception {
        crearOk(body("Filtro Corolla", COROLLA));
        crearOk(body("Aceite", null));

        User u2 = new User();
        u2.setEmail("compat2@test.local");
        u2.setName("Otro taller");
        u2.setRole(Role.EMPRESA);
        u2 = users.save(u2);
        Business b2 = new Business();
        b2.setName("Otro taller");
        b2.setOwner(u2);
        businesses.save(b2);
        RequestPostProcessor owner2 = authentication(new UsernamePasswordAuthenticationToken(
                u2, null, List.of(new SimpleGrantedAuthority("EMPRESA"))));
        mvc.perform(post("/api/products").with(owner2).contentType(MediaType.APPLICATION_JSON)
                .content(body("Bujia Toyota", "[{\"make\":\"Toyota\"}]"))).andExpect(status().isOk());

        // solo marca: aparecen los de los dos negocios y no el que no tiene compatibilidades
        mvc.perform(get("/api/products/search").with(owner).param("make", "toyota"))
                .andExpect(jsonPath("$[?(@.name=='Filtro Corolla')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.name=='Bujia Toyota')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.name=='Aceite')]").isEmpty());
        // marca + modelo: la bujia sirve para todos los modelos de la marca
        mvc.perform(get("/api/products/search").with(owner).param("make", "Toyota").param("model", "Hilux"))
                .andExpect(jsonPath("$[?(@.name=='Bujia Toyota')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.name=='Filtro Corolla')]").isEmpty());
        // combinado con otro filtro (nombre) se acota
        mvc.perform(get("/api/products/search").with(owner).param("name", "Filtro").param("make", "Toyota"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Filtro Corolla"));
        // otra marca: nada
        mvc.perform(get("/api/products/search").with(owner).param("make", "Honda"))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void laClaveDeDuplicadosNoDependeDeMayusculas() throws Exception {
        crear(body("Filtro", "[{\"make\":\"TOYOTA\",\"model\":\"COROLLA\"},{\"make\":\"toyota\",\"model\":\"corolla\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.compatibilities.length()").value(1));
    }

    @Test
    void listarProductosNoHaceUnaConsultaPorProducto() throws Exception {
        // Se crean directo en la BD (la API tiene un limite de productos por plan).
        Business business = businesses.findByOwnerId(
                users.findFirstByEmailIgnoreCase("compat@test.local").orElseThrow().getId()).orElseThrow();
        for (int i = 0; i < 30; i++) {
            com.saas.automotriz.model.Product pr = new com.saas.automotriz.model.Product();
            pr.setBusiness(business);
            pr.setName("Producto " + i);
            pr.setPrice(10.0);
            pr.setStock(5);
            pr.setActive(true);
            com.saas.automotriz.model.ProductCompatibility pc = new com.saas.automotriz.model.ProductCompatibility();
            pc.setMake("Toyota");
            pc.setModel("Corolla");
            pr.getCompatibilities().add(pc);
            products.save(pr);
        }
        em.flush();
        em.clear();
        org.hibernate.stat.Statistics stats = em.getEntityManagerFactory()
                .unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        mvc.perform(get("/api/products/my").with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(30))
                .andExpect(jsonPath("$[0].compatibilities.length()").value(1));

        // Antes: una consulta por producto (mas de 30). Ahora las compatibilidades vienen por lotes.
        org.assertj.core.api.Assertions.assertThat(stats.getPrepareStatementCount()).isLessThan(15);
    }
}
