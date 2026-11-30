package com.sebastianleon.ledger.security;

import java.util.UUID;
import org.springframework.security.core.Authentication;

/**
 * Id del usuario autenticado, venga de un JWT (claim {@code sub}) o de una firma HMAC (el dueño del
 * api_client). En ambos casos Spring Security lo expone como {@code getName()}.
 */
public final class CurrentUser {

  private CurrentUser() {}

  public static UUID id(Authentication authentication) {
    return UUID.fromString(authentication.getName());
  }
}
