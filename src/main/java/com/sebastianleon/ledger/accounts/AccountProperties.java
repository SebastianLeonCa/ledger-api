package com.sebastianleon.ledger.accounts;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Monedas en las que se pueden abrir cuentas. Cada una necesita su cuenta SYSTEM_FUNDING (creada en
 * la migración V3).
 */
@ConfigurationProperties("ledger.accounts")
public record AccountProperties(@DefaultValue({"PEN", "USD"}) List<String> supportedCurrencies) {}
