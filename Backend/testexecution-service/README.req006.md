# Execution autenticado — REQ-006

Entrada `com.axity.testexecution.api.req006.Req006Application`, perfil exclusivo `req006authenticated`, opt-in. Conserva contratos y límites sintéticos REQ005: MOCK, fixture autorizado, sin reparar motor/cancelación, sin exponer Node/internal ni broker. Gateway same-origin retira `/execution`, solo `/api/v1`.

## Construcción

Java 21, Maven existente sin Wrapper, desde este componente:
`mvn -B -ntp verify -Dreq005.build.directory=.tmp/req006/build -Dstart-class=com.axity.testexecution.api.req006.Req006Application`

JAR `axity.testexecution-api/.tmp/req006/build/testexecution-api-1.0.0.jar`; `Dockerfile.req006` contexto componente, ARG `JAR_FILE`. No secretos en imagen. BD/Storage/Kafka migraciones y tópicos siguen los contratos aprobados.

## Variables

| Variable | Uso |
|---|---|
| `REQ006_ENABLED` | `true` obligatorio |
| `REQ006_BIND_ADDRESS` | Bind explícito interno o loopback |
| `REQ006_PORT` | Opcional 9092 |
| `REQ006_DB_URL` | PostgreSQL `jdbc:postgresql://<host>:<port>/<database>` sin query/credenciales |
| `REQ006_DB_USER`, `REQ006_DB_PASSWORD` | Config/secret externos; alternativa config tree `spring.datasource.password` |
| `REQ006_ISSUER` | Issuer público exacto, obligatorio |
| `REQ006_JWKS_URI` | JWKS fijo opcional, validación issuer público inalterada |
| `REQ006_USER_AUDIENCE` | Audiencia usuario, acceso público a todos los proyectos sin roles/membresías |
| `REQ006_TECHNICAL_AUDIENCE` | Audiencia técnica distinta, no concede operaciones públicas Execution |
| `REQ006_JWT_ALGORITHMS` | CSV obligatorio aprobado por despliegue, subconjunto RS256/384/512, ES256/384/512 |
| `REQ006_ALLOW_LOOPBACK_HTTP` | Por defecto false; permite HTTP solo localhost/127.0.0.1/::1 en issuer/JWKS/token endpoint |
| `REQ006_TOKEN_ENDPOINT` | Endpoint client_credentials fijo HTTPS; sin redirects |
| `REQ006_CLIENT_ID` | Identidad técnica Execution, debe coincidir con `azp` firmado y allowlist de Management/Evidence |
| `REQ006_CLIENT_SECRET_FILE` | Archivo secreto externo de solo lectura, montado, no persistido/copied a imagen/logs |
| `REQ006_MANAGEMENT_TECHNICAL_AUDIENCE` | Audiencia técnica de Management, distinta de usuario |
| `REQ006_EVIDENCE_TECHNICAL_AUDIENCE` | Audiencia técnica de Evidence, distinta de usuario |
| `REQ006_MANAGEMENT_URL` | Límite sintético conservado: `http://management:9090` (servicio autenticado, red interna) |
| `REQ006_EVIDENCE_URL` | Límite conservado: `http://evidence:9091` autenticado interno |
| `REQ006_NODE_URL` | Límite conservado: `http://aiagent:3000`, solo red autorizada, sin token usuario/técnico reenviado |
| `REQ006_FIXTURE_URL` | HTTP host `test-fixture`, sin query/userinfo/fragment, solo escenario aprobado |
| `REQ006_KAFKA_BOOTSTRAP_SERVERS` | Broker aislado autorizado, tópicos REQ005 existentes |

No se aprovisionan realm, clientes, usuarios, claves ni secretos. `<host>`, `<database>` son placeholders, no entorno real. Para Docker, resolver issuer público común; JWKS interno opcional requiere HTTPS certificado confiable y conserva issuer exacto. HTTP DNS interno de Keycloak no autorizado. CA corporativa: truststore JVM autorizado, nunca relajar TLS.

## Interservicio

`TechnicalTokens` usa RestClient existente: POST form `grant_type=client_credentials`, `client_id`, `client_secret`, `audience`. Configurar mappers/audiencias en Keycloak para que el access token contenga exactamente el destino necesario; el parámetro audience no sustituye configuración del servidor. Respuesta exige Bearer, expires_in 16..86400s y JWT firmado con issuer/tiempo correctos, audiencia solicitada y azp cliente Execution; rechaza audiencia usuario. Caché solo memoria separada por audiencia, renovación 15s antes de exp, sin refresh token ni fallback expirado; connect 3s/read 5s, sin reintentos ni redirects. Fallos seguros sin cuerpo remoto/secretos. No lee SecurityContext ni persiste tokens. Management y Evidence reciben bearer técnico solo en sus clientes dedicados; Node nunca lo recibe.

Management permite únicamente GET caso/ambiente por IDs/ancestros para azp Execution. Evidence únicamente GET referencia individual para azp Execution; Node upload usa su identidad separada y allowlist POST en Evidence. El canal Execution–Node permanece interno sin cambio contractual de identidad.

## Seguridad y limitaciones

Resource Server valida firma/algoritmo/issuer exacto/exp/nbf/subject/aud y `typ=Bearer`. Válido sin audiencia/acceso: 403; inválido/ausente: 401 Problem Details fijo sin SQL/tokens. Usuarios globales sin roles. Audiencias mixtas usuario/técnica denegadas. v1 bearer stateless, CSRF desactivado solo en esa cadena; segunda cadena deniega legacy/internal/docs. Sin CORS cross-origin, sin sesión ni tokens en query/logs/BD. Perfiles anteriores conservan su aislamiento y excluyen defaults de seguridad únicamente en sus entradas independientes. Hibernate validate, Liquibase existente, sin cambios de esquema.

Regresión PostgreSQL/Kafka requiere `REQ005_TEST_DB_URL/USER/PASSWORD` de BD 18 desechable (broker embedded). `PortalSecurityTest` usa filtro/decoder reales y RSA/JWKS efímeros; `TechnicalTokensTest` usa servidor loopback controlado, nunca credenciales reales. Login OIDC/Keycloak, gateway y recorrido técnico end-to-end: **NOT_RUN** hasta disponer del entorno del desarrollador. Los pendientes REQ005 no quedan resueltos por autenticación.
