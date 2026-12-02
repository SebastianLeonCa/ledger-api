#!/bin/sh
# Entrypoint de la imagen. Sin argumentos arranca el API; con "migrate" corre las migraciones y
# termina (paso previo al deploy). Así Fly, docker compose o cualquier orquestador usan lo mismo.
set -e
JAVA_OPTS="-XX:MaxRAMPercentage=75 ${JAVA_OPTS:-}"
case "${1:-}" in
  migrate)
    exec java $JAVA_OPTS -cp "BOOT-INF/classes:BOOT-INF/lib/*" com.sebastianleon.ledger.migration.MigrateMain
    ;;
  *)
    exec java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher "$@"
    ;;
esac
