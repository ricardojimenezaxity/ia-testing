# Evidence autenticado — REQ-006

Entrada `com.axity.testevidence.api.req006.Req006Application`, perfil exclusivo `req006authenticated`, opt-in. Contrato Evidence v1 sin cambios. Gateway same-origin retira `/evidence`, solo reenvía `/api/v1`; nunca internal/legacy/docs ni perfiles REQ004/005 anónimos. Descarga PNG mediante petición Authorization bearer/Blob, no URL con token.

## Construcción

Java 21, Maven existente (sin Wrapper), desde este componente:
`mvn -B -ntp verify -Dreq005.build.directory=.tmp/req006/build -Dstart-class=com.axity.testevidence.api.req006.Req006Application`

JAR `axity.testevidence-api/.tmp/req006/build/testevidence-api-1.0.0.jar`, `Dockerfile.req006`, contexto este componente. `JAR_FILE` configurable; usuario no root 10001. Montar almacenamiento exclusivo Evidence con permisos adecuados; no compartirlo con Node/Execution.

## Entorno

| Variable | Uso |
|---|---|
| `REQ006_ENABLED` | `true` explícito obligatorio |
| `REQ006_BIND_ADDRESS` | Bind explícito interno/loopback |
| `REQ006_PORT` | Opcional, 9091 |
| `REQ006_DB_URL` | JDBC PostgreSQL `jdbc:postgresql://<host>:<port>/<database>` sin query/credenciales |
| `REQ006_DB_USER`, `REQ006_DB_PASSWORD` | Secretos/config externos, no imagen/CLI/logs |
| `REQ006_STORAGE_ROOT` | Ruta absoluta persistente exclusiva; subdirectorio multipart |
| `REQ006_ISSUER` | Issuer público exacto obligatorio |
| `REQ006_JWKS_URI` | Opcional, JWKS de confianza; issuer público sigue validándose exactamente |
| `REQ006_USER_AUDIENCE` | Audiencia usuario, permite upload/list/get/download para todos los proyectos sin roles |
| `REQ006_TECHNICAL_AUDIENCE` | Audiencia técnica Evidence distinta de usuario |
| `REQ006_EXECUTION_CLIENT_IDS` | Allowlist CSV obligatoria de claim `azp`, permite solo GET referencia individual |
| `REQ006_NODE_CLIENT_IDS` | Allowlist CSV obligatoria de `azp` Node, permite solo POST colección evidences |
| `REQ006_JWT_ALGORITHMS` | CSV obligatorio subconjunto RS256/384/512, ES256/384/512 aprobado por despliegue |
| `REQ006_ALLOW_LOOPBACK_HTTP` | Por defecto false, HTTP solo loopback explícito para issuer/JWKS |

No hay valores realm/client/audiencia de respaldo. Identificadores son elegidos/aprovisionados por el desarrollador. Node solicita client_credentials, debe recibir audiencia técnica Evidence y `azp` de su allowlist. No se requiere rol. Node no puede leer/descargar; Execution no puede subir/descargar/listar. Un cliente en ambas allowlists obtiene la unión: configurar identidades separadas. Audiencia mixta usuario/técnica se deniega y `azp` técnico no obtiene acceso usuario. No usar tokens de usuario para trabajos asíncronos.

HTTPS obligatorio salvo loopback autorizado explícitamente; un JWKS con DNS Docker interno debe usar HTTPS confiable. Override no modifica validación issuer. CA corporativa mediante truststore JVM autorizado, no bypass TLS. Para secretos BD puede usarse config tree Spring con `spring.datasource.password`, no archivos versionados. No se crea ni consulta Keycloak ni credenciales reales.

## Validación y límites

Resource Server valida firma, algoritmos, issuer, exp/nbf, subject/aud presentes y `typ=Bearer`. 401 ausente/inválido; 403 válido sin acceso. Problem Details fijo sin token, SQL, rutas ni mensajes remotos. Solo v1 bearer stateless desactiva CSRF; segunda cadena deniega todo lo demás. Sin CORS cross-origin, sin sesión. Ancestros, validación PNG, hash, límites y recuperación existentes sin cambios. Liquibase aprobado existente; sin migraciones nuevas.

`PortalSecurityTest` usa claves RSA efímeras y decoder/filtro reales con JWKS loopback. Regresión PostgreSQL requiere `REQ004_DISPOSABLE_DB=true` y `REQ004_DB_*` apuntando a una BD 18 nueva autorizada. Login Keycloak real, gateway y Node autenticado end-to-end: **NOT_RUN**, pendientes del entorno del desarrollador. No confundir pruebas sintéticas con OIDC real.
