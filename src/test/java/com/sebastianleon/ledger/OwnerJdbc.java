package com.sebastianleon.ledger;

import org.springframework.boot.autoconfigure.flyway.FlywayConnectionDetails;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Conexión con el rol DUEÑO de las tablas (el mismo que usa Flyway), para probar las defensas que
 * no dependen de los permisos del rol de la app, como los triggers append-only.
 */
public final class OwnerJdbc {

  private OwnerJdbc() {}

  public static JdbcTemplate create(FlywayConnectionDetails owner) {
    return new JdbcTemplate(
        new DriverManagerDataSource(owner.getJdbcUrl(), owner.getUsername(), owner.getPassword()));
  }
}
