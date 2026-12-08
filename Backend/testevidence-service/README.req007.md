# Evidence — integración REQ-007

Mantiene Java 21 / Spring Boot 4.2.0, módulos, almacenamiento y migraciones existentes.
Main: `com.axity.testevidence.api.req006.Req006Application`.
Arrancar con `--spring.profiles.active=req006authenticated,req007integration`.

```powershell
mvn -o -B -ntp '-Dreq005.build.directory=.tmp/req007/build' '-Dstart-class=com.axity.testevidence.api.req006.Req006Application' clean verify
```

JAR: `axity.testevidence-api/.tmp/req007/build/testevidence-api-1.0.0.jar`.
Reutilizar `Dockerfile.req006` con `JAR_FILE` apuntando a ese path y CMD con ambos
perfiles. Contexto Docker: este componente. No contiene secretos en imagen.
Verificación PostgreSQL propia desde raíz:
`& Backend/testexecution-service/scripts/verify-req007.ps1 -Component testevidence`.

## Identidad y configuración

Conservar variables de [REQ-006](README.req006.md), incluyendo raíz persistente propia,
BD, issuer, audiencias, algoritmos e IDs técnicos. Agregar
`REQ007_USER_CLIENT_IDS=omnicanal-web` para la primera prueba autorizada.
La lista es obligatoria en el overlay, sin fallback. Exigir también
`REQ006_EXECUTION_CLIENT_IDS` y `REQ006_NODE_CLIENT_IDS`, separados de usuarios.
Los valores técnicos reales siguen pendientes: no usar nombres sintéticos en perfil real.

Datos públicos proporcionados, sin consultar credenciales ni tokens:
`REQ006_ISSUER=https://appdev.fuller.com.mx/dev/auth/realms/omnicanal`,
`REQ006_USER_AUDIENCE=account`; claim de access token `typ=Bearer`.
La audiencia compartida no basta: `azp` de usuario debe estar permitido.
Se deniegan azp ausente/desconocido/técnico y audiencias mixtas usuario/técnica.
No se crean roles ni membresías: usuarios admitidos conservan acceso global.

Execution técnico: solo GET de metadatos individuales; Node técnico: solo POST a la
colección de evidencias. Ninguno descarga PNG como usuario. La audiencia técnica
debe ser distinta de `account`. Firma, issuer y tiempos se mantienen.
El upload técnico de Node debe atravesar el proxy HTTPS confiable configurado por
infraestructura, limitado a upload; no desactivar certificados. El HTTP interno Java
en red confiable no autoriza publicar un endpoint anónimo.

REQ-006 sin overlay sigue siendo compatible y permite opt-in `REQ006_USER_CLIENT_IDS`.
REQ-007 no arranca sin configuración explícita. No modifica Keycloak ni genera clientes.

## Verificación y límites

Reportes por módulo en `.tmp/req007/build/surefire-reports`; agregado en
`coverage-module/.tmp/req007/build/site/jacoco-aggregate/`.
Solo se incluyen datos JaCoCo de la construcción actual; se mantienen exclusiones previas.
La prueba de creación de symlink se omite cuando Windows no concede ese privilegio;
no equivale a validación Linux de esa rama. PostgreSQL temporal usa migraciones aprobadas,
sin H2 como sustituto. Las pruebas sintéticas no acreditan Keycloak real ni el recorrido
completo Node/proxy/portal. Secretos/clientes técnicos reales siguen pendientes.
