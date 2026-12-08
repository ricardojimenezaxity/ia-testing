# REQ-006 — identidad técnica para Evidence

Adaptador opt-in OAuth2 `client_credentials`, sin modificar motor, navegación ni
API interna. No despliega Keycloak, realm, gateway ni infraestructura. El modo
del motor sigue siendo **MOCK**. REQ-005 sigue anónimo y aislado por defecto.

## Interfaz exacta de configuración

El archivo confiable existente `/run/req005/config.json` conserva su ruta y los
controles root-owned/read-only. Para activar autenticación se exige
`profile: "req006"`, `evidenceUrl` explícita y el objeto estricto `evidenceAuth`:

```json
{
  "type": "oauth2-client-credentials",
  "tokenEndpoint": "https://identity.example/realms/REPLACE/protocol/openid-connect/token",
  "clientId": "REPLACE-node-evidence",
  "clientSecretFile": "/run/req006/secrets/node-evidence"
}
```

Ese objeto es el valor de `evidenceAuth`, no un formato alternativo de argumentos.
Ejemplo completo sin secretos: `src/config/req006/config.example.json`.
`profile` ausente o `req005` no admite `evidenceAuth`; `req006` incompleto falla
cerrado. No lee `.env`, tokens de usuario ni URLs de callback de un caller.
No hay clientId, secreto, endpoint o identidad de respaldo.

`profile: "req006"` es un campo dentro del JSON confiable: no selecciona otra
ruta de lectura ni cambia la atestación. `loadConfig()` sigue leyendo únicamente
`/run/req005/config.json`; cada ejecución sigue exigiendo
`/run/req005/isolation.json` con `profile: "req005"`, PASS y vinculación vigente
a runId, hostname e instanceId (máximo una hora). No existe bypass REQ-006.
No reutilizar una atestación antigua ni suponer que el runner REQ-005 acredita
una topología nueva con gateway/Keycloak; la validación operativa queda pendiente.

`evidenceUrl` es la base exacta confiable, HTTPS, con `/` final; admite el prefijo
del gateway, por ejemplo `https://gateway.example/evidence/`. Sólo se envía bearer
al POST relativo `api/v1/projects/{UUID}/executions/{UUID}/evidences`. No se siguen
redirecciones de token ni de Evidence. Nunca se agrega el token a la URL.

Ambos endpoints exigen HTTPS. La única excepción es
`evidenceAuth.allowHttpLoopback: true`, explícita para desarrollo, que permite
HTTP exclusivamente en `localhost`, `127.0.0.1` o `[::1]`. **No** permite HTTP
a `keycloak`, `host.docker.internal`, `evidence` u otro hostname Docker.
No se ha acordado una URL real Docker; usar HTTPS con certificado confiable o
coordinar un contrato nuevo antes de ampliar la excepción. Nunca desactivar TLS.

## Archivo secreto de runtime (no provisionado)

Crear/montar por mecanismo operativo autorizado un archivo local separado:
`/run/req006/secrets/node-evidence`. Este cambio **no crea ni lee secretos reales**.
Contenido: únicamente el secreto del cliente, 1–4096 bytes UTF-8, sin espacios,
controles ni salto final. No JSON, no valor por defecto, no secreto de usuario.
No se entrega archivo con una clave ficticia que pudiera usarse como fallback.

En runtime Linux: archivo regular root-owned sin escritura, sin permisos de otros
y sin ejecución (por ejemplo `0400`, o `0440` con grupo de runtime autorizado).
Los ancestros deben ser directorios root-owned, sin escritura de grupo/otros y
sin symlinks. Apertura `O_NOFOLLOW`, comprobación del descriptor y lectura acotada;
no se imprimen contenido ni errores nativos del filesystem. El proceso debe tener
permiso efectivo de lectura. Falla el arranque si no puede leer/validar el archivo.
No incluir secretos en imagen, frontend, configuración JSON, logs ni argumentos.

Ejemplo de permisos **a provisionar por el operador, no ejecutado aquí** para un
proceso UID 1000/GID 1000: archivo secreto `root:1000`, modo `0440`;
`/run/req006` y `/run/req006/secrets` `root:1000`, modo `0750`; los demás
ancestros deben permitir traversal sin escritura de grupo/otros. `0400 root:root`
no es legible por UID 1000 sin privilegios y por tanto falla cerrado.
El operador debe aplicar el equivalente a `chown 0:1000` y los modos indicados
al archivo y directorios correspondientes antes del arranque, y verificar los
UID/GID numéricos **dentro del contenedor**. Un mount read-only no garantiza por
sí solo propietario/modo, y un archivo `1000:1000` se rechaza aunque sea legible.
Verificar lectura efectiva como el usuario de runtime sin imprimir el contenido.
Node comprueba permisos; no ejecuta chown/chmod ni eleva privilegios.
El JSON y la atestación de `/run/req005` también deben ser legibles por ese
proceso y conservar los controles existentes root-owned/sin escritura de archivo
ni escritura de grupo/otros en el directorio. No se han aprovisionado ni probado
estos permisos Linux en esta entrega Windows.

## Token y coordinación con Java/Keycloak

POST form-urlencoded al endpoint exacto: `grant_type=client_credentials`,
`client_id`, `client_secret` (autenticación `client_secret_post`). No discovery,
refresh token, scope o parámetro `audience` implícito. El propietario debe configurar
el cliente confidencial y el mapper de audiencia en Keycloak. Evidence Java debe
validar issuer exacto, firma, vigencia, audiencia técnica **distinta** de la de
usuario y `azp` permitido para este cliente; concederle únicamente POST Evidence.
La política de todos los proyectos de usuarios no convierte al técnico en usuario.
Los valores reales de issuer/audience/clientId deben alinearse con Java y el dueño
de Keycloak; Node no inventa claims ni autentica tokens de entrada.

El proveedor acepta token bearer opaco de hasta 8192 caracteres, respuesta de
hasta 16000 bytes y `expires_in` entero 1–86400 segundos. Caché sólo en memoria,
skew del 10% (máximo 30 s), singleflight; al expirar vuelve a leer el secreto.
Timeout de red de 8 s incluyendo lectura del cuerpo, sin retry del token endpoint.
No persiste tokens ni registra respuestas, credenciales o cuerpos de errores.

401 de Evidence invalida la entrada correspondiente y permite una sola
readquisición dentro del máximo de tres envíos. 403 no refresca ni reintenta.
Los retries de transporte/5xx conservan cuerpo multipart serializado **idéntico**,
PNG y `Idempotency-Key=attemptId`; no repiten navegador ni cambian de identidad.
Error de autenticación no produce upload anónimo. Se mantienen las comprobaciones
de ámbito, hash, tamaño, MIME y AVAILABLE.

## Verificación y límites

Usar scripts existentes `req005:typecheck`, `req005:test`, `req002:typecheck`,
`req002:test`, `req001:test` y `build`; no se agregan dependencias o scripts.
Las pruebas de autenticación están en `tests/execution-http/evidence-auth.spec.ts`.
Usan dobles y servidores HTTP efímeros en loopback, con credenciales sintéticas,
no una integración Keycloak/Java. La validación real OIDC/JWT y la topología
autenticada quedan **NOT_RUN** hasta disponer del entorno autorizado.
La atestación de aislamiento REQ-005 sigue obligatoria e intacta; no se incluye
runner ni infraestructura REQ-006 que la produzca. Este adaptador no acredita
el arranque integral autenticado ni amplía la confianza Execution–Node.
