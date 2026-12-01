package com.sebastianleon.ledger.auth.dto;

/**
 * {@code secret} en base32 para ingresarlo a mano; {@code otpauthUri} y {@code qrCodeDataUri} para
 * escanearlo. Queda pendiente hasta confirmarlo con /2fa/enable.
 */
public record TwoFactorSetupResponse(String secret, String otpauthUri, String qrCodeDataUri) {

  @Override
  public String toString() {
    return "TwoFactorSetupResponse[secret=***]";
  }
}
