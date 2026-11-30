-- V4: idempotency keys y clientes de API con firma HMAC.

CREATE TABLE idempotency_keys (
    user_id         UUID         NOT NULL REFERENCES users (id),
    idempotency_key VARCHAR(255) NOT NULL,
    -- SHA-256 de método + ruta + body: detecta si la misma key se reusa para otro request.
    request_hash    VARCHAR(64)  NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    response_status INT,
    response_body   JSONB,
    -- Quién tiene reservada la key y hasta cuándo. Si el proceso muere, la reserva vence y otro
    -- reintento puede tomarla (la transferencia no se hizo: iba en la misma transacción).
    claim_token     UUID         NOT NULL,
    locked_until    TIMESTAMPTZ  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    expires_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (user_id, idempotency_key),
    CONSTRAINT idempotency_keys_status_valid CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),
    CONSTRAINT idempotency_keys_completed_has_response
        CHECK ((status = 'COMPLETED') = (response_status IS NOT NULL AND response_body IS NOT NULL))
);

CREATE INDEX idempotency_keys_expires_at_idx ON idempotency_keys (expires_at);

CREATE TABLE api_clients (
    id                UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Identificador público que el cliente manda en X-Key-Id.
    key_id            VARCHAR(64)  NOT NULL,
    -- Secreto HMAC cifrado con AES-256-GCM: IV (12 bytes) || ciphertext || tag (16 bytes).
    secret_ciphertext BYTEA        NOT NULL,
    owner_id          UUID         NOT NULL REFERENCES users (id),
    name              VARCHAR(100) NOT NULL,
    status            VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    revoked_at        TIMESTAMPTZ,
    CONSTRAINT api_clients_key_id_unique UNIQUE (key_id),
    CONSTRAINT api_clients_status_valid CHECK (status IN ('ACTIVE', 'REVOKED')),
    CONSTRAINT api_clients_revoked_consistent CHECK ((status = 'REVOKED') = (revoked_at IS NOT NULL))
);

CREATE INDEX api_clients_owner_id_idx ON api_clients (owner_id);
