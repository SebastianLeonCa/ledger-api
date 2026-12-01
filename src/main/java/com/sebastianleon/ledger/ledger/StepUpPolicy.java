package com.sebastianleon.ledger.ledger;

import com.sebastianleon.ledger.auth.TwoFactorService;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.hmac.HmacAuthenticationToken;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Step-up auth: la sesión alcanza para montos chicos; por encima del umbral se pide además un
 * código TOTP en el mismo request. Sin 2FA activo, o desde un api_client (que no puede tipear un
 * código), las transferencias grandes no se permiten.
 */
@Component
class StepUpPolicy {

  static final String HEADER = "X-TOTP-Code";

  private final TwoFactorService twoFactor;
  private final StepUpProperties props;

  StepUpPolicy(TwoFactorService twoFactor, StepUpProperties props) {
    this.twoFactor = twoFactor;
    this.props = props;
  }

  void checkTransfer(Authentication authentication, UUID userId, long amount, String totpCode) {
    if (amount <= props.transferThreshold()) {
      return;
    }
    if (authentication instanceof HmacAuthenticationToken) {
      throw new ApiException(
          ErrorCode.STEP_UP_REQUIRED,
          "API clients cannot transfer more than " + props.transferThreshold() + " minor units");
    }
    twoFactor.verifyStepUp(
        userId, totpCode, "transfer more than " + props.transferThreshold() + " minor units");
  }
}
