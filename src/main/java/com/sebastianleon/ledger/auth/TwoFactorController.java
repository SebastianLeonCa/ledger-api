package com.sebastianleon.ledger.auth;

import com.sebastianleon.ledger.auth.dto.DisableTwoFactorRequest;
import com.sebastianleon.ledger.auth.dto.RecoveryCodesResponse;
import com.sebastianleon.ledger.auth.dto.TokenResponse;
import com.sebastianleon.ledger.auth.dto.TotpCodeRequest;
import com.sebastianleon.ledger.auth.dto.TwoFactorSetupResponse;
import com.sebastianleon.ledger.auth.dto.VerifyMfaRequest;
import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth/2fa")
class TwoFactorController {

  private final TwoFactorService twoFactor;

  TwoFactorController(TwoFactorService twoFactor) {
    this.twoFactor = twoFactor;
  }

  @PostMapping("/setup")
  TwoFactorSetupResponse setup(Authentication authentication) {
    return twoFactor.setup(userWithSession(authentication));
  }

  @PostMapping("/enable")
  RecoveryCodesResponse enable(
      Authentication authentication, @Valid @RequestBody TotpCodeRequest request) {
    return twoFactor.enable(userWithSession(authentication), request.code());
  }

  /** Público: es el segundo paso del login, todavía sin JWT. */
  @PostMapping("/verify")
  TokenResponse verify(@Valid @RequestBody VerifyMfaRequest request) {
    return twoFactor.verifyLogin(request.mfaToken(), request.code(), request.recoveryCode());
  }

  @PostMapping("/disable")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void disable(Authentication authentication, @Valid @RequestBody DisableTwoFactorRequest request) {
    twoFactor.disable(userWithSession(authentication), request.password(), request.code());
  }

  /** El 2FA es del humano: un api_client (HMAC) no puede activarlo ni quitarlo. */
  private static UUID userWithSession(Authentication authentication) {
    if (!(authentication instanceof JwtAuthenticationToken)) {
      throw new ApiException(
          ErrorCode.FORBIDDEN, "Two-factor can only be managed with a user access token");
    }
    return CurrentUser.id(authentication);
  }
}
