-- V3: cuentas y ledger de doble entrada.

CREATE TABLE accounts (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    -- NULL solo para cuentas de sistema (SYSTEM_FUNDING).
    user_id    UUID        REFERENCES users (id),
    type       VARCHAR(16) NOT NULL,
    currency   CHAR(3)     NOT NULL,
    -- Saldo en unidades mínimas (céntimos). Es una caché de la suma de postings, verificable con la reconciliación.
    balance    BIGINT      NOT NULL DEFAULT 0,
    status     VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    version    BIGINT      NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT accounts_type_valid CHECK (type IN ('USER', 'SYSTEM')),
    CONSTRAINT accounts_status_valid CHECK (status IN ('ACTIVE', 'FROZEN')),
    CONSTRAINT accounts_currency_format CHECK (currency ~ '^[A-Z]{3}$'),
    -- Solo la cuenta de sistema puede quedar negativa (es el "origen" del dinero de los depósitos simulados).
    CONSTRAINT accounts_user_balance_non_negative CHECK (type = 'SYSTEM' OR balance >= 0),
    CONSTRAINT accounts_owner_matches_type CHECK ((type = 'USER') = (user_id IS NOT NULL)),
    -- Permite la FK compuesta desde postings: la moneda del posting tiene que ser la de su cuenta.
    CONSTRAINT accounts_id_currency_unique UNIQUE (id, currency)
);

-- Una cuenta por usuario y moneda; una cuenta de sistema por moneda.
CREATE UNIQUE INDEX accounts_user_currency_unique ON accounts (user_id, currency) WHERE type = 'USER';
CREATE UNIQUE INDEX accounts_system_currency_unique ON accounts (currency) WHERE type = 'SYSTEM';

CREATE TABLE journal_entries (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    type        VARCHAR(16)  NOT NULL,
    description VARCHAR(255),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by  UUID         REFERENCES users (id),
    CONSTRAINT journal_entries_type_valid CHECK (type IN ('DEPOSIT', 'TRANSFER', 'REVERSAL'))
);

CREATE TABLE postings (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    journal_entry_id UUID        NOT NULL REFERENCES journal_entries (id),
    account_id       UUID        NOT NULL,
    -- Positivo = crédito (entra dinero), negativo = débito (sale dinero).
    amount           BIGINT      NOT NULL,
    currency         CHAR(3)     NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT postings_amount_non_zero CHECK (amount <> 0),
    CONSTRAINT postings_account_currency_fk FOREIGN KEY (account_id, currency)
        REFERENCES accounts (id, currency)
);

-- Historial por cuenta ordenado por (created_at, id): sirve para ORDER BY ... DESC y para el cursor.
CREATE INDEX postings_account_created_idx ON postings (account_id, created_at, id);
CREATE INDEX postings_journal_entry_idx ON postings (journal_entry_id);

-- Defensa en profundidad 1: al hacer COMMIT, cada journal entry debe sumar exactamente 0.
-- DEFERRABLE INITIALLY DEFERRED: se evalúa al final de la transacción, cuando ya se insertaron todos sus postings.
CREATE FUNCTION check_journal_entry_balanced() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF (SELECT SUM(amount) FROM postings WHERE journal_entry_id = NEW.journal_entry_id) <> 0 THEN
        RAISE EXCEPTION 'journal entry % is unbalanced', NEW.journal_entry_id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END
$$;

CREATE CONSTRAINT TRIGGER postings_balanced
    AFTER INSERT ON postings
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_journal_entry_balanced();

-- Defensa en profundidad 2: el ledger es append-only. Las correcciones se hacen con asientos de reversa.
CREATE FUNCTION forbid_ledger_mutation() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    -- SQLSTATE por defecto de RAISE (P0001): otros como 42501 hacen que Spring lo reporte como "bad SQL grammar".
    RAISE EXCEPTION '% is append-only: % is not allowed', TG_TABLE_NAME, TG_OP;
END
$$;

CREATE TRIGGER postings_append_only
    BEFORE UPDATE OR DELETE ON postings
    FOR EACH ROW EXECUTE FUNCTION forbid_ledger_mutation();

CREATE TRIGGER journal_entries_append_only
    BEFORE UPDATE OR DELETE ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION forbid_ledger_mutation();

-- Cuentas de sistema para depósitos simulados, una por moneda soportada.
INSERT INTO accounts (type, currency) VALUES ('SYSTEM', 'PEN'), ('SYSTEM', 'USD');
