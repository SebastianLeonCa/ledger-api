package com.sebastianleon.ledger.auth;

import com.sebastianleon.ledger.auth.dto.UserResponse;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MeController {

  private final AuthService authService;

  MeController(AuthService authService) {
    this.authService = authService;
  }

  /** El filtro de Spring Security ya validó firma, exp e issuer; aquí solo leemos el sub. */
  @GetMapping("/api/v1/me")
  UserResponse me(@AuthenticationPrincipal Jwt jwt) {
    return authService.me(UUID.fromString(jwt.getSubject()));
  }
}
