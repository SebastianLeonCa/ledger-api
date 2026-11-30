package com.sebastianleon.ledger.accounts;

import com.sebastianleon.ledger.accounts.dto.AccountResponse;
import com.sebastianleon.ledger.accounts.dto.OpenAccountRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts")
class AccountController {

  private final AccountService accountService;

  AccountController(AccountService accountService) {
    this.accountService = accountService;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  AccountResponse open(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody OpenAccountRequest request) {
    return accountService.open(userId(jwt), request.currency());
  }

  @GetMapping
  List<AccountResponse> list(@AuthenticationPrincipal Jwt jwt) {
    return accountService.list(userId(jwt));
  }

  @GetMapping("/{accountId}")
  AccountResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId) {
    return accountService.get(userId(jwt), accountId);
  }

  private static UUID userId(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }
}
