package com.sebastianleon.ledger.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** El paso de deploy: migra una base vacía con el rol dueño y deja creado el rol de la app. */
@Testcontainers
class MigrateMainIT {

  @Container
  static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

  @Test
  void migratesAnEmptyDatabaseAndCreatesTheRestrictedAppRole() {
    Map<String, String> env =
        Map.of(
            "DB_URL", POSTGRES.getJdbcUrl(),
            "DB_OWNER_USERNAME", POSTGRES.getUsername(),
            "DB_OWNER_PASSWORD", POSTGRES.getPassword(),
            "DB_APP_USERNAME", "ledger_app",
            "DB_APP_PASSWORD", "release-test-password");

    MigrateMain.Outcome first = MigrateMain.migrate(env);
    MigrateMain.Outcome second = MigrateMain.migrate(env);

    assertThat(first.applied()).isGreaterThanOrEqualTo(7);
    // Idempotente: el deploy puede repetirse; la versión actual se informa igual.
    assertThat(second.applied()).isZero();
    assertThat(second.currentVersion()).isEqualTo(first.currentVersion()).isNotEqualTo("empty");
    JdbcTemplate app =
        new JdbcTemplate(
            new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), "ledger_app", "release-test-password"));
    assertThat(app.queryForObject("select current_user", String.class)).isEqualTo("ledger_app");
    assertThat(
            app.queryForObject(
                "select count(*) from accounts where type = 'SYSTEM'", Integer.class))
        .isEqualTo(2);
  }

  @Test
  void failsFastWhenAVariableIsMissing() {
    assertThatThrownBy(() -> MigrateMain.migrate(Map.of("DB_URL", "jdbc:postgresql://x/y")))
        .hasMessageContaining("DB_OWNER_USERNAME must be set");
  }
}
