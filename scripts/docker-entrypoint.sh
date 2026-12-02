#!/bin/sh
# Entrypoint de la imagen.
#   (sin argumentos)  arranca el API
#   migrate           corre las migraciones de Flyway y termina (paso previo al deploy)
# Con RUN_MIGRATIONS_ON_START=true, migra y SOLO si sale bien arranca el API: para plataformas
# sin paso previo al deploy (el plan gratuito de Render). Si la migración falla, el contenedor no
# arranca, el health check falla y la plataforma mantiene la versión anterior.
set -e
JAVA_OPTS="-XX:MaxRAMPercentage=75 ${JAVA_OPTS:-}"

migrate() {
  java $JAVA_OPTS -cp "BOOT-INF/classes:BOOT-INF/lib/*" com.sebastianleon.ledger.migration.MigrateMain
}

case "${1:-}" in
  migrate)
    migrate
    ;;
  *)
    if [ "${RUN_MIGRATIONS_ON_START:-false}" = "true" ]; then
      migrate
    fi
    exec java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher "$@"
    ;;
esac
