-- V2: usuarios y refresh tokens.

CREATE TABLE users (
    id                        UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    email                     VARCHAR(254) NOT NULL,
    password_hash             VARCHAR(100) NOT NULL,
    -- ACTIVE / LOCKED (bloqueo administrativo). El bloqueo temporal por intentos fallidos va en locked_until.
    status                    VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    totp_secret               VARCHAR(255),
    failed_login_count        INT          NOT NULL DEFAULT 0,
    failed_login_window_start TIMESTAMPTZ,
    lockout_count             INT          NOT NULL DEFAULT 0,
    locked_until              TIMESTAMPTZ,
    created_at                TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT users_email_unique UNIQUE (email),
    CONSTRAINT users_email_lowercase CHECK (email = lower(email)),
    CONSTRAINT users_status_valid CHECK (status IN ('ACTIVE', 'LOCKED')),
    CONSTRAINT users_failed_login_count_non_negative CHECK (failed_login_count >= 0),
    CONSTRAINT users_lockout_count_non_negative CHECK (lockout_count >= 0)
);

CREATE TABLE refresh_tokens (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- SHA-256 en hex del token; el token en texto plano nunca se guarda.
    token_hash  VARCHAR(64) NOT NULL,
    -- Todos los tokens que salen de un mismo login comparten family_id.
    family_id   UUID        NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    revoked_at  TIMESTAMPTZ,
    replaced_by UUID        REFERENCES refresh_tokens (id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT refresh_tokens_token_hash_unique UNIQUE (token_hash)
);

CREATE INDEX refresh_tokens_family_id_idx ON refresh_tokens (family_id);
CREATE INDEX refresh_tokens_user_id_idx ON refresh_tokens (user_id);
