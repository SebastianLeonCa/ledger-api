package com.sebastianleon.ledger.demo;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Datos demo para el Swagger público. Las credenciales son públicas a propósito (van en el README);
 * el dinero es ficticio.
 */
@ConfigurationProperties("ledger.demo")
public record DemoProperties(
    @DefaultValue("false") boolean enabled,
    @DefaultValue("demo@ledger-api.dev") String email,
    @DefaultValue("demo-password-2027") String password,
    @DefaultValue("friend@ledger-api.dev") String counterpartyEmail) {

  public boolean isDemoAccount(String email) {
    return enabled && this.email.equalsIgnoreCase(email);
  }
}
