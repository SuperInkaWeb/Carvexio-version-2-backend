package com.saas.automotriz;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Smoke test: verifica que el contexto completo de Spring arranca y cablea todos los beans.
 * Usa el mismo patron hermetico que las pruebas de integracion (perfil "test" + Testcontainers),
 * para no depender de una base de datos local ni de variables de entorno.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class AutomotrizApplicationTests {

	@Container
	@ServiceConnection
	static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

	@Test
	void contextLoads() {
	}

}
