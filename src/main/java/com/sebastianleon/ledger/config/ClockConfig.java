package com.sebastianleon.ledger.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Un único Clock inyectable: en tests se reemplaza por uno fijo para controlar el tiempo. También
 * activa {@code @Scheduled} (limpieza de idempotency keys vencidas).
 */
@Configuration
@EnableScheduling
public class ClockConfig {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
