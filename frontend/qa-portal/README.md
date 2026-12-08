# QA Portal — REQ-006

SPA Angular 21 en español, responsive, sin SSR, librerías UI ni store adicional. Fuentes contractuales: `Documentación/contracts/{testmanagement-v1.openapi.yaml,testexecution-v1.openapi.yaml,testevidence-v1.openapi.yaml,portal-security-v1.md}`. Todos los usuarios autenticados operan todos los proyectos; no se inventan roles ni membresías.

## Runtime aislado y comandos PowerShell

Node del frontend **24.23.0**, no el Node 26 del backend. Angular framework **21.2.27**, CLI/build **21.2.32**, TypeScript **5.9.3**, Keycloak JS **26.2.5**. Versiones comprobadas en metadatos oficiales npm; Angular 21 requiere TS >=5.9 <6 y admite Node 24. Runtime Docker oficial verificado. El lockfile fija dependencias transitivas.

Desde este directorio:

```powershell
$mount = "type=bind,source=$((Get-Location).Path),target=/workspace"
docker run --rm --mount $mount -w /workspace node:24.23.0-bookworm-slim npm ci --no-fund --no-audit
docker run --rm --mount $mount -w /workspace node:24.23.0-bookworm-slim npm run typecheck
docker run --rm --mount $mount -w /workspace -e NG_CLI_ANALYTICS=false node:24.23.0-bookworm-slim npm test -- --watch=false
docker run --rm --mount $mount -w /workspace -e NG_CLI_ANALYTICS=false node:24.23.0-bookworm-slim npm run build -- --stats-json
docker run --rm --mount $mount -w /workspace -p 127.0.0.1:4200:4200 -e NG_CLI_ANALYTICS=false node:24.23.0-bookworm-slim npm start -- --host 0.0.0.0
```

El puerto del host queda solo en loopback; el servidor CLI escucha dentro del contenedor. `ng serve` sirve la UI, **no** sustituye el gateway ni configura APIs reales. Pruebas nativas del builder `@angular/build:unit-test` con Vitest/jsdom. No hay script lint: no se afirma haberlo ejecutado. `typecheck` incluye código y tests; `build` verifica plantillas estrictas. Presupuestos CLI: initial warning 500 kB / error 1 MB, por estilo de componente 4/8 kB. Sin preloading; CRUD, ejecución y evidencias usan imports de rutas lazy.

En Docker Desktop se observó timeout de arranque de workers Vitest sobre el bind mount. La suite completa se ejecutó correctamente copiando temporalmente las fuentes y dependencias al filesystem nativo de un contenedor desechable (sin escribir fuera del frontend en el host):

```powershell
docker run --rm --mount "type=bind,source=$((Get-Location).Path),target=/source,readonly" -e NG_CLI_ANALYTICS=false node:24.23.0-bookworm-slim sh -c 'mkdir /workspace; cp -a /source/node_modules /workspace/; cp /source/package*.json /source/angular.json /source/tsconfig*.json /source/vitest.config.ts /workspace/; cp -a /source/src /source/public /workspace/; cd /workspace; npm run typecheck && npm test -- --watch=false'
```

## Configuración pública y Keycloak (operador)

`public/assets/app-config.example.json` es solo esquema de ejemplo; **todos los campos OIDC están vacíos deliberadamente**. Complete `public/assets/app-config.json` antes de construir o monte un JSON público sobre `/usr/share/nginx/html/assets/app-config.json` en despliegue. Sin configuración se muestra una pantalla de instrucciones, no sesión ficticia. Se requiere:

- `keycloakUrl`: URL pública Keycloak, HTTPS; HTTP solo localhost/127.0.0.1/IPv6 loopback local. No secretos, credenciales, query ni fragmento.
- `realm`, `clientId`: valores reales que el operador aprovisione; no se presupone que existan.
- `modelMode`: únicamente `MOCK`; visible en UI, no afirma ejecución IA real.
- `pollSeconds`: opcional, 120 por defecto, entero 10–300. Intervalo fijo 2 s; pausa al límite sin cambiar el estado de negocio; reanudación manual.

El operador deberá crear cliente público SPA con Standard Flow Code y PKCE S256, redirect URI locales exactas para las rutas del portal y logout URI del origen `/`, y configurar web origins sin comodines. Se usa `location.origin + rutaLocalValidada`; no redirect remoto configurable. El backend debe validar **access token**, issuer público exacto y audiencia de usuario; no usar ID token ni secreto SPA. Técnicos separados de usuario según contrato. Este proyecto no crea realm/usuarios/clientes ni arranca Keycloak y no lee credenciales.

