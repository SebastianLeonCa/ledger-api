package com.sebastianleon.ledger.ledger;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Máximo por depósito simulado, en unidades mínimas (100,000,000 = 1,000,000.00). */
@ConfigurationProperties("ledger.deposits")
public record DepositProperties(@DefaultValue("100000000") long maxAmount) {}
