package com.sebastianleon.ledger.ledger;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Métricas de negocio. En Prometheus aparecen como {@code transfers_total}, {@code
 * transfers_failed_total{reason="INSUFFICIENT_FUNDS"}} y {@code transfer_duration_seconds}.
 */
@Component
class TransferMetrics {

  private final MeterRegistry registry;
  private final Counter completed;
  private final Timer duration;

  TransferMetrics(MeterRegistry registry) {
    this.registry = registry;
    this.completed =
        Counter.builder("transfers").description("Transfers committed").register(registry);
    this.duration =
        Timer.builder("transfer.duration")
            .description("Time to execute a transfer, including failed ones")
            .publishPercentileHistogram() // permite calcular p95/p99 en Prometheus/Grafana
            .register(registry);
  }

  Timer duration() {
    return duration;
  }

  /**
   * Cuenta la transferencia solo cuando la transacción hace commit: si se contara antes, un
   * rollback posterior dejaría el contador inflado.
   */
  void recordCompletedOnCommit() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              completed.increment();
            }
          });
    } else {
      completed.increment();
    }
  }

  void recordFailure(String reason) {
    Counter.builder("transfers.failed")
        .description("Transfers rejected, by error code")
        .tag("reason", reason)
        .register(registry) // Micrometer reutiliza el contador si ya existe con ese tag
        .increment();
  }
}
