# Execution — integración y estabilización REQ-007

Se conservan Java 21, Boot 4.2.0, Maven multimódulo y main
`com.axity.testexecution.api.req006.Req006Application`.
Activar `--spring.profiles.active=req006authenticated,req007integration`.

```powershell
mvn -o -B -ntp '-Dreq005.build.directory=.tmp/req007/build' '-Dstart-class=com.axity.testexecution.api.req006.Req006Application' clean verify
```

JAR: `axity.testexecution-api/.tmp/req007/build/testexecution-api-1.0.0.jar`.
Reutilizar `Dockerfile.req006` con `JAR_FILE` igual a ese path, contexto este componente
y CMD con ambos perfiles. No requiere main o imagen base nuevos.

Desde raíz, `& Backend/testexecution-service/scripts/verify-req007.ps1 -Component testexecution`
ejecuta clean verify con PostgreSQL 18 temporal propio y Kafka embedded real.
También admite `testmanagement` y `testevidence`. Credenciales efímeras generadas en
memoria/entorno del proceso; recursos con nombres únicos y limpieza limitada a los
creados por el runner. No adopta ni borra datos/volúmenes retenidos REQ-005.

## Configuración exacta

Todas las variables de [REQ-006](README.req006.md) siguen vigentes.
Agregar `REQ007_USER_CLIENT_IDS=omnicanal-web`, obligatorio en REQ-007, y
`REQ006_EXECUTION_CLIENT_IDS` / `REQ006_NODE_CLIENT_IDS` obligatorios para excluir
clientes técnicos de permisos de usuario incluso ante una audiencia mal emitida.
No solapar IDs técnicos y de usuario. REQ-006 admite lista opcional
`REQ006_USER_CLIENT_IDS` por compatibilidad, sin imponerla al perfil anterior.

Información pública confirmada por el desarrollador:

- `REQ006_ISSUER=https://appdev.fuller.com.mx/dev/auth/realms/omnicanal`
- `REQ006_USER_AUDIENCE=account`
- Cliente usuario permitido `omnicanal-web`; claim de access token `typ=Bearer`.

`account` no es audiencia exclusiva QA: se verifica además allowlist `azp`.
Se mantienen firma, issuer exacto, exp/nbf, algoritmos y denegación de audiencias mixtas.
Usuarios admitidos tienen alcance global sin roles nuevos. TLS/certificados válidos;
JWKS fijo solo por configuración confiable, nunca por entrada del usuario.

Las audiencias técnicas de Management/Evidence deben diferir de `account`.
`REQ006_CLIENT_ID`, endpoint de tokens y archivo secreto externo siguen siendo
obligatorios, sin fallback a bearer de usuario. El cliente técnico tampoco puede
figurar entre usuarios permitidos. No se han proporcionado identidades/secretos
técnicos reales ni se aprovisiona Keycloak. No ejecutar el perfil real hasta contar
con ellos. El HTTP interno Java permanece restringido a los destinos/redes existentes;
no publicar Node/control/Kafka/BD a través del portal.

## Recuperación y límites

La responsabilidad durable y el despacho preceden al POST Node. Tras un despacho
ambiguo no se repite start; se consulta el mismo intento. Cambio de instancia Node
o 404 del intento termina en ERROR seguro, no segunda navegación. El fence de BD
rechaza escrituras de propietarios obsoletos y conserva CANCEL_REQUESTED ante polls
RUNNING concurrentes. Pruebas PostgreSQL cubren reinicio lógico antes/después del
despacho, misma instancia, cambio de instancia y ausencia de intento; el remoto se
simula en esa frontera, no se afirma reinicio de procesos Node reales por esas pruebas.

El overlay habilita `req007.require-node-confirmation=true`: health Node debe anunciar
`capabilities: ["dispatch-deadline", "cancellation-confirmation"]` antes de despachar.
POST agrega `dispatchDeadline` ISO UTC, exactamente el lease vigente, nunca mayor que
ahora + 30 segundos. Una comprobación transaccional inmediatamente antes de start
revalida owner/fence/lease/cancelación sin extender ese plazo. Node rechaza admisiones
nuevas vencidas; una consulta/repetición de intento existente no inicia otro navegador.
Java no repite POST tras un resultado ambiguo.

REQ-007 acepta CANCELLED solo con `cleanupConfirmed=true` y
`cancellation: {requested:true, stopped:true, uncertainActions:false}`. Ausencia,
tipos inválidos o incertidumbre producen ERROR / `CANCELLATION_UNCERTAIN`.
Ese código remoto específico se conserva sin copiar texto arbitrario. Un resultado
funcional válido se proyecta de forma segura; no se transforma en cancelación ficticia.
REQ-005/006 sin overlay no exigen los campos/capacidades nuevos.

El deadline reduce la ventana de un proceso obsoleto, pero no es fencing remoto perfecto:
persisten carreras después del preflight, HTTP en vuelo y dependencia de relojes.
No se afirma exactly-once ni atomicidad BD/HTTP. No hay columnas, enums o reintentos nuevos.

Reportes por módulo: `.tmp/req007/build/surefire-reports`.
Cobertura agregada: `coverage-module/.tmp/req007/build/site/jacoco-aggregate/`, con
entradas `.exec` solo del build actual, sin cambiar exclusiones de clases.
Login/refresh/logout Keycloak real, clientes técnicos reales y cadena autenticada
integral siguen pendientes; las claves/JWKS sintéticas no los acreditan.
