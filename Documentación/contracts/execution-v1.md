# Contratos locales REQ-005 — ejecución v1

Estado: contrato de implementación dentro del alcance autorizado el 2026-12-07. Un caso por ejecución, fixture sintético, modelo simulado, sin Keycloak. No publicar APIs internas ni broker en redes compartidas. Java posee Kafka y estado durable; Node conserva el motor y no consume Kafka.

## API pública Execution

Raíz `/api/v1/projects/{projectId}/executions`, proyecto UUID. POST exige `Idempotency-Key` con patrón `[a-zA-Z0-9_-]{1,80}` y JSON:

```json
{"applicationId":"UUID","caseId":"UUID","environmentId":"UUID"}
```

`expectedCaseRevision` entero positivo es opcional. POST 202 después del commit de ejecución/outbox, `Location` hacia el recurso. Repetición idéntica devuelve 200 y el recurso existente sin releer Management; diferencias 409. La huella se calcula sobre IDs/precondición normalizados, no sobre el snapshot mutable remoto.

GET colección paginada `page=0,size=20`, tamaño máximo 100, respuesta `{items,page,size,totalElements,totalPages}`, orden `createdAt,id`; filtro `status` opcional. GET `/{executionId}` devuelve recurso, GET `/{executionId}/history` historial paginado ordenado por secuencia. POST `/{executionId}/cancel` sin cuerpo devuelve 202 si queda solicitada, 200 si ya terminal/cancelada; no sobrescribe terminales. Recurso incluye IDs, snapshot, estado, veredicto, progreso, resultado, referencias Evidence, errores seguros y timestamps. IDs hijos se comprueban por ámbito, 404 si no coinciden. Problem Details seguro: 400 entrada, 404 ámbito, 409 conflicto, 422 caso/ambiente no soportado, 502 dependencia y 500 interno.

Snapshot: GET actuales Management de caso y ambiente bajo proyecto/aplicación. Guardar revisión, instrucciones, expectedText y URL/versiones utilizadas. No garantiza lectura atómica de ambos recursos ni historial remoto. No navegar a cualquier URL almacenada: solo fixture autorizado y modo de aserción explícito `semanticTextEquals` sobre `status` único. Expectativa no enviada al modelo.

## Ciclo de vida

Estados `QUEUED`, `RUNNING`, `CANCEL_REQUESTED`, `COMPLETED`, `CANCELLED`, `ERROR`. Veredicto independiente nullable `PASSED`, `FAILED`, `ERROR`, `BLOCKED`. Un resultado válido recibido puede ser COMPLETED/FAILED. Un fallo de coordinación, evidencia o cleanup no produce PASSED. `CANCELLED` exige que no se haya iniciado o parada/cleanup confirmados. Una carrera donde ya terminó se registra como finalización real, no cancelación ficticia.

Un único intento por ejecución. No reintentos automáticos del navegador, suites ni programación. El consumidor Kafka solo marca responsabilidad durable y confirma offset después del commit; el worker separado realiza HTTP. Marcar despacho durable antes de POST Node. Tras timeout no reenviar inicio: consultar el intento. Ausencia ambigua/reinicio del motor o propietario se registra ERROR incierto, no nueva navegación. La cancelación de QUEUED impide adquisición aunque llegue un mensaje retrasado. Claims/transiciones condicionales/versionadas evitan duplicados; un proceso obsoleto no puede persistir terminales posteriores.

## Kafka

Tópico local `qa.execution.requested.v1`, clave executionId, productor y consumidor Test Execution. Un mensaje pequeño UTF-8 JSON:

```json
{"schemaVersion":1,"eventId":"UUID","executionId":"UUID","projectId":"UUID"}
```

Outbox en la misma transacción que la solicitud. ACK antes de marcar publicado; misma identidad ante reenvío. Entrega al menos una vez y deduplicación durable, nunca exactly-once de efectos web. Sin capturas/snapshots/secretos en mensajes. Mensajes inválidos se transfieren de forma confirmada al tópico local `qa.execution.invalid.v1` antes de confirmar origen; fallo de transferencia no descarta mensaje. Los contratos/tópicos son de esta prueba, no aprovisionamiento productivo.

## API interna Node

Entrypoint independiente, Express existente. `GET /internal/v1/health` devuelve `{instanceId,mode:"MOCK"}`. `instanceId` cambia al reiniciar y no es autenticación. Execution lo registra antes de despachar.

`POST /internal/v1/executions/{executionId}` recibe:

