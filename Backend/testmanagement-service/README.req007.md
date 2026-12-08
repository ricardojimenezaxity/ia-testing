# Management — integración REQ-007

Java 21 / Spring Boot 4.2.0, mismos módulos, migraciones y main
`com.axity.testmanagement.api.req006.Req006Application`.
Usar `--spring.profiles.active=req006authenticated,req007integration`.
El overlay no habilita un backend anónimo ni aprovisiona Keycloak.

## Construcción e integración

Desde este componente (Maven instalado; no existe Wrapper):

```powershell
mvn -o -B -ntp '-Dreq005.build.directory=.tmp/req007/build' '-Dstart-class=com.axity.testmanagement.api.req006.Req006Application' clean verify
```

JAR: `axity.testmanagement-api/.tmp/req007/build/testmanagement-api-1.0.0.jar`.
`Dockerfile.req006` admite ese path mediante `JAR_FILE`, con contexto este componente.
Sobrescribir su CMD con los dos perfiles indicados. La construcción no equivale a despliegue.
La verificación PostgreSQL temporal se ejecuta desde la raíz con
`& Backend/testexecution-service/scripts/verify-req007.ps1 -Component testmanagement`.
El runner genera credenciales sintéticas por proceso, usa PostgreSQL 18 propio y
migraciones existentes, y retira únicamente sus contenedores/redes; no toca volúmenes REQ-005.

## Configuración

Conservar todas las variables obligatorias de [REQ-006](README.req006.md).
Agregar `REQ007_USER_CLIENT_IDS`, CSV obligatorio; para la primera prueba autorizada:
`omnicanal-web`. También exigir `REQ006_EXECUTION_CLIENT_IDS` y
`REQ006_NODE_CLIENT_IDS` en los tres servicios: IDs técnicos reales por suministrar,
no nombres inventados. No pueden solaparse con la allowlist de usuarios.

Datos públicos comunicados por el desarrollador, no inferidos de una conexión:

- `REQ006_ISSUER=https://appdev.fuller.com.mx/dev/auth/realms/omnicanal`
- `REQ006_USER_AUDIENCE=account`
- Access token: claim `typ=Bearer`, `azp=omnicanal-web`.

`account` es compartida: audiencia sola no autoriza usuarios de otros clientes.
Se deniegan cliente ausente/no permitido, clientes técnicos con audiencia de usuario
y audiencias mixtas usuario/técnica. Firma, issuer, exp/nbf y algoritmos permanecen
validados. Sin roles/membresías nuevos: usuarios admitidos operan globalmente.

Audiencia técnica distinta de `account`, algoritmos, JWKS, redes y credenciales deben
configurarse explícitamente. HTTPS y truststore/CA válidos; nunca desactivar TLS.
La entrada autenticada no expone legacy, internal o Swagger. Execution técnico conserva
solo GET de definición de caso/ambiente; no CRUD, listados o importación.

REQ-006 sin overlay conserva su comportamiento previo; puede activar la restricción con
`REQ006_USER_CLIENT_IDS`. REQ-007 exige la lista sin fallback.

## Evidencia y límites

Reportes de cada módulo: `.tmp/req007/build/surefire-reports`.
Cobertura agregada: `coverage-module/.tmp/req007/build/site/jacoco-aggregate/`.
El agregado lee solo los `.exec` del directorio de construcción actual, sin cambiar
exclusiones de clases. No sumar reportes históricos de otros directorios.
JWT firmados sintéticos y JWKS loopback no acreditan login Keycloak real.
Identidades técnicas reales, login/refresh/logout y cadena autenticada completa:
pendientes del entorno y coordinación integral; no hay fallback anónimo.
