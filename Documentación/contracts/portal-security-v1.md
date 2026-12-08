# REQ-006 — Contrato de acceso del portal

Implementación autorizada el 2026-12-07. Angular 21, SPA pública con Authorization Code + PKCE S256, tokens en memoria. Keycloak local Docker será aprovisionado por el desarrollador: no se presupone instancia, realm, usuarios, clientes o claves existentes. Todos los usuarios autenticados con access token válido para las APIs del portal pueden operar sobre todos los proyectos; no se crean membresías, roles de usuario obligatorios ni permisos por proyecto. No autenticar con ID token.

## Superficie pública

El portal usa un mismo origen, con prefijos de gateway `/management`, `/execution` y `/evidence`, que se retiran antes de reenviar las rutas `/api/v1/...` existentes. Nunca proxy a rutas legacy, `/internal`, Node, broker, BD o MCP. Las tres APIs validan JWT por sí mismas: firma/algoritmo permitido, issuer exacto, expiración/nbf y audiencia configurada explícita para usuarios. No basta autenticación del proxy o guards Angular.

Los contratos REST existentes se conservan para perfiles locales previos; el perfil autenticado nuevo exige bearer. 401 token ausente/inválido; 403 token válido sin audiencia/acceso técnico requerido. No reproducir solicitudes mutantes automáticamente tras error. Descargar PNG mediante petición bearer/Blob, no token en URL ni rutas físicas. Modo MOCK visible; cancelación solicitada no implica confirmación, y los pendientes de REQ-005 se conservan.

## Configuración pública y entorno

Configurar URL Keycloak, realm, clientId público, redirect/logout permitidos y prefijos API. Son datos públicos de despliegue, no secretos. Los nombres de ejemplo que se entreguen no acreditan aprovisionamiento. Issuer debe ser coherente y accesible para navegador y backend; si se configura URL JWKS interna para resolver Docker, mantener validación del issuer público exacto, firma y audiencia. No desactivar TLS ni validación de certificados. HTTP solo para loopback de desarrollo explícito. CA corporativa por truststore autorizado.

Frontend y perfiles autenticados no deben arrancar como si existiera sesión válida cuando falta configuración. No se levanta Keycloak ni se configura su instancia automáticamente en este requerimiento. La prueba real OIDC queda pendiente hasta disponer del entorno del desarrollador; JWT simulados o claves sintéticas en tests no acreditan login real.

## Acceso técnico asíncrono

No persistir ni propagar indiscriminadamente tokens de usuario para trabajos asíncronos. Execution usa identidad técnica propia para consultar Management y verificar Evidence; Node usa identidad técnica para subir PNG a Evidence. Configurar emisor, audiencia y credenciales técnicas explícitas separadas de la SPA, por entorno/archivo secreto elegido, sin valores de respaldo ni secretos en ejemplos/logs/imagen.

La audiencia de usuario y la técnica deben ser distintas. El perfil autenticado permite a usuarios válidos el CRUD público global acordado; un token de cliente técnico solo tendrá rutas/métodos mínimos configurados (Execution: lectura Management/Evidence; Node: recepción Evidence). No habilitar un equivalente público anónimo. Los perfiles REQ-003/004/005 anteriores conservan su aislamiento original y no se publicarán a través del gateway.

Si un intercambio técnico no puede autenticarse dentro del alcance, fallar cerrado y documentar el bloqueo; no abrir la API protegida ni convertir el perfil inseguro en backend del portal. El control interno Execution–Node permanece solo en sus redes autorizadas y no se expone al portal; ampliar su identidad requiere contrato explícito, no un bypass de APIs públicas.

## Decisión de integración REQ-007

El desarrollador autorizó usar para la primera prueba la instancia existente `https://appdev.fuller.com.mx/dev/auth`, realm `omnicanal`, cliente público `omnicanal-web`, con PKCE y retornos locales confirmados. Esto reemplaza la previsión de aprovisionamiento local de REQ-006, no autoriza cambios en la instancia existente. Issuer esperado `https://appdev.fuller.com.mx/dev/auth/realms/omnicanal`; audiencia observada `account`, con restricción adicional al `azp` autorizado `omnicanal-web` porque esa audiencia no es exclusiva del portal. Mantener firma, issuer, tiempos y audiencia verificados. No guardar tokens o identificadores de sesión de la captura compartida.

Ingress y Kubernetes se difieren al despliegue posterior. Permanecen las identidades técnicas separadas y configuración fail-closed: no se suministraron sus credenciales ni audiencias efectivas y no se deducen de la SPA. Las pruebas sintéticas no acreditarán funcionamiento contra este Keycloak. Véase [REQ-007](../requirements/REQ-007.md).
