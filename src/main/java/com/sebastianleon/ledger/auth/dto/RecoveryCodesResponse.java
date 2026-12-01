package com.sebastianleon.ledger.auth.dto;

import java.util.List;

/** Se muestran UNA sola vez: el usuario debe guardarlos. Cada uno sirve una vez. */
public record RecoveryCodesResponse(List<String> recoveryCodes) {

  @Override
  public String toString() {
    return "RecoveryCodesResponse[" + recoveryCodes.size() + " codes]";
  }
}
