package com.sebastianleon.ledger.config;

import com.sebastianleon.ledger.demo.DemoProperties;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swagger UI en /swagger-ui.html; especificación en /v3/api-docs. */
@Configuration
public class OpenApiConfig {

  static final String BEARER = "bearerAuth";

  @Bean
  OpenAPI ledgerOpenApi(DemoProperties demo) {
    return new OpenAPI()
        .info(
            new Info()
                .title("ledger-api")
                .version("v1")
                .license(new License().name("MIT"))
                .description(description(demo)))
        .components(
            new Components()
                .addSecuritySchemes(
                    BEARER,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("Access token from POST /api/v1/auth/login (15 min)")))
        .addSecurityItem(new SecurityRequirement().addList(BEARER));
  }

  private static String description(DemoProperties demo) {
    String tryIt =
        demo.enabled()
            ? """

            **Try it:** `POST /api/v1/auth/login` with `%s` / `%s` (shared demo account, fake money), \
            copy `accessToken`, click **Authorize** and call `GET /api/v1/accounts`.
            """
                .formatted(demo.email(), demo.password())
            : "";
    return """
    Payments REST API with a double-entry ledger.

    - Amounts are integers in **minor units** (`1050` PEN = S/ 10.50).
    - Money-moving requests require an `Idempotency-Key` header; retries return the stored response.
    - Transfers above 1,000.00 require `X-TOTP-Code` (step-up auth).
    - Errors use RFC 7807 (`application/problem+json`) with a stable `code`.
    """
        + tryIt;
  }
}
