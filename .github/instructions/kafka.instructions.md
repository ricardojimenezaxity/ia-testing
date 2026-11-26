---
applyTo: "**/*kafka*/**,**/*Kafka*.java,**/*kafka*.ts,**/*producer*.ts,**/*consumer*.ts,**/events/**,**/*asyncapi*.yaml,**/*asyncapi*.yml,**/*asyncapi*.json"
---
# Kafka Engineering Standards

Estándar compartido para Java y Node.js. Consultarlo explícitamente en toda actividad de mensajería aunque el patrón applyTo no coincida. No define tópicos ni contratos de negocio aprobados.

## KF-001 — Contratos y propiedad
- Definir propietario, productores, consumidores, finalidad, clave, esquema, compatibilidad, retención y política de errores antes de implementar. Usar AsyncAPI y esquemas versionados cuando estén aprobados.
- Distinguir comandos de eventos; no usar nombres que oculten intención. No cambiar tópicos, particiones o contratos compartidos unilateralmente.
- Definir envelope y metadatos de correlación, identidad de evento, versión y fecha conforme al contrato; no imponer campos no aprobados. Validar payload en runtime.
- Mantener mensajes pequeños; transferir archivos y evidencias mediante servicio propietario y referencias autorizadas, no blobs grandes en Kafka.

## KF-002 — Particiones y orden
- Elegir clave según unidad de orden requerida y distribución. Kafka garantiza orden dentro de una partición, no globalmente.
- Evaluar hot partitions, paralelismo, número de consumidores y crecimiento. Cambiar particiones puede alterar asignación de claves; planificar compatibilidad.
- No asumir orden entre tópicos ni entre productores independientes; usar versión o secuencia de estado cuando el dominio lo requiera.

## KF-003 — Producción fiable
- Configurar confirmaciones, idempotencia del productor y límites según cliente/broker aprobados; comprobar capacidades efectivas de ambos SDK.
- No declarar publicación exitosa antes de confirmación. Distinguir timeout de rechazo definitivo; reconciliar resultado incierto.
- Si una operación de BD y publicación deben ser consistentes, evaluar transactional outbox con diseño aprobado; no asumir atomicidad entre Kafka y BD/HTTP.
- No habilitar creación automática de tópicos como sustituto de aprovisionamiento gobernado en entornos compartidos.

## KF-004 — Consumo e idempotencia
- Diseñar para entrega al menos una vez y duplicados; no prometer exactly-once de efectos externos por configuración Kafka.
- Confirmar offsets solo después de resultado duradero o transferencia fiable a mecanismo de recuperación aprobado. No confirmar trabajo pendiente únicamente por recepción.
- Definir identidad de deduplicación y persistencia apropiada; no usar memoria local como única garantía tras reinicio. Coordinar idempotencia con efectos de negocio.
- Manejar rebalances, pérdida de propiedad, shutdown y concurrencia. Evitar confirmar offsets posteriores a mensajes no resueltos de la misma partición.

## KF-005 — Trabajos prolongados y cancelación
- No mantener una llamada de consumo bloqueada durante pruebas largas sin diseño compatible con heartbeats, polling y rebalances del cliente.
- Evaluar entrega duradera a ejecutor, leases/fencing y recuperación según arquitectura aprobada. No confirmar offset antes de que exista responsabilidad duradera sobre el trabajo.
- Distinguir cancelación solicitada de cancelación efectiva. No asumir que un evento cancela una acción remota ya iniciada. Resolver carreras entre cancelación y finalización mediante reglas de estado aprobadas.
- Ante pérdida de propiedad detener nuevas acciones; no repetir pruebas con efectos secundarios ambiguos sin reconciliación. No usar el offset como único identificador de ejecución.

## KF-006 — Errores y recuperación
- Clasificar errores transitorios, permanentes, incompatibilidad de esquema y fallos de negocio. Aplicar retry acotado con backoff y jitter; no crear bucles infinitos.
- Definir retry topics o DLT cuando se aprueben; considerar impacto sobre orden y duplicados. No enviar fallos funcionales normales a DLT automáticamente.
- Confirmar offset de origen solo tras entrega fiable a recuperación según política. Si falla esa entrega, no descartar el mensaje silenciosamente.
- Reprocesamiento y replay requieren autorización, alcance, deduplicación y evaluación de efectos secundarios. Proteger datos sensibles también en DLT.

## KF-007 — Seguridad y configuración
- Externalizar brokers, credenciales, grupos y límites. Aplicar TLS/SASL y ACL de mínimo privilegio según entorno; no desactivar validación de certificados.
- Segregar identidades de productores y consumidores según arquitectura. No confiar en identidad o autorización declarada por el payload.
- Definir retención, clasificación y acceso. No incluir secretos ni evidencias sensibles innecesarias. Configuración local KRaft no implica configuración productiva equivalente.

## KF-008 — Observabilidad
- Medir lag, errores, rebalances, latencia de procesamiento, retries y DLT; correlacionar con identificadores de ejecución sin registrar payloads sensibles.
- Distinguir disponibilidad del broker, progreso del consumidor y resultado funcional. Alertas y umbrales deben responder a objetivos aprobados.

## KF-009 — Pruebas y entrega
- Probar serialización, compatibilidad Java/Node.js, claves, duplicados, fallos antes/después de confirmación, rebalance, cancelación, mensajes inválidos y recuperación.
- Usar broker aislado autorizado para integración; mocks no demuestran semántica real de offsets o rebalances. No consumir grupos compartidos ni publicar mensajes reales sin autorización.
- Registrar versiones de broker/clientes, comandos y evidencia. Reportar cambios de contrato y aprovisionamiento al orquestador; no declarar VERIFIED con validaciones obligatorias pendientes.
