package com.sebastianleon.ledger;

import org.springframework.boot.autoconfigure.flyway.FlywayConnectionDetails;
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Postgres y Redis reales para los tests de integración.
 *
 * <p>Redis usa @ServiceConnection: Spring Boot toma el host y puerto que asignó Docker. Para
 * Postgres declaramos los "connection details" a mano porque, igual que en prod, la app se conecta
 * con el rol restringido ledger_app y Flyway con el rol dueño (el superusuario del contenedor). Es
 * el mismo mecanismo que usa @ServiceConnection por dentro, pero eligiendo el usuario de cada uno.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfig {

  /**
   * Deben coincidir con spring.flyway.placeholders del perfil test (la migración V6 crea el rol).
   */
  public static final String APP_DB_USER = "ledger_app";

  static final String APP_DB_PASSWORD = "test-app-password";

  @Bean
  PostgreSQLContainer<?> postgres() {
    return new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
  }

  @Bean
  JdbcConnectionDetails appDatabase(PostgreSQLContainer<?> postgres) {
    return new JdbcConnectionDetails() {
      @Override
      public String getUsername() {
        return APP_DB_USER;
      }

      @Override
      public String getPassword() {
        return APP_DB_PASSWORD;
      }

      @Override
      public String getJdbcUrl() {
        return postgres.getJdbcUrl();
      }
    };
  }

  @Bean
  FlywayConnectionDetails ownerDatabase(PostgreSQLContainer<?> postgres) {
    return new FlywayConnectionDetails() {
      @Override
      public String getUsername() {
        return postgres.getUsername();
      }

      @Override
      public String getPassword() {
        return postgres.getPassword();
      }

      @Override
      public String getJdbcUrl() {
        return postgres.getJdbcUrl();
      }
    };
  }

  @Bean
  @ServiceConnection(name = "redis")
  GenericContainer<?> redis() {
    return new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
  }
}