Tokens y refresh solo en memoria, renovación concurrente compartida. No web storage. 401 elimina sesión, 403 informa denegación sin reautenticar ni repetir mutaciones. Logout limpia sesión y destruye vistas protegidas. Bearer solo al mismo origen y prefijos `/management/api/v1/`, `/execution/api/v1/`, `/evidence/api/v1/` permitidos; nunca URLs externas de evidencia.

Logout bloquea inmediatamente la UI y nuevas entregas de bearer, pero espera al adaptador antes de borrar sus tokens: `keycloak-js` 26.2.5 lee `idToken` para construir `id_token_hint` dentro de `logout` (con un `await` previo). La limpieza ocurre en `finally`, incluso ante error remoto; una renovación anterior queda invalidada por versión de sesión y se vuelve a limpiar al finalizar. No se valida aquí cierre real de sesión Keycloak.

Las vistas de recursos marcan `resourceIdentity` en sus rutas. Una estrategia acotada conserva la reutilización habitual salvo cambio de parámetros de identidad en esas rutas: entonces destruye el componente y cancela sus HTTP/polling con `takeUntilDestroyed`. Cambios de query/fragmento no fuerzan recreación. Tests con RouterTestingHarness navegan entre proyectos, aplicaciones, casos y ejecuciones sin redirigir a la raíz, comprueban cancelación y que las mutaciones usan el nuevo ámbito.

## Gateway propio (no Compose transversal)

```powershell
docker build -t qa-portal:req006 .
# Ejemplo de arranque SOLO cuando el operador tenga la red y los tres backends autenticados:
# docker run --rm -p 127.0.0.1:8080:8080 --network RED_AUTORIZADA `
#   -e KEYCLOAK_ORIGIN=ORIGEN_PUBLICO_SIN_RUTA qa-portal:req006
```

El nginx del frontend retira `/management`, `/execution`, `/evidence`; destinos DNS esperados `management:9090`, `execution:9092`, `evidence:9091`. Conectar **exclusivamente** perfiles `req006authenticated` con configuración explícita de issuer y audiencias separadas, nunca perfiles locales anónimos REQ-003/004/005. El frontend no verifica ni provisiona esa configuración del backend. No se publica `/internal`, legacy, Node, DB, Kafka o MCP. Una API desconocida/error nunca recibe fallback SPA.

`KEYCLOAK_ORIGIN` debe coincidir con el origen de `keycloakUrl` y se valida antes de arrancar nginx; vacío deja CSP solo mismo origen y permite pantalla de configuración. CSP no incluye unsafe-inline, unsafe-eval, HTML confiable ni orígenes comodín. Scripts, CSS y fuentes son locales; PNG vía Blob. TLS/HSTS en el terminador HTTPS autorizado, no se desactiva validación TLS. Alinear CSP y JSON es responsabilidad del operador.

## Comportamiento

- CRUD de proyectos, aplicaciones, ambientes y casos; páginas server-side de 20; versión enviada en PUT y query DELETE; conflictos conservan formulario y requieren recarga explícita. Eliminación con diálogo nativo accesible y servidor como autoridad sobre hijos.
- Excel: plantilla autenticada, `.xlsx` <=5 MiB, hoja Cases, 1000 filas. Validación frontend solo UX; el servidor valida archivo real. Se indica envío/validación pendiente, no porcentaje ficticio. Solo HTTP 201 con conteo/IDs válidos confirma importación; 422 muestra filas/columnas sin éxito parcial.
- Ejecución: ambiente paginado de la misma aplicación, revisión actual como precondición, UUID criptográfico por intención, sin retry automático. Fallo conserva la misma clave y cuerpo para repetición explícita; la lista permite comprobar resultado incierto.
- Estado, veredicto y progreso reales separados. Cancelar es **solicitar**, no confirmar. Historial paginado. Snapshot/resultado escapados como texto limitado a 32 000 caracteres por bloque; no gráficos ni métricas inventadas.
- Evidencia bajo demanda: referencia remota del resultado, metadatos AVAILABLE y mismo ámbito/hash/tamaño, luego GET bearer Blob PNG <=5 MiB. No se aceptan enlaces de terceros; objectURL revocado al ocultar/destruir. El backend verifica integridad criptográfica del contenido; el cliente comprueba MIME/tamaño, no acredita por sí solo custodia backend.
- Layout responsive, tablas desplazables, labels, foco visible, skip link, foco de navegación, estados con texto y color y anuncios de carga/error. No se afirma conformidad WCAG completa a partir de tests unitarios.

## Límites de verificación

Las pruebas aisladas no acreditan JWT backend, Keycloak real, importación real ni ejecución IA. Login/logout/renovación OIDC real y recorrido integrado quedan **NOT_RUN** hasta que el operador configure Keycloak y las APIs autenticadas. No se lanza stack ni se hacen solicitudes a perfiles anónimos como prueba de autenticación. Consultar el resultado de entrega para comandos y resultados efectivamente ejecutados.
