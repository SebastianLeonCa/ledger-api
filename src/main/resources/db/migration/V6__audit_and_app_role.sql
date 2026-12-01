-- V6: audit log append-only y rol de la aplicación con mínimo privilegio.
--
-- Flyway corre con el rol dueño de las tablas. La app se conecta con ${app_db_user}, que puede
-- leer y escribir pero NO modificar ni borrar el audit log ni el ledger. Un REVOKE al rol dueño
-- no serviría: el dueño (y un superusuario) siempre puede volver a darse permisos.

CREATE TABLE audit_events (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    -- NULL cuando no se sabe quién fue (p. ej. login con un email que no existe).
    actor_id    UUID,
    action      VARCHAR(64)  NOT NULL,
    resource_id VARCHAR(100),
    ip          VARCHAR(45),
    user_agent  VARCHAR(512),
    metadata    JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at  TIMESTAMPTZ  NOT NULL
);

CREATE INDEX audit_events_actor_created_idx ON audit_events (actor_id, created_at, id);

-- Defensa en profundidad: aunque alguien se conecte con el rol dueño, el trigger rechaza cambios.
CREATE TRIGGER audit_events_append_only
    BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW EXECUTE FUNCTION forbid_ledger_mutation();

-- La contraseña llega como placeholder de Flyway desde una variable de entorno; no está en el repo.
DO
$$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '${app_db_user}') THEN
        CREATE ROLE ${app_db_user} LOGIN PASSWORD '${app_db_password}';
    ELSE
        ALTER ROLE ${app_db_user} LOGIN PASSWORD '${app_db_password}';
    END IF;
END
$$;

GRANT USAGE ON SCHEMA public TO ${app_db_user};
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO ${app_db_user};
-- Tablas que crearán migraciones futuras: mismos permisos por defecto (revocar a mano si son append-only).
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_db_user};

-- La app no toca el historial de migraciones.
REVOKE ALL ON flyway_schema_history FROM ${app_db_user};
-- Append-only a nivel de permisos: la app solo puede leer e insertar.
REVOKE UPDATE, DELETE, TRUNCATE ON postings, journal_entries, audit_events FROM ${app_db_user};
