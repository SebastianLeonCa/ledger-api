package com.sebastianleon.ledger.security.hmac;

import com.sebastianleon.ledger.common.error.ApiException;
import com.sebastianleon.ledger.common.error.ErrorCode;
import com.sebastianleon.ledger.security.CurrentUser;
import com.sebastianleon.ledger.security.hmac.dto.ApiClientResponse;
import com.sebastianleon.ledger.security.hmac.dto.CreateApiClientRequest;
import com.sebastianleon.ledger.security.hmac.dto.CreatedApiClientResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Gestión de api_clients. Solo con sesión de usuario (JWT): un api_client no puede crear otros. */
@RestController
@RequestMapping("/api/v1/api-clients")
class ApiClientController {

  private final ApiClientService service;

  ApiClientController(ApiClientService service) {
    this.service = service;
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  CreatedApiClientResponse create(
      Authentication authentication, @Valid @RequestBody CreateApiClientRequest request) {
    return service.create(userWithSession(authentication), request.name());
  }

  @GetMapping
  List<ApiClientResponse> list(Authentication authentication) {
    return service.list(userWithSession(authentication));
  }

  @DeleteMapping("/{clientId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void revoke(Authentication authentication, @PathVariable UUID clientId) {
    service.revoke(userWithSession(authentication), clientId);
  }

  private static UUID userWithSession(Authentication authentication) {
    if (!(authentication instanceof JwtAuthenticationToken)) {
      throw new ApiException(
          ErrorCode.FORBIDDEN, "API clients can only be managed with a user access token");
    }
    return CurrentUser.id(authentication);
  }
}
