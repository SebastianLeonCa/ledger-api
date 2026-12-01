package com.sebastianleon.ledger.audit;

import com.sebastianleon.ledger.config.AsyncConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Guarda los eventos SOLO si la transacción que los publicó hizo commit (AFTER_COMMIT): si una
 * transferencia hace rollback, no queda una línea de auditoría diciendo que ocurrió.
 *
 * <p>{@code @Async}: se escribe en otro hilo, con su propia conexión, cuando el request ya devolvió
 * la suya (ver {@link AsyncConfig}). Trade-off: si el proceso muere justo entre el commit y esta
 * escritura, el evento se pierde; un outbox transaccional lo resolvería. {@code fallbackExecution}:
 * los eventos publicados fuera de una transacción también se guardan.
 */
@Component
class AuditEventListener {

  private static final Logger log = LoggerFactory.getLogger(AuditEventListener.class);

  private final AuditRepository repository;

  AuditEventListener(AuditRepository repository) {
    this.repository = repository;
  }

  @Async(AsyncConfig.AUDIT_EXECUTOR)
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  void on(AuditEvent event) {
    try {
      repository.insert(event); // un INSERT en auto-commit: no necesita transacción propia
    } catch (RuntimeException e) {
      log.error("Could not write audit event {} for actor {}", event.action(), event.actorId(), e);
    }
  }
}
