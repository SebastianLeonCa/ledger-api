package com.sebastianleon.ledger.auth.dto;

/**
 * Respuesta de /auth/login: los tokens, o un desafío de 2FA si el usuario lo tiene activo. El
 * cliente distingue por el campo {@code mfaRequired}.
 */
public sealed interface LoginResponse permits TokenResponse, MfaRequiredResponse {}
