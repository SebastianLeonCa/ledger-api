package com.sebastianleon.ledger.auth;

import com.sebastianleon.ledger.auth.dto.UserResponse;
import com.sebastianleon.ledger.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MeController {

  private final AuthService authService;

  MeController(AuthService authService) {
    this.authService = authService;
  }

  /** Spring Security ya autenticó el request (JWT o firma HMAC); aquí solo leemos el usuario. */
  @GetMapping("/api/v1/me")
  UserResponse me(Authentication authentication) {
    return authService.me(CurrentUser.id(authentication));
  }
}
