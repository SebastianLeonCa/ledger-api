package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.ledger.TransferService.TransferCommand;
import com.sebastianleon.ledger.ledger.dto.DepositRequest;
import com.sebastianleon.ledger.ledger.dto.DepositResponse;
import com.sebastianleon.ledger.ledger.dto.TransactionPage;
import com.sebastianleon.ledger.ledger.dto.TransferRequest;
import com.sebastianleon.ledger.ledger.dto.TransferResponse;
import com.sebastianleon.ledger.security.CurrentUser;
import com.sebastianleon.ledger.security.idempotency.IdempotencyKey;
import com.sebastianleon.ledger.security.idempotency.IdempotencyService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class LedgerController {

  private static final String IDEMPOTENCY_DOC =
      "Unique per operation (e.g. a UUID). Retrying with the same key returns the stored response.";

  private final DepositService depositService;
  private final TransferService transferService;
  private final TransactionHistoryService historyService;
  private final IdempotencyService idempotency;
  private final StepUpPolicy stepUp;

  LedgerController(
      DepositService depositService,
      TransferService transferService,
      TransactionHistoryService historyService,
      IdempotencyService idempotency,
      StepUpPolicy stepUp) {
    this.depositService = depositService;
    this.transferService = transferService;
    this.historyService = historyService;
    this.idempotency = idempotency;
    this.stepUp = stepUp;
  }

  /** La respuesta sale de IdempotencyService: la misma en el primer intento y en los reintentos. */
  @PostMapping("/accounts/{accountId}/deposits")
  ResponseEntity<String> deposit(
      @Parameter(hidden = true) Authentication authentication,
      @Parameter(hidden = true) HttpServletRequest http,
      @Parameter(description = IDEMPOTENCY_DOC, required = true, example = "8f14e45f-ceea-4672")
          @RequestHeader(value = IdempotencyKey.HEADER, required = false)
          String idempotencyKey,
      @PathVariable UUID accountId,
      @Valid @RequestBody DepositRequest request) {
    UUID userId = CurrentUser.id(authentication);
    return idempotency.execute(
        userId,
        IdempotencyKey.require(idempotencyKey),
        idempotency.fingerprint(http.getMethod(), http.getRequestURI(), request),
        HttpStatus.CREATED,
        () ->
            DepositResponse.from(
                depositService.deposit(
                    userId,
                    accountId,
                    request.amount(),
                    request.currency(),
                    request.description())));
  }

  @PostMapping("/transfers")
  ResponseEntity<String> transfer(
      @Parameter(hidden = true) Authentication authentication,
      @Parameter(hidden = true) HttpServletRequest http,
      @Parameter(description = IDEMPOTENCY_DOC, required = true, example = "8f14e45f-ceea-4672")
          @RequestHeader(value = IdempotencyKey.HEADER, required = false)
          String idempotencyKey,
      @Parameter(description = "6-digit TOTP code; required for transfers above 1,000.00")
          @RequestHeader(value = StepUpPolicy.HEADER, required = false)
          String totpCode,
      @Valid @RequestBody TransferRequest request) {
    UUID userId = CurrentUser.id(authentication);
    // El step-up va DENTRO de la operación idempotente: un reintento de una transferencia ya hecha
    // recibe la respuesta guardada sin volver a pedir (ni gastar) un código TOTP.
    return idempotency.execute(
        userId,
        IdempotencyKey.require(idempotencyKey),
        idempotency.fingerprint(http.getMethod(), http.getRequestURI(), request),
        HttpStatus.CREATED,
        () -> {
          stepUp.checkTransfer(authentication, userId, request.amount(), totpCode);
          return TransferResponse.from(
              transferService.transfer(
                  userId,
                  new TransferCommand(
                      request.fromAccountId(),
                      request.toAccountId(),
                      request.amount(),
                      request.currency(),
                      request.description())));
        });
  }

  @GetMapping("/accounts/{accountId}/transactions")
  TransactionPage history(
      Authentication authentication,
      @PathVariable UUID accountId,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return historyService.history(CurrentUser.id(authentication), accountId, cursor, limit);
  }
}
