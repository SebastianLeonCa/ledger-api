-- V7: índice para buscar las cuentas de un usuario (GET /accounts y al abrir una cuenta).
--
-- El índice único (user_id, currency) de V3 es PARCIAL (WHERE type = 'USER') y esas consultas no
-- incluyen esa condición, así que Postgres no podía usarlo: hacía Seq Scan sobre accounts.
-- Medido con 100.000 cuentas (docs/performance.md): 23,1 ms → 0,031 ms al listar.
CREATE INDEX accounts_user_id_created_idx ON accounts (user_id, created_at);
