package com.saas.automotriz.controller;

import com.saas.automotriz.model.Branch;
import com.saas.automotriz.model.Business;
import com.saas.automotriz.model.Role;
import com.saas.automotriz.model.User;
import com.saas.automotriz.model.Vehicle;
import com.saas.automotriz.repository.BranchRepository;
import com.saas.automotriz.repository.BusinessRepository;
import com.saas.automotriz.repository.UserRepository;
import com.saas.automotriz.repository.VehicleRepository;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E6-01: recepción de órdenes de trabajo.
 * Prueba de integración hermética: levanta su propio Postgres (Testcontainers), igual que E2/E3.
 * Cada prueba se revierte (@Transactional).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
@Testcontainers
class WorkOrderIntegrationTest {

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
    @MockitoBean EmailService emailService;

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired BusinessRepository businesses;
    @Autowired VehicleRepository vehicles;
    @Autowired BranchRepository branches;

    private RequestPostProcessor owner;
    private Long clientId;
    private Long vehicleId;

    @BeforeEach
    void setUp() {
        User ownerUser = saveUser("owner-wo@test.local", "Taller OT", Role.EMPRESA);
        saveBusiness("Taller OT", ownerUser);
        owner = asEmpresa(ownerUser);

        User client = saveUser("cliente-wo@test.local", "Juan Cliente", Role.CLIENTE);
        clientId = client.getId();
        vehicleId = saveVehicle(client, "ABC-123", "1HGCM82633A000001").getId();
    }

    // ---- Casos ----

    @Test
    void registraRecepcionConEstadoRecibido() throws Exception {
        mvc.perform(post("/api/work-orders").with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(clientId, vehicleId, 45000, "Ruido en el motor", null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.status").value("RECIBIDO"))
                .andExpect(jsonPath("$.clientId").value(clientId))
                .andExpect(jsonPath("$.clientName").value("Juan Cliente"))
                .andExpect(jsonPath("$.mileageAtReception").value(45000))
                .andExpect(jsonPath("$.reportedIssue").value("Ruido en el motor"))
                .andExpect(jsonPath("$.vehicle.plate").value("ABC-123"))
                .andExpect(jsonPath("$.receptionDate").isNotEmpty());
    }

    @Test
    void rechazaVehiculoQueNoEsDelCliente() throws Exception {
        User otroCliente = saveUser("otro-wo@test.local", "Otro Cliente", Role.CLIENTE);
        Long vehiculoAjeno = saveVehicle(otroCliente, "XYZ-999", "1HGCM82633A000002").getId();

        mvc.perform(post("/api/work-orders").with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(clientId, vehiculoAjeno, null, "Mantenimiento", null)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rechazaPeticionSinCamposObligatorios() throws Exception {
        // falta reportedIssue
        mvc.perform(post("/api/work-orders").with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientId\":" + clientId + ",\"vehicleId\":" + vehicleId + "}"))
                .andExpect(status().isBadRequest());
        // falta clientId
        mvc.perform(post("/api/work-orders").with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\":" + vehicleId + ",\"reportedIssue\":\"X\"}"))
                .andExpect(status().isBadRequest());
        // kilometraje negativo
        mvc.perform(post("/api/work-orders").with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(clientId, vehicleId, -1, "X", null)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listaPaginadaDevuelveLasOrdenesDeLaEmpresa() throws Exception {
        crearOrden(clientId, vehicleId, "Cambio de aceite");

        mvc.perform(get("/api/work-orders").with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].status").value("RECIBIDO"))
                .andExpect(jsonPath("$.content[0].reportedIssue").value("Cambio de aceite"));
    }

    @Test
    void noExponeOrdenesDeOtraEmpresa() throws Exception {
        long ordenA = crearOrden(clientId, vehicleId, "Revisión A");

        User ownerB = saveUser("ownerb-wo@test.local", "Taller B", Role.EMPRESA);
        saveBusiness("Taller B", ownerB);
        RequestPostProcessor empresaB = asEmpresa(ownerB);

        // La empresa B no ve la orden de A en su listado.
        mvc.perform(get("/api/work-orders").with(empresaB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        // Ni puede abrir su detalle (aislamiento OWASP A01).
        mvc.perform(get("/api/work-orders/" + ordenA).with(empresaB))
                .andExpect(status().isForbidden());
    }

    @Test
    void detalleDevuelveLaOrdenYRespondeNotFound() throws Exception {
        long id = crearOrden(clientId, vehicleId, "Frenos");

        mvc.perform(get("/api/work-orders/" + id).with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.reportedIssue").value("Frenos"));

        mvc.perform(get("/api/work-orders/" + (id + 9999)).with(owner))
                .andExpect(status().isNotFound());
    }

    @Test
    void rechazaSucursalDeOtraEmpresa() throws Exception {
        User ownerB = saveUser("ownerb2-wo@test.local", "Taller B2", Role.EMPRESA);
        Business businessB = saveBusiness("Taller B2", ownerB);
        Branch sucursalAjena = new Branch();
        sucursalAjena.setName("Sede B2");
        sucursalAjena.setBusiness(businessB);
        Long localAjeno = branches.save(sucursalAjena).getId();

        mvc.perform(post("/api/work-orders").with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(clientId, vehicleId, null, "Diagnóstico", localAjeno)))
                .andExpect(status().isBadRequest());
    }

    // ---- Helpers ----

    private User saveUser(String email, String name, Role role) {
        User u = new User();
        u.setEmail(email);
        u.setName(name);
        u.setRole(role);
        return users.save(u);
    }

    private Business saveBusiness(String name, User ownerUser) {
        Business b = new Business();
        b.setName(name);
        b.setOwner(ownerUser);
        return businesses.save(b);
    }

    private Vehicle saveVehicle(User client, String plate, String vin) {
        Vehicle v = new Vehicle();
        v.setClient(client);
        v.setVehicleType("Sedán");
        v.setPlate(plate);
        v.setVin(vin);
        v.setMileage(40000);
        v.setYearsOfUse(2020);
        return vehicles.save(v);
    }

    private RequestPostProcessor asEmpresa(User u) {
        return authentication(new UsernamePasswordAuthenticationToken(
                u, null, List.of(new SimpleGrantedAuthority("EMPRESA"))));
    }

    private String createBody(Long clientId, Long vehicleId, Integer mileage, String reportedIssue, Long localId) {
        return "{\"clientId\":" + clientId + ",\"vehicleId\":" + vehicleId
                + (mileage != null ? ",\"mileageAtReception\":" + mileage : "")
                + ",\"reportedIssue\":\"" + reportedIssue + "\""
                + (localId != null ? ",\"localId\":" + localId : "") + "}";
    }

    private long crearOrden(Long clientId, Long vehicleId, String reportedIssue) throws Exception {
        String res = mvc.perform(post("/api/work-orders").with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(clientId, vehicleId, null, reportedIssue, null)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        // Coincidencia perezosa: toma el primer "id" (el de la orden), no el de vehicle.id anidado.
        return Long.parseLong(res.replaceAll(".*?\"id\":(\\d+).*", "$1"));
    }
}
