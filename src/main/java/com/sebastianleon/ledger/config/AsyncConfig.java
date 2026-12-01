package com.sebastianleon.ledger.config;

import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Pool dedicado para escribir el audit log después del commit. Va en otro hilo para que el hilo del
 * request ya haya devuelto su conexión: si escribiera en el mismo hilo (REQUIRES_NEW), cada request
 * retendría una conexión mientras pide otra y, con el pool lleno, todos se bloquean (pool
 * starvation; lo detectó el test de 200 transferencias concurrentes).
 */
@Configuration
@EnableAsync
public class AsyncConfig {

  public static final String AUDIT_EXECUTOR = "auditExecutor";

  private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

  @Bean(AUDIT_EXECUTOR)
  Executor auditExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setThreadNamePrefix("audit-");
    executor.setCorePoolSize(2);
    executor.setMaxPoolSize(4);
    executor.setQueueCapacity(10_000);
    // Si la cola se llenara, la operación YA hizo commit: no la convertimos en un 500, lo dejamos
    // registrado en el log para investigarlo.
    executor.setRejectedExecutionHandler(
        (task, pool) -> log.error("Audit queue full: dropping an audit event"));
    // Al apagar la app, terminar de escribir los eventos pendientes.
    executor.setWaitForTasksToCompleteOnShutdown(true);
    executor.setAwaitTerminationSeconds(10);
    executor.initialize();
    return executor;
  }
}
