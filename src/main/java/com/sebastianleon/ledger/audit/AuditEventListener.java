package com.sebastianleon.ledger.audit;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Guarda el evento en la MISMA transacción que la operación, justo antes del commit
 * (BEFORE_COMMIT): la operación y su evento se guardan juntos o ninguno. Si hay rollback (p. ej.
 * fondos insuficientes), este listener no corre y no queda auditado algo que no pasó.
 *
 * <p>Historia: primero se escribía AFTER_COMMIT en otro hilo (@Async), para no retener dos
 * conexiones por request. La prueba de carga del sprint 5 mostró que a ~2.500 req/s la cola se
 * llenaba y se perdía el 43% de los eventos. Aquí no hay cola ni conexión extra: es un INSERT más
 * dentro de la transacción. Si ese INSERT falla, la operación también se revierte: en un sistema de
 * pagos no se mueve dinero sin rastro.
 *
 * <p>{@code fallbackExecution}: si el evento se publica fuera de una transacción, se guarda igual.
 */
@Component
class AuditEventListener {

  private final AuditRepository repository;

  AuditEventListener(AuditRepository repository) {
    this.repository = repository;
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
  void on(AuditEvent event) {
    repository.insert(event);
  }
}
