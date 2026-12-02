package com.sebastianleon.ledger.migration;

import java.util.Map;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.output.MigrateResult;

/**
 * Corre las migraciones de Flyway y termina, sin levantar Spring. Es el paso previo al deploy
 * ({@code release_command} en Fly, servicio {@code migrate} en docker compose): si una migración
 * falla, el deploy se cancela y sigue corriendo la versión anterior.
 *
 * <p>Usa el rol DUEÑO de las tablas. La app corre con el rol restringido y Flyway desactivado.
 */
public final class MigrateMain {

  private MigrateMain() {}

  public static void main(String[] args) {
    Outcome outcome = migrate(System.getenv());
    System.out.printf(
        "Flyway: %d migration(s) applied, schema at version %s%n",
        outcome.applied(), outcome.currentVersion());
  }

  /** Separado de main() para poder testearlo sin variables de entorno reales. */
  static Outcome migrate(Map<String, String> env) {
    Flyway flyway =
        Flyway.configure()
            .dataSource(
                required(env, "DB_URL"),
                required(env, "DB_OWNER_USERNAME"),
                required(env, "DB_OWNER_PASSWORD"))
            .locations("classpath:db/migration")
            .placeholders(
                Map.of(
                    "app_db_user", required(env, "DB_APP_USERNAME"),
                    "app_db_password", required(env, "DB_APP_PASSWORD")))
            .load();
    MigrateResult result = flyway.migrate();
    // La versión actual sale de info(): MigrateResult la deja en null si no había nada que aplicar.
    MigrationInfo current = flyway.info().current();
    return new Outcome(
        result.migrationsExecuted, current == null ? "empty" : current.getVersion().getVersion());
  }

  record Outcome(int applied, String currentVersion) {}

  private static String required(Map<String, String> env, String name) {
    String value = env.get(name);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException(name + " must be set");
    }
    return value;
  }
}
