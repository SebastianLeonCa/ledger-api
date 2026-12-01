package com.sebastianleon.ledger.audit;

/** Acciones auditadas. El nombre se guarda tal cual en audit_events.action: no renombrar. */
public enum AuditAction {
  LOGIN_SUCCEEDED,
  LOGIN_FAILED,
  MFA_CHALLENGE_ISSUED,
  MFA_VERIFICATION_FAILED,
  RECOVERY_CODE_USED,
  TWO_FACTOR_ENABLED,
  TWO_FACTOR_DISABLED,
  REFRESH_TOKEN_REUSE_DETECTED,
  DEPOSIT_COMPLETED,
  TRANSFER_COMPLETED,
  API_CLIENT_CREATED,
  API_CLIENT_REVOKED
}
