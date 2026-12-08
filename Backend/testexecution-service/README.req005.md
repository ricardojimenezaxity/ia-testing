# REQ-005 — ejecución local aislada

Implementación de `Documentación/contracts/execution-v1.md`. No es un despliegue productivo: sin Keycloak, solo fixture autorizado y proveedor MOCK. No publicar Java interno, PostgreSQL ni Kafka fuera de la topología Docker aislada.

## Construcción

Java 21, Spring Boot 4.2.0 y los siete módulos existentes. Desde la raíz:

```powershell
mvn -f Backend/testexecution-service/pom.xml '-Dreq005.build.directory=.tmp/req005/build' verify -B -ntp
mvn -f Backend/testmanagement-service/pom.xml '-Dreq005.build.directory=.tmp/req005/build' verify -B -ntp
mvn -f Backend/testevidence-service/pom.xml '-Dreq005.build.directory=.tmp/req005/build' verify -B -ntp
```

Salida alternativa evita interferencia observada del compilador IDE con `target/`; el build ordinario conserva `target`. Management/Evidence copian por defecto `axity.<servicio>-api/.tmp/req005/build/<servicio>-api-1.0.0.jar`. Execution usa `.tmp/req005/final/` (construir con `-Dreq005.build.directory=.tmp/req005/final`). `JAR_FILE` permite seleccionar otra salida. Contexto Docker: directorio del servicio. Runtime Temurin 21 fijado por digest consultado, usuario 10001:10001, PropertiesLauncher con main independiente. No descarga dependencias Maven al construir Docker.

## Configuración integrada

Todos requieren `REQ005_INTEGRATION_ENABLED=true`, perfil exclusivo y PostgreSQL `jdbc:postgresql://postgres:5432/<base>`. La exclusividad se comprueba al iniciar por el main independiente. Los perfiles loopback 003/004 no se relajan. Bases/usuarios por servicio; credenciales sintéticas externas, nunca valores predeterminados. Liquibase XML aplica las migraciones propias, metadata en public; SQL init desactivado, Hibernate sin DDL automático.

| Servicio | Main bajo `com.axity` | Perfil | Puerto |
|---|---|---|---|
| Management | `testmanagement.api.req005.Req005ManagementApplication` | req005integration | 9090 |
| Evidence | `testevidence.api.req005.Req005EvidenceApplication` | req005integration | 9091 |
| Execution | `testexecution.api.req005.Req005Application` | req005internal | 9092 |

Variables: `REQ005_MANAGEMENT_DB_{URL,USER,PASSWORD}`, `REQ005_EVIDENCE_DB_{URL,USER,PASSWORD}`, `REQ005_EXECUTION_DB_{URL,USER,PASSWORD}`. Evidence requiere `REQ005_EVIDENCE_STORAGE_ROOT`: volumen exclusivo escribible por UID/GID 10001, con multipart/staging/definitivos gestionados por Evidence.

Execution requiere `REQ005_MANAGEMENT_URL=http://management:9090`, `REQ005_EVIDENCE_URL=http://evidence:9091`, `REQ005_NODE_URL=http://aiagent:3000`, `REQ005_FIXTURE_URL` exacta de ambiente Management (host test-fixture, HTTP, sin credenciales/query/fragmento), `REQ005_KAFKA_BOOTSTRAP_SERVERS`. Los nombres/puertos de los tres servicios son exactos y no se admiten callbacks ni redirecciones. `REQ005_KAFKA_GROUP` opcional, predeterminado req005-execution-v1. Tópicos deben existir: qa.execution.requested.v1, qa.execution.invalid.v1. El arranque comprueba tópicos; no se usa autocreación como sustituto.

## Consistencia y recuperación

- Aceptación: ejecución, historial inicial y outbox en la misma transacción. Clave por proyecto y hash de UUID/precondición normalizados; repetición no relee Management. Snapshot de caso/ambiente en DTOs separados, sin atomicidad remota.
- Publicador marca published solo después del ACK Kafka. Reenvío conserva eventId; consumidor marca ready con transacción confirmada antes del offset. Inválidos generan diagnóstico saneado confirmado en invalid.v1, sin copiar payload potencialmente sensible. Reintentos acotados del handler; al agotarse, pausa con offset sin confirmar y requiere recuperación local explícita (reinicio del servicio después de corregir dependencia). No hay reintento automático del navegador.
- Lane única entre réplicas mediante advisory lock transaccional PostgreSQL; fila con lock, @Version, owner/fence/lease de 30 s. Kafka nunca bloquea esperando al navegador. Scheduler separado del listener, solo HTTP corto.
- Despacho registra instancia y marca durable antes de POST. POST ambiguo se reconcilia por GET del mismo intento, nunca se reenvía. Cambio de instancia/404/incomunicación se presenta ERROR incierto. Lease/fence impiden escrituras del propietario obsoleto. Una solicitud RUNNING puede quedar CANCEL_REQUESTED hasta cleanup confirmado; completar en carrera conserva la finalización real.
- Se persiste proyección explícita del resultado, no rutas locales/errores libres; PASSED exige IDs/schema/MOCK/cleanup coherentes, observed[0] exactamente igual al expectedText del snapshot y referencia Evidence validada remotamente AVAILABLE, PNG, tamaño/hash/ámbito. Un FAILED exige observación textual realmente distinta; resultados contradictorios producen ERROR/NODE_RESULT_INVALID. Incumplimiento Evidence tras éxito funcional produce COMPLETED/ERROR con EVIDENCE_VERIFICATION_FAILED, conservando functionalStatus=PASSED y el resultado funcional original; no DLT ni fallo funcional inventado. Se conservan durationMs/modelRequests/toolCalls validados; usage/actions remotos quedan excluidos de la proyección por no disponer aún de validación estructural completa de esos campos.

## Pruebas

`ExecutionServiceTest` y `ExecutionWorkerTest` prueban invariantes con mocks (no equivalen a integración real). `ExecutionPostgresKafkaTest` requiere `REQ005_TEST_DB_{URL,USER,PASSWORD}` con PostgreSQL 18 desechable en loopback; aplica XML aprobado y usa Kafka real embebido de la versión administrada por Boot. No requiere ni toca servicios compartidos. Comprueba rollback conjunto, HTTP/idempotencia/ámbito/historial, duplicados/outbox, DLT real, cancelación QUEUED tardía, fence, lease y reinicio incierto. Las dependencias HTTP de ese test son mocks; el recorrido navegador/Node/Evidence real corresponde a la topología de integración del orquestador.

Reportes Surefire: cada módulo `/.tmp/req005/build/surefire-reports/`; JaCoCo en `site/jacoco` del directorio de build y agregado en coverage-module. Las pruebas de integración opt-in no ejecutadas deben reportarse como NOT_RUN, nunca como PASS.
