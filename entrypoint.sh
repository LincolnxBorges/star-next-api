#!/bin/sh
set -e

# Converte o DATABASE_URL do Fly Managed Postgres para o formato JDBC.
# Fly entrega: postgres://user:pass@host:5432/db
# Spring precisa: jdbc:postgresql://host:5432/db + user/senha separados
if [ -n "$DATABASE_URL" ]; then
  DATABASE_USERNAME=$(echo "$DATABASE_URL" | sed -n 's|.*://\([^:]*\):.*|\1|p')
  DATABASE_PASSWORD=$(echo "$DATABASE_URL" | sed -n 's|.*://[^:]*:\([^@]*\)@.*|\1|p')
  DATABASE_URL="jdbc:postgresql://$(echo "$DATABASE_URL" | sed -n 's|.*@\(.*\)|\1|p')"
  export DATABASE_USERNAME DATABASE_PASSWORD DATABASE_URL
fi

# "$@" vai DEPOIS de -jar: são argumentos da aplicação, não da JVM.
# É isso que permite ao release_command do fly.toml rodar as migrations com
# `--spring.main.web-application-type=none`. Opções de JVM entram via
# JAVA_TOOL_OPTIONS (definido no [env] do fly.toml).
exec java -jar app.jar "$@"
