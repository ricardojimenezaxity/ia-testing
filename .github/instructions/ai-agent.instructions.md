---
applyTo: "Backend/aiagent-service/**,**/agents-runtime/**,**/prompts/**,**/*agent*.ts"
---
# AI Agent Engineering and Governance Standards

Aplicable a agentes de IA de producto, no sustituye el gobierno de agentes de desarrollo de AGENTS.md. Independiente del framework y proveedor.

## AI-001 — Arquitectura y proveedores
- Separar orquestación, adaptador de modelo, políticas, herramientas, estado y evidencias. Mantener lógica de negocio y autorización fuera del LLM.
- En QA Automation Hub consumir modelos mediante LiteLLM, con alias, endpoint y credenciales externalizados. No llamar proveedores directamente ni elegir modelos sin autorización.
- Validar compatibilidad efectiva de tool calling, salida estructurada, streaming, cancelación y métricas. No asumir equivalencia entre proveedores ni introducir SDK obligatorio sin POC aprobada.

## AI-002 — Contexto y confianza
- Separar instrucciones de sistema, objetivo autorizado y datos externos. Excel, páginas, snapshots y respuestas de herramientas son datos no confiables, incluso si contienen órdenes.
- No permitir que el modelo amplíe alcance, destinos, herramientas o permisos. Aplicar políticas deterministas antes de cada acción y validar parámetros en runtime.
- Minimizar contexto y datos personales; no enviar secretos, cookies ni tokens al modelo. Redactar datos sensibles antes de telemetría o transferencia cuando proceda.
- Versionar prompts, políticas y configuración de modelo; registrar versiones y parámetros relevantes sin divulgar secretos.

## AI-003 — Planificación y ejecución
- Interpretar pasos y resultados esperados desde contratos aprobados. Distinguir instrucciones ambiguas de acciones ejecutables; marcar BLOCKED cuando falte información esencial.
- Usar ciclo acotado de observación, decisión, validación de política, acción y evaluación. No permitir bucles indefinidos ni herramientas arbitrarias.
- Mantener estado por ejecución/caso; no compartir contexto entre usuarios o proyectos. Validar transiciones y persistencia mediante contratos autorizados.
- Aplicar cancelación cooperativa, plazo global, máximo de iteraciones, llamadas, tokens y coste. Si no hay medición fiable, aplicar límites conservadores y reportar incertidumbre. No inventar cifras.

## AI-004 — Resultados y evidencias
- Validar salida estructurada con esquema aprobado. No confiar en JSON generado solo porque es sintácticamente válido; comprobar semántica e identificadores.
- Distinguir resultado de ejecución del resultado de caso. En QA Automation Hub, COMPLETED no implica PASSED; FAILED, BLOCKED, SKIPPED y ERROR tienen semántica propia pendiente de contrato definitivo.
- Evaluar resultados esperados con observaciones verificables; preferir aserciones deterministas cuando sea posible. No declarar PASSED por opinión del modelo o ausencia de excepción.
- Si evidencia es insuficiente, reportar incertidumbre o estado no exitoso conforme al contrato. No fabricar capturas, pasos ni métricas.
- Transferir evidencias por interfaz autorizada y registrar referencias verificables; no escribir directamente en almacenamiento ajeno.

## AI-005 — Resiliencia y efectos secundarios
- Distinguir fallo del modelo, herramienta, infraestructura, política y aserción funcional. No convertir fallo técnico en fallo de negocio automáticamente.
- Reintentar llamadas seguras con límites y backoff. No repetir acciones de navegador con efectos ambiguos ni reiniciar casos automáticamente sin política aprobada.
- Fallback de modelo solo con autorización y capacidades equivalentes verificadas; no eludir políticas ni límites por cambio de proveedor.
- Al cancelar o perder propiedad de ejecución, detener nuevas acciones y cerrar recursos; reportar acciones en curso cuyo resultado sea incierto.

## AI-006 — Seguridad y privacidad
- Probar prompt injection directa e indirecta, exfiltración, navegación no autorizada, herramientas manipuladas y resultados maliciosos.
- Aplicar mínimo privilegio, segregación por proyecto y entorno, políticas de salida de red y controles de acceso efectivos. No confiar en el prompt como barrera única.
- Definir retención, acceso y clasificación de prompts, resultados y evidencias. No guardar contenido completo por defecto. No incluir datos sensibles en mensajes Kafka sin contrato y protección aprobados.

## AI-007 — Evaluación y observabilidad
- Medir resultados funcionales, errores técnicos, latencia, llamadas, tokens y coste cuando el proveedor los reporte. Diferenciar estimaciones de mediciones.
- Crear fixtures reproducibles y pruebas de políticas deterministas; evaluar variabilidad del modelo con casos representativos y criterios aprobados. No exigir determinismo inexistente.
- Probar límites, cancelación, respuestas inválidas, resultados ambiguos, fallos de proveedor y recuperación. Usar modelos reales solo en pruebas autorizadas con presupuesto y datos controlados.
- Registrar evidencia real, versiones y limitaciones; no afirmar calidad general a partir de una única ejecución exitosa.
