#!/bin/sh
set -eu
# No se deriva CSP de contenido remoto. El operador declara solo el origen público OIDC.
if [ -n "${KEYCLOAK_ORIGIN:-}" ]; then
  case "$KEYCLOAK_ORIGIN" in
    *[!a-zA-Z0-9:/.-]*) echo 'KEYCLOAK_ORIGIN inválido' >&2; exit 1 ;;
  esac
  if ! printf '%s' "$KEYCLOAK_ORIGIN" | grep -Eq '^(https://[a-zA-Z0-9.-]+(:[0-9]+)?|http://(localhost|127\.0\.0\.1)(:[0-9]+)?)$'; then
    echo 'KEYCLOAK_ORIGIN requiere un origen HTTPS, o HTTP loopback explícito, sin ruta.' >&2
    exit 1
  fi
fi