```json
{
  "schemaVersion":1,
  "projectId":"UUID",
  "attemptId":"UUID",
  "instanceId":"UUID de health",
  "caseRevision":1,
  "case":{"schemaVersion":1,"executionId":"UUID de ruta","caseId":"UUID","environmentId":"UUID","instructions":"texto natural","expected":[{"kind":"semanticTextEquals","target":{"role":"status","occurrence":"unique"},"value":"Hola, Ana."}]}
}
```

Solo acepta instancia vigente y ambiente/destino confiable configurado; contexto extra no se inyecta en el schema estricto de caso. Misma identidad/cuerpo devuelve mismo intento sin nuevo navegador (202 nuevo, 200 repetido); diferencias 409. Capacidad inicialmente una ejecución activa; saturación 409 sin iniciar. Registro local acotado, sin BD propia: no implica durabilidad tras reinicio. Execution no vuelve a despachar en situación incierta.

`GET /internal/v1/executions/{executionId}?attemptId=...` y POST `/{executionId}/cancel?attemptId=...` devuelven:

```json
{"executionId":"UUID","attemptId":"UUID","instanceId":"UUID","status":"RUNNING","progress":{"sequence":1,"stage":"RUNNING"},"cleanupConfirmed":false,"result":null,"evidence":[],"errorCode":null}
```

Estados internos `RUNNING`, `CANCEL_REQUESTED`, `COMPLETED`, `CANCELLED`, `ERROR`. Progreso solo observado (etapas/contadores reales), sin porcentajes inventados. Resultado terminal conserva JSON del motor y referencias remotas; cancelación cooperativa requiere cleanup confirmado, y una acción ambigua no se presenta como parada segura. Errores sin payloads ni secretos; 404 desconocido implica reconciliación, no permiso para iniciar de nuevo. No se configura la CLI ni el startup legacy como servidor.

### Extensión compatible de estabilización REQ-007

Health podrá anunciar `capabilities: ["dispatch-deadline", "cancellation-confirmation"]`; la integración REQ-007 debe comprobarlas antes de exigir las nuevas garantías. El contrato previo aislado no se considera actualizado por omisión.

POST de inicio admite `dispatchDeadline` como instante ISO UTC calculado desde el lease durable. Node comprueba el vencimiento inmediatamente antes de admitir un intento nuevo o abrir navegador; deadline inválido/vencido se rechaza sin acción. La repetición de un intento ya conocido conserva su respuesta aunque el deadline original haya vencido, sin reiniciarlo ni cambiar el cuerpo aceptado. Java comprueba propiedad/fence/lease antes del despacho. El deadline reduce la ventana de un emisor obsoleto, pero no es fencing remoto absoluto ni cancela una acción ya iniciada. Una respuesta incierta se reconcilia, no se reenvía como nuevo inicio.

Las respuestas REQ-007 incorporan `cancellation: {requested, stopped, uncertainActions}` booleanos. CANCELLED exige requested=true, stopped=true, uncertainActions=false y cleanupConfirmed=true. Una acción de efecto desconocido produce ERROR con código seguro de incertidumbre, no cancelación confirmada. COMPLETED ya confirmado conserva el resultado real si gana la carrera. La extensión no añade reintentos, estados públicos o tablas de negocio.

## Evidence

Node transfiere los mismos bytes PNG finales mediante el contrato Evidence v1. Clave estable `attemptId` (un artefacto final por intento); proyecto/ejecución/caso deben coincidir. Validar id UUID, AVAILABLE, SHA-256/tamaño/tipo/ámbito antes de aceptar; no recapturar bajo la misma clave. Retornar referencia `{id,projectId,executionId,caseId,sha256,sizeBytes,mediaType,state}`. Un error de custodia o cleanup impide éxito completo. Execution conserva y comprueba las referencias de resultados exitosos. No acceso al filesystem de Evidence desde Node/Execution.

## Topología y validación

Perfil integrado específico: navegador/MCP/fixture sin acceso a Java, BD, Kafka o modelo. Node es el único puente de herramientas; servicio MCP no resuelve destinos internos arbitrarios. Redes separadas por función, sin puertos publicados salvo la API pública opcionalmente en loopback. Nuevos perfiles Java internos deben rechazar combinaciones y requerir configuración explícita de integración; conservar intactos los perfiles loopback anteriores. Solo modelo simulado, sin LiteLLM ni credenciales reales. Cambios de instancia y pérdida de propiedad no autorizan repetir efectos. Prueba integral del usuario posterior permanece pendiente.
