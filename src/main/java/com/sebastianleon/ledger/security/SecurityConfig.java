package com.sebastianleon.ledger.security;

import com.sebastianleon.ledger.security.hmac.ApiClientService;
import com.sebastianleon.ledger.security.hmac.HmacAuthenticationFilter;
import com.sebastianleon.ledger.security.hmac.HmacProperties;
import com.sebastianleon.ledger.security.hmac.NonceStore;
import com.sebastianleon.ledger.security.ratelimit.RateLimitFilter;
import com.sebastianleon.ledger.security.ratelimit.RateLimitProperties;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import java.time.Clock;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * API stateless: cada request se autentica con un JWT ({@code Authorization: Bearer}) o con una
 * firma HMAC (api_clients). Solo health y los endpoints de auth son públicos.
 *
 * <p>Orden de filtros: HMAC → JWT → rate limit (necesita saber quién es el usuario) → autorización.
 */
@Configuration
public class SecurityConfig {

  private static final String[] PUBLIC_AUTH_ENDPOINTS = {
    "/api/v1/auth/register",
    "/api/v1/auth/login",
    "/api/v1/auth/refresh",
    "/api/v1/auth/logout",
    "/api/v1/auth/2fa/verify"
  };

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      ProblemSecurityHandler problems,
      HmacAuthenticationFilter hmacFilter,
      RateLimitFilter rateLimitFilter)
      throws Exception {
    return http.csrf(csrf -> csrf.disable()) // sin cookies de sesión no hay CSRF que proteger
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth ->
            auth.requestMatchers("/actuator/health", "/actuator/health/**", "/error")
                .permitAll()
                .requestMatchers(HttpMethod.POST, PUBLIC_AUTH_ENDPOINTS)
                .permitAll()
                .anyRequest()
                .authenticated())
        .oauth2ResourceServer(oauth ->
            oauth
                .jwt(Customizer.withDefaults())
                .authenticationEntryPoint(problems)
                .accessDeniedHandler(problems))
        .exceptionHandling(e -> e.authenticationEntryPoint(problems).accessDeniedHandler(problems))
        .addFilterBefore(hmacFilter, BearerTokenAuthenticationFilter.class)
        .addFilterAfter(rateLimitFilter, BearerTokenAuthenticationFilter.class)
        .build();
  }

  @Bean
  HmacAuthenticationFilter hmacAuthenticationFilter(
      ApiClientService clients,
      NonceStore nonces,
      HmacProperties props,
      Clock clock,
      ProblemSecurityHandler problems) {
    return new HmacAuthenticationFilter(clients, nonces, props, clock, problems);
  }

  @Bean
  RateLimitFilter rateLimitFilter(
      ProxyManager<String> rateLimitBuckets,
      RateLimitProperties props,
      ProblemSecurityHandler problems) {
    return new RateLimitFilter(rateLimitBuckets, props, problems);
  }

  /**
   * Spring Boot registra todo bean de tipo Filter en el contenedor de servlets. Estos dos solo
   * deben correr dentro de la cadena de Spring Security (en el orden de arriba), no también por
   * fuera.
   */
  @Bean
  FilterRegistrationBean<HmacAuthenticationFilter> hmacFilterRegistration(
      HmacAuthenticationFilter filter) {
    FilterRegistrationBean<HmacAuthenticationFilter> registration =
        new FilterRegistrationBean<>(filter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  FilterRegistrationBean<RateLimitFilter> rateLimitFilterRegistration(RateLimitFilter filter) {
    FilterRegistrationBean<RateLimitFilter> registration = new FilterRegistrationBean<>(filter);
    registration.setEnabled(false);
    return registration;
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder(12);
  }
}
