# Management autenticado — REQ-006

Entrada independiente `com.axity.testmanagement.api.req006.Req006Application`, perfil exclusivo `req006authenticated`, opt-in obligatorio. No se aprovisionan Keycloak, realm, clientes, usuarios ni claves. Solo publicar `/api/v1` mediante gateway same-origin que retire `/management`; nunca publicar entradas REQ003/005, legacy, Swagger o internal.

## Construcción

Desde este componente, Java 21 y Maven existente (no hay Wrapper):
`mvn -B -ntp verify -Dreq005.build.directory=.tmp/req006/build -Dstart-class=com.axity.testmanagement.api.req006.Req006Application`

JAR: `axity.testmanagement-api/.tmp/req006/build/testmanagement-api-1.0.0.jar`.
Dockerfile: `Dockerfile.req006`, contexto este componente, `JAR_FILE` permite otra ubicación. No hay secretos en imagen. No se construye ni despliega automáticamente.

## Variables de entorno

| Variable | Requisito / significado |
|---|---|
| `REQ006_ENABLED` | `true` explícito; ausente falla cerrado |
| `REQ006_BIND_ADDRESS` | Dirección explícita; contenedor interno o loopback local |
| `REQ006_PORT` | Opcional, 9090 |
| `REQ006_DB_URL` | JDBC PostgreSQL `jdbc:postgresql://<host>:<port>/<database>`; sin credenciales/query |
| `REQ006_DB_USER`, `REQ006_DB_PASSWORD` | Usuario/secret externo; no incorporarlos a imagen, argumentos CLI, logs ni ejemplos |
| `REQ006_ISSUER` | Issuer público exacto, incluido path realm; obligatorio |
| `REQ006_JWKS_URI` | Opcional, endpoint JWKS fijo de configuración confiable; conserva issuer exacto |
| `REQ006_USER_AUDIENCE` | Audiencia de access tokens de usuarios; todos acceden a todos los proyectos sin roles/membresías |
| `REQ006_TECHNICAL_AUDIENCE` | Audiencia técnica de Management, distinta de usuario |
| `REQ006_EXECUTION_CLIENT_IDS` | Allowlist CSV de `azp` de Execution; obligatoria, sin fallback |
| `REQ006_JWT_ALGORITHMS` | CSV obligatorio, subconjunto aprobado por despliegue de RS256/384/512 o ES256/384/512; nunca HS/none |
| `REQ006_ALLOW_LOOPBACK_HTTP` | `false` por defecto; `true` permite HTTP exclusivamente localhost/127.0.0.1/::1 en issuer/JWKS |

Los nombres `<host>`, `<database>`, `<issuer>`, `<audience>` son placeholders, no aprovisionamiento. Para Docker, resolver issuer público consistentemente; override JWKS interno permitido **solo HTTPS** con certificado/CA confiable. No se admite HTTP a DNS de servicio interno. Utilizar truststore JVM autorizado, nunca desactivar certificados. Secretos de BD también pueden inyectarse con config tree estándar Spring (`spring.datasource.password`), sin definir `REQ006_DB_PASSWORD` en archivos versionados.

## Política y compatibilidad

Firma y algoritmo permitidos, issuer exacto, exp obligatorio, nbf y subject/aud presentes, claim Keycloak `typ=Bearer`. Audiencia válida incorrecta: 403; token ausente/firma/issuer/tiempo inválidos: 401 Problem Details seguro. Audiencias mixtas usuario+técnica se deniegan. `azp` técnico conocido nunca se eleva por portar audiencia usuario. Execution únicamente GET de definiciones de caso/ambiente bajo sus ancestros; no listados ni mutaciones. Usuarios: operaciones públicas v1 existentes. Relaciones padre/hijo y restricciones de BD permanecen en servicios.

Dos cadenas independientes: v1 bearer stateless sin CSRF (no cookies), y denegación del resto sin relajar CSRF. Sin CORS cross-origin: portal y gateway mismo origen, sin `*`. Sin JWT en query, persistencia o logs. Los perfiles anteriores excluyen únicamente la autoconfiguración de seguridad recién añadida para preservar su aislamiento original; la entrada REQ006 habilita Spring Security explícitamente. Sin cambios estructurales BD ni changelogs.

Pruebas `PortalSecurityTest`: filtro bearer y decoder reales con RSA efímero/JWKS loopback; no son prueba de login. Regresión PostgreSQL requiere BD 18 desechable mediante variables `REQ003_TEST_DB_*`. Login/refresh/logout OIDC real y gateway con Keycloak del desarrollador: **NOT_RUN** hasta disponer del entorno. No declarar verificación integral por pruebas sintéticas.
