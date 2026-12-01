package com.sebastianleon.ledger.auth.dto;

/** Respuesta de login y refresh. Los tiempos van en segundos, como en OAuth 2.0. */
public record TokenResponse(
    String accessToken,
    String tokenType,
    long expiresIn,
    String refreshToken,
    long refreshExpiresIn)
    implements LoginResponse {

  @Override
  public String toString() {
    return "TokenResponse[accessToken=***, refreshToken=***]";
  }
}
