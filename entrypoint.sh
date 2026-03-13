#!/bin/sh

# Convert Fly.io Managed Postgres DATABASE_URL to JDBC format
# Fly provides: postgres://user:pass@host:5432/db
# Spring needs: jdbc:postgresql://host:5432/db + separate user/pass

if [ -n "$DATABASE_URL" ]; then
  # Extract username
  export DATABASE_USERNAME=$(echo "$DATABASE_URL" | sed -n 's|.*://\([^:]*\):.*|\1|p')
  # Extract password
  export DATABASE_PASSWORD=$(echo "$DATABASE_URL" | sed -n 's|.*://[^:]*:\([^@]*\)@.*|\1|p')
  # Convert to JDBC URL
  export DATABASE_URL="jdbc:postgresql://$(echo "$DATABASE_URL" | sed -n 's|.*@\(.*\)|\1|p')"
fi

exec java "$@" -jar app.jar
