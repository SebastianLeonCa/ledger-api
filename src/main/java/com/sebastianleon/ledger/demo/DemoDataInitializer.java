package com.sebastianleon.ledger.demo;

import com.sebastianleon.ledger.accounts.AccountService;
import com.sebastianleon.ledger.auth.AuthService;
import com.sebastianleon.ledger.auth.dto.RegisterRequest;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.ledger.DepositService;
import com.sebastianleon.ledger.ledger.TransferService;
import com.sebastianleon.ledger.ledger.TransferService.TransferCommand;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Crea el usuario demo con cuentas y movimientos para que Swagger no muestre todo vacío. Usa los
 * mismos servicios que el API (nada de SQL a mano), así la demo respeta todas las reglas.
 *
 * <p>Todo en UNA transacción: si algo falla no queda un demo a medias. Si el usuario ya existe
 * (otra máquina lo creó, o un reinicio), no hace nada.
 */
@Component
class DemoDataInitializer {

  private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);

  private final DemoProperties props;
  private final AuthService auth;
  private final AccountService accounts;
  private final DepositService deposits;
  private final TransferService transfers;
  private final TransactionTemplate tx;

  DemoDataInitializer(
      DemoProperties props,
      AuthService auth,
      AccountService accounts,
      DepositService deposits,
      TransferService transfers,
      PlatformTransactionManager transactionManager) {
    this.props = props;
    this.auth = auth;
    this.accounts = accounts;
    this.deposits = deposits;
    this.transfers = transfers;
    this.tx = new TransactionTemplate(transactionManager);
  }

  @EventListener(ApplicationReadyEvent.class)
  void seed() {
    if (!props.enabled()) {
      return;
    }
    try {
      tx.executeWithoutResult(s -> createDemoData());
      log.info("Demo data created for {}", props.email());
    } catch (ApiException e) {
      if (e.errorCode() != ErrorCode.EMAIL_ALREADY_REGISTERED) {
        throw e;
      }
      log.info("Demo data already present for {}", props.email());
    }
  }

  private void createDemoData() {
    UUID demo = auth.register(new RegisterRequest(props.email(), props.password())).id();
    UUID friend =
        auth.register(new RegisterRequest(props.counterpartyEmail(), UUID.randomUUID().toString()))
            .id();
    UUID demoPen = accounts.open(demo, "PEN").id();
    UUID demoUsd = accounts.open(demo, "USD").id();
    UUID friendPen = accounts.open(friend, "PEN").id();

    deposits.deposit(demo, demoPen, 250_000, "PEN", "Salary (demo)");
    deposits.deposit(demo, demoUsd, 50_000, "USD", "Savings (demo)");
    deposits.deposit(friend, friendPen, 80_000, "PEN", "Initial balance (demo)");
    transfers.transfer(demo, new TransferCommand(demoPen, friendPen, 4_550, "PEN", "Dinner"));
    transfers.transfer(
        friend, new TransferCommand(friendPen, demoPen, 2_000, "PEN", "Movie tickets"));
    transfers.transfer(demo, new TransferCommand(demoPen, friendPen, 12_000, "PEN", "Rent share"));
  }
}
