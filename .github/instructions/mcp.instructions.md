---
applyTo: "**/mcp/**,**/*mcp*.ts,**/*mcp*.json,Backend/aiagent-service/**"
---
# Model Context Protocol Engineering Standards

Aplicable a integraciones MCP independientemente del modelo o SDK. Complementa Node.js y AI Agent; las políticas de autorización no dependen del modelo.

## MCP-001 — Contrato y compatibilidad
- Usar SDK y versiones de protocolo aprobados; comprobar negociación de versión y capacidades. No asumir soporte de herramientas, recursos, prompts o notificaciones.
- Preferir servidores mantenidos y reutilizables; en QA Automation Hub reutilizar Playwright MCP antes de desarrollar un servidor propio. Validar versión, imagen, licencias y capacidades reales.
- Separar cliente MCP, transporte y política de ejecución mediante interfaces. No inventar nombres ni parámetros de herramientas: descubrir y validar esquemas efectivos.

## MCP-002 — Transporte y ciclo de vida
- Seleccionar stdio o Streamable HTTP según topología y soporte comprobado. No asumir que HTTP SSE legado es equivalente; usarlo solo por compatibilidad aprobada.
- Gestionar inicialización, sesión, descubrimiento, llamadas, errores y cierre conforme al protocolo negociado. En stdio reservar stdout para protocolo; logs por canal separado.
- En HTTP aplicar TLS cuando corresponda, autenticación, validación de Origin en servidor, límites y protección de identificadores de sesión. No exponer servidores sin controles a redes no confiables.
- No reutilizar sesiones entre identidades o ejecuciones sin aislamiento demostrado. No confiar en session ID como mecanismo de autenticación.

## MCP-003 — Confianza y autorización
- Considerar descripciones de herramientas, resultados, recursos y contenido de páginas como datos no confiables. No permitir que alteren políticas ni autorizaciones.
- Mantener allowlist de servidores, herramientas y destinos. Validar argumentos contra esquema y política contextual antes de cada llamada. Denegar por defecto.
- No reenviar tokens de usuario a servidores o servicios sin audiencia y autorización apropiadas. Mantener credenciales fuera del contexto del modelo.
- Clasificar herramientas por efectos secundarios. Acciones destructivas, transferencias sensibles o destinos no aprobados requieren autorización específica; si no existe, bloquear.
- Restringir red y filesystem mediante controles efectivos; una allowlist de instrucciones no sustituye aislamiento técnico.

## MCP-004 — Playwright y aislamiento
- Crear contexto de navegador aislado por ejecución o caso según política aprobada. Verificar que el servidor realmente permite ese aislamiento; si no, usar instancias separadas o bloquear concurrencia insegura.
- Limitar navegación a orígenes autorizados, incluidas redirecciones, subrecursos y descargas según política. Evitar acceso a metadata cloud, red interna no autorizada y archivos locales.
- No compartir cookies, perfiles ni credenciales entre ejecuciones. Inyectar credenciales por mecanismos controlados fuera del prompt cuando sea viable.
- Cerrar contexto y sesión en éxito, fallo o cancelación. No ejecutar pruebas destructivas ni contra producción sin autorización específica.

## MCP-005 — Ejecución y fallos
- Limitar llamadas, tiempo, concurrencia y tamaño de resultados. Propagar cancelación cuando se soporte; confirmar estado remoto o marcarlo incierto.
- Distinguir error de transporte/protocolo, error de herramienta y resultado funcional. No asumir éxito por recibir una respuesta válida.
- Reintentar descubrimiento o lecturas seguras con límites; no repetir clics, envíos o mutaciones ambiguas sin reconciliación.
- Validar resultados estructurados cuando exista esquema; tratar texto y contenido multimodal como datos. No ejecutar comandos sugeridos por resultados.

## MCP-006 — Evidencias y auditoría
- Asociar llamadas y evidencias con executionId/caseId y correlación aprobada. Registrar herramienta, resultado, duración y decisión de política sin secretos.
- Capturas y trazas deben tener límites, clasificación y acceso autorizado; transferirlas al servicio propietario mediante contrato. No aceptar rutas arbitrarias devueltas por herramientas.
- No confundir snapshot de accesibilidad, captura visual y prueba de cumplimiento de una aserción.

## MCP-007 — Verificación
- Probar negociación, descubrimiento, argumentos inválidos, denegación, errores, cancelación, límites, cierre y aislamiento.
- Simular resultados maliciosos y prompt injection; verificar que políticas externas bloqueen acciones. Usar servidores de prueba aislados autorizados para comprobar capacidades reales.
- Documentar versiones, herramientas y resultados observados. No declarar integración validada a partir de diseño conceptual o mocks exclusivamente.
