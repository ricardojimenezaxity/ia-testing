---
applyTo: "**/*.ts,**/*.mts,**/*.cts,**/*.js,**/*.mjs,**/*.cjs,**/package.json,**/package-lock.json,**/tsconfig*.json"
---
# Node.js and TypeScript Engineering Standards

Aplicar a componentes backend Node.js; no imponer estas reglas de arquitectura a Angular. Complementar AGENTS.md y los estándares MCP, IA y Kafka cuando correspondan.

## NJ-001 — Plataforma y dependencias
- En el backend de QA Automation Hub conservar Node.js 26.13.0 y TypeScript 5.6.3, Express, Sequelize, KafkaJS, Winston, Mocha, Chai y NYC y las versiones/dependencias existentes. Validar compatibilidad de SDK y runtime durante la implementación; no realizar downgrade ni sustituir frameworks sin justificación y autorización. Angular usa una versión Node.js independiente y compatible.
- Usar npm y lockfile versionado cuando sea la herramienta aprobada; instalaciones reproducibles con npm ci cuando exista lockfile. No editarlo manualmente. Justificar dependencias y revisar licencias y vulnerabilidades.
- Definir engines y scripts reproducibles. Elegir ESM o CommonJS según compatibilidad aprobada; no mezclar sin necesidad. No introducir frameworks sin justificación.

## NJ-002 — Arquitectura
- Conservar la estructura de Backend/aiagent-service/ (API, fachada, servicios, modelos y configuración). Separar responsabilidades de ejecución, políticas e integraciones dentro de ella, sin imponer una reorganización de puertos y adaptadores ni sustituir la arquitectura del arquetipo.
- Preferir composición, dependencias explícitas y módulos pequeños. No crear abstracciones sin utilidad. Preservar contratos y estructura existentes.
- En proyectos nuevos proponer estructura antes de implementarla. Identificadores en inglés, documentación en español según gobierno del repositorio.

## NJ-003 — Tipado y contratos
- Habilitar strict en TypeScript para proyectos nuevos. Evitar any, aserciones inseguras y supresiones sin justificación. Usar unknown en fronteras y estrechar tipos.
- Validar en runtime JSON, variables de entorno, mensajes y resultados de proveedores; el tipado estático no valida datos externos.
- Respetar esquemas versionados aprobados. No duplicar manualmente contratos compartidos si existe generación autorizada. Distinguir ausencia, null y valores vacíos.

## NJ-004 — Asincronía y recursos
- Usar async/await con manejo explícito de rechazos; evitar promesas abandonadas y concurrencia ilimitada.
- Propagar AbortSignal cuando el adaptador lo soporte; aplicar plazos finitos a I/O. Un timeout local no garantiza cancelación remota.
- Limitar colas, buffers, tamaño de payload y paralelismo. Evitar trabajo CPU intensivo o I/O síncrono en el event loop; evaluar workers cuando corresponda.
- Cerrar conexiones, streams y sesiones en finally; implementar apagado ordenado con plazo máximo y sin aceptar trabajo nuevo durante drenado.

## NJ-005 — Errores y resiliencia
- Clasificar errores de validación, autorización, dependencias, timeout, cancelación y fallos internos. Preservar causa sin exponer secretos.
- Reintentar solo fallos transitorios y operaciones seguras, con backoff, jitter, límite y presupuesto global. Reconciliar efectos ambiguos antes de repetir.
- No ocultar errores ni convertir excepciones en éxito. Distinguir fallo técnico de resultado funcional negativo.

## NJ-006 — Configuración y seguridad
- Validar configuración al inicio; externalizar endpoints, credenciales y límites. No incluir secretos en código, fixtures, logs ni mensajes.
- Aplicar autenticación y autorización en fronteras según contratos; validar emisor, firma, expiración y audiencia cuando corresponda. No confiar en identidad declarada por payload.
- Restringir destinos externos, redirecciones y acceso a red/archivos; prevenir SSRF, traversal e inyección de comandos. No construir shell a partir de entradas externas.
- Aplicar mínimo privilegio y límites de recursos. No desactivar TLS ni validación de certificados para resolver errores.

## NJ-007 — Archivos y evidencias
- Validar tamaño, formato y metadatos; usar streams cuando proceda. No confiar en nombres de archivo ni rutas externas.
- Usar almacenamiento temporal aislado por ejecución, limpieza controlada y permisos mínimos. No seguir enlaces simbólicos no confiables.
- Transferir evidencias por contrato aprobado; no acceder al almacenamiento definitivo de otro componente. Tratar capturas y trazas como potencialmente sensibles.

## NJ-008 — Observabilidad
- Logs estructurados con identificadores de correlación y ejecución; no registrar prompts, tokens de acceso, cookies ni payloads completos por defecto.
- Medir latencia, errores, concurrencia, colas y consumo de recursos. Evitar etiquetas de cardinalidad ilimitada. Propagar contexto de trazas según contrato.
- Separar readiness y liveness cuando aplique; no provocar reinicios por fallos transitorios de dependencias sin justificación.

## NJ-009 — Pruebas
- Probar casos positivos, negativos, límites, timeout, cancelación, concurrencia y errores. Usar dobles controlados para dependencias externas.
- Validar contratos en runtime y probar adaptadores con integración aislada autorizada. No usar servicios compartidos ni credenciales reales en fixtures.
- No deshabilitar pruebas ni reducir controles para obtener PASS. Mantener regresiones reproducibles y evitar esperas arbitrarias.

## NJ-010 — Entrega y verificación
- Ejecutar scripts existentes de lint, typecheck, build y test cuando estén autorizados; no inventar scripts ni resultados.
- Revisar diff, dependencias, archivos generados y compatibilidad. Reportar comandos reales, resultados, riesgos e impactos externos.
- Distinguir verificación documental, unitaria e integración real. No declarar VERIFIED si faltan comprobaciones obligatorias.
