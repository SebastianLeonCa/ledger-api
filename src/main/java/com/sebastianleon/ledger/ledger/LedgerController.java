package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.ledger.TransferService.TransferCommand;
import com.sebastianleon.ledger.ledger.dto.DepositRequest;
import com.sebastianleon.ledger.ledger.dto.DepositResponse;
import com.sebastianleon.ledger.ledger.dto.TransactionPage;
import com.sebastianleon.ledger.ledger.dto.TransferRequest;
import com.sebastianleon.ledger.ledger.dto.TransferResponse;
import com.sebastianleon.ledger.security.IdempotencyKey;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class LedgerController {

  private final DepositService depositService;
  private final TransferService transferService;
  private final TransactionHistoryService historyService;

  LedgerController(
      DepositService depositService,
      TransferService transferService,
      TransactionHistoryService historyService) {
    this.depositService = depositService;
    this.transferService = transferService;
    this.historyService = historyService;
  }

  @PostMapping("/accounts/{accountId}/deposits")
  @ResponseStatus(HttpStatus.CREATED)
  DepositResponse deposit(
      @AuthenticationPrincipal Jwt jwt,
      @RequestHeader(value = IdempotencyKey.HEADER, required = false) String idempotencyKey,
      @PathVariable UUID accountId,
      @Valid @RequestBody DepositRequest request) {
    IdempotencyKey.require(idempotencyKey); // la deduplicación llega en el sprint 3
    return DepositResponse.from(
        depositService.deposit(
            userId(jwt), accountId, request.amount(), request.currency(), request.description()));
  }

  @PostMapping("/transfers")
  @ResponseStatus(HttpStatus.CREATED)
  TransferResponse transfer(
      @AuthenticationPrincipal Jwt jwt,
      @RequestHeader(value = IdempotencyKey.HEADER, required = false) String idempotencyKey,
      @Valid @RequestBody TransferRequest request) {
    IdempotencyKey.require(idempotencyKey);
    return TransferResponse.from(
        transferService.transfer(
            userId(jwt),
            new TransferCommand(
                request.fromAccountId(),
                request.toAccountId(),
                request.amount(),
                request.currency(),
                request.description())));
  }

  @GetMapping("/accounts/{accountId}/transactions")
  TransactionPage history(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID accountId,
      @RequestParam(required = false) String cursor,
      @RequestParam(required = false) Integer limit) {
    return historyService.history(userId(jwt), accountId, cursor, limit);
  }

  private static UUID userId(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }
}
