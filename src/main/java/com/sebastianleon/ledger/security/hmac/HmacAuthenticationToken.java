package com.sebastianleon.ledger.security.hmac;

import java.util.List;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;

/** Resultado de una firma HMAC válida: el request actúa como el dueño del api_client. */
public class HmacAuthenticationToken extends AbstractAuthenticationToken {

  private final String ownerId;
  private final String keyId;

  public HmacAuthenticationToken(UUID ownerId, String keyId) {
    super(List.of());
    this.ownerId = ownerId.toString();
    this.keyId = keyId;
    setAuthenticated(true);
  }

  /** getName() devuelve esto: el id del dueño, igual que el {@code sub} de un JWT. */
  @Override
  public Object getPrincipal() {
    return ownerId;
  }

  @Override
  public Object getCredentials() {
    return null; // la firma ya se verificó; no guardamos nada sensible en el contexto
  }

  public String keyId() {
    return keyId;
  }
}
