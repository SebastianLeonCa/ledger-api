package com.sebastianleon.ledger.accounts;

import com.sebastianleon.ledger.accounts.dto.AccountResponse;
import com.sebastianleon.ledger.accounts.dto.OpenAccountRequest;
import com.sebastianleon.ledger.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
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
      Authentication authentication, @Valid @RequestBody OpenAccountRequest request) {
    return accountService.open(CurrentUser.id(authentication), request.currency());
  }

  @GetMapping
  List<AccountResponse> list(Authentication authentication) {
    return accountService.list(CurrentUser.id(authentication));
  }

  @GetMapping("/{accountId}")
  AccountResponse get(Authentication authentication, @PathVariable UUID accountId) {
    return accountService.get(CurrentUser.id(authentication), accountId);
  }
}
