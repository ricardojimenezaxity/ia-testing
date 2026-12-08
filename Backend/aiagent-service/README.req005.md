# REQ-005 — entrada interna del motor

Entrada Express independiente del startup legacy. No carga `.env`, no conecta Kafka,
PostgreSQL ni Elasticsearch. Java conserva el estado durable y la propiedad del intento.
Se reutilizan `execute`, `LiteLlmModel`, las políticas y `McpSession` de REQ-002.
El proveedor HTTP sintético escucha solo en loopback del proceso: **MOCK, no inferencia**.
Las expectativas siguen privadas para el evaluador; no se envían al proveedor.

## Comandos locales

```powershell
npm run req005:typecheck
npm run req005:test
npm run req002:test
npm run req001:test
```

No hay script lint definido. `req005:start` requiere contenedor aislado y configuración
root-owned en `/run/req005/config.json`; no existe variable para omitir el preflight.
`GET /internal/v1/health` está disponible antes de recibir la atestación; cada ejecución
exige atestación root-owned vigente, ligada al proceso, hostname y runId.

## Semántica

- Nuevo POST devuelve 202/RUNNING; repetición exacta devuelve 200 sin abrir navegador.
- Mismo executionId con cuerpo distinto, attemptId reutilizado, instancia distinta,
  ejecución concurrente o registro lleno: 409. No hay cola oculta ni TTL/evicción.
- El registro no es durable: al reiniciar cambia instanceId. Un 404 no autoriza replay.
- Progreso por etapas/contadores reales y secuencia, sin porcentaje.
- Cancelación cooperativa: detener acciones nuevas, cerrar sesión y confirmar cleanup.
  Mutaciones de resultado desconocido terminan ERROR incierto, no CANCELLED ficticio.
- PNG final enviado por multipart a Evidence; `attemptId` es Idempotency-Key.
  Reintentos acotados solo de bytes idénticos. Se validan ámbito, UUID, AVAILABLE,
  SHA-256, tamaño y MIME. No se escribe en filesystem de Evidence.
- Error de evidencia/cleanup conserva resultado funcional pero impide éxito técnico.
- Registro lleno requiere drenado/reinicio coordinado por Execution, nunca replay.

## Perfil integrado

Archivos propios en `infrastructure/compose.req005.yaml`, `verify.req005.ps1`,
`run.req005.ps1` y `req005-driver.cjs`. El driver crea fixtures mediante Management REST
y verifica referencias mediante metadata y descarga Evidence REST, no mediante SQL.

Prerequisitos: JAR empaquetado por el propietario Java en cada servicio; bootstrap
Liquibase XML y wrapper proporcionados por su propietario. El wrapper se pasa mediante
`-BootstrapScript`, dentro de infrastructure, y recibe `-Project`, `-ComposeFile` y
`-Credentials` (hashtable Admin/Management/Evidence/Execution). Debe usar un PostgreSQL 18,
bases/roles `req005_management`, `req005_evidence`, `req005_execution`, propietarios
independientes y sin permisos entre bases. No se permite SQL ad hoc ni contraseñas en
argumentos/logs. El runner falla cerrado sin este requisito; no lo sustituye.

```powershell
# Desde la raíz, con wrapper Liquibase aprobado existente:
.\infrastructure\run.req005.ps1 -Action run -BootstrapScript <ruta-wrapper-aprobado>
# O mantener servicios para fase manual explícita:
.\infrastructure\run.req005.ps1 -Action start -BootstrapScript <ruta-wrapper-aprobado>
.\infrastructure\run.req005.ps1 -Action stop
```

Para un ensayo nuevo sin borrar ni reutilizar volúmenes anteriores:

```powershell
$run = [Guid]::NewGuid()
$project = 'req005-' + $run.ToString('N').Substring(0,12)
.\infrastructure\run.req005.ps1 -Action run -RunId $run -Project $project `
  -BootstrapScript .\infrastructure\bootstrap.req005.ps1
# Para start/stop y renovación usar el mismo -Project.
```

El namespace deriva redes, volúmenes e imágenes de Compose; nunca resetea credenciales
de un proyecto anterior. El bootstrap recibe el mismo proyecto. Los PNG descargados,
metadatos, resultados e historial se exportan a `.tmp/req005/integration-<RunId>/`.

`run` detiene sus helpers al terminar y el runner intenta retirarlos ante fallos;
si Docker no confirma la retirada, usar `stop`. No ejecuta `down -v`: los volúmenes
PostgreSQL/Evidence se retienen.
Un arranque nuevo rechaza colisiones y volúmenes previos para no cambiar credenciales
ni sobrescribir evidencia. La restauración/reanudación de volúmenes no está implementada.
La atestación dura como máximo una hora; renovar con `verify.req005.ps1 -RunId ...`
revalida topología e instancia. No publicar este perfil sin autenticación.

Las pruebas unitarias usan dobles y **no acreditan custodia real ni Kafka/PG**. La prueba
integral solo es PASS cuando los tres Java, broker, bases, navegador y custodia real
están disponibles. Cancelación en carrera, reinicio de worker y fallos de offsets/DLT
requieren pruebas integrales adicionales; no confundir cobertura unitaria con ellas.
