-- V5: TOTP 2FA y recovery codes.

-- La columna de V2 nunca se usó; la reemplazan columnas cifradas con AES-GCM (como api_clients).
ALTER TABLE users DROP COLUMN totp_secret;

ALTER TABLE users
    -- Secreto generado en /2fa/setup, aún sin confirmar con un código.
    ADD COLUMN totp_pending_secret_ciphertext BYTEA,
    -- Secreto activo tras /2fa/enable.
    ADD COLUMN totp_secret_ciphertext         BYTEA,
    ADD COLUMN totp_enabled_at                TIMESTAMPTZ,
    -- Último intervalo de 30 s usado: un código de ese intervalo o anterior se rechaza (anti-reuso).
    ADD COLUMN totp_last_used_step            BIGINT,
    ADD CONSTRAINT users_totp_enabled_consistent
        CHECK ((totp_enabled_at IS NULL) = (totp_secret_ciphertext IS NULL));

CREATE TABLE recovery_codes (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- SHA-256 del código normalizado; el código tiene 80 bits aleatorios.
    code_hash  VARCHAR(64) NOT NULL,
    used_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT recovery_codes_user_hash_unique UNIQUE (user_id, code_hash)
);
