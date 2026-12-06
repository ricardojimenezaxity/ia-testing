# Arquitectura conceptual de QA Automation Hub

Estado: decisiones conceptuales aceptadas por el desarrollador en REQ-000, 2026-12-06. Describe el objetivo del MVP, no capacidades ya implementadas. Véanse el [ADR](../adr/ADR-001-base-del-mvp.md) y el [alcance de REQ-000](../requirements/REQ-000.md).

## Objetivo y estado actual

Automatizar pruebas funcionales web mediante IA y Playwright MCP: administrar casos, importar Excel, ejecutar, conservar evidencias y consultar resultados. Azure DevOps Test Plans queda fuera del MVP.

Los cuatro proyectos existentes son la base estructural. Los tres Java contienen CRUD de ejemplo de usuarios, roles y geografía; AI Agent contiene consulta de usuarios con Sequelize. Su funcionalidad se adaptará progresivamente, sin regeneraciones, eliminación masiva ni cambios de arquitectura en REQ-000.

## Linea base tecnologica

| Área | Base conservada o tecnología objetivo |
|---|---|
| Backend Java existente | Java 21, Spring Boot 4.2.0, Maven multimódulo, Spring Data JPA/Hibernate, Dozer, Springdoc, JUnit, Mockito y JaCoCo. |
| Backend Node.js existente | Node.js 26.13.0, TypeScript 5.6.3, Express, Sequelize, KafkaJS, Winston, Mocha, Chai y NYC. |
| Frontend futuro | Angular 21; Node.js y TypeScript independientes y compatibles, por seleccionar al implementar el portal. |
| Persistencia objetivo | PostgreSQL 18 y Liquibase XML. |
| Integración objetivo | REST, Apache Kafka y MCP según responsabilidad. |
| Identidad objetivo | Keycloak. |
| IA y navegador objetivo | LiteLLM y Playwright MCP. |
| Evidencias e infraestructura objetivo | Sistema de archivos persistente y Docker Compose local progresivo. |

Se conservan las versiones y dependencias existentes; no se hace downgrade de Spring Boot o Node.js. Sus manifiestos siguen siendo la referencia de versiones concretas. La aprobación tecnológica no acredita compatibilidad: se validará en cada componente. No se seleccionan aquí versiones de SDK, imágenes, modelos o clientes adicionales. No se incorporan S3, MinIO, RabbitMQ ni Flyway.

## Componentes y estructura

| Componente y ruta | Responsabilidad objetivo |
|---|---|
| [AI Agent](../../Backend/aiagent-service/) | Interpretar casos, consumir LiteLLM, controlar herramientas MCP, evaluar resultados y producir salida estructurada. Sin BD propia inicialmente. |
| [Test Management](../../Backend/testmanagement-service/) | Administrar proyectos, aplicaciones, ambientes y casos; importar Excel y reportar validaciones. |
| [Test Evidence](../../Backend/testevidence-service/) | Administrar archivos definitivos, metadatos, consulta, acceso y ciclo de vida de evidencias. |
| [Test Execution](../../Backend/testexecution-service/) | Administrar solicitudes, procesamiento asíncrono Kafka, estados, progreso, cancelaciones e historial. |
| Playwright MCP, futuro `mcp/playwright-mcp/` | Proveer herramientas de navegador y capturas; reutilizar servidor mantenido, no crear uno propio por defecto. |
| QA Portal, futuro `frontend/qa-portal/` | Administrar casos, solicitar ejecuciones y consultar resultados/evidencias con Keycloak. |

Los servicios Java conservan módulos `commons`, `model`, `persistence`, `service`, `facade`, `api` y `coverage-module`, con sus nombres actuales y patrón Controller → Facade → Service → Repository. La separación de responsabilidades se aplica dentro del arquetipo; no impone nuevas capas o reorganizaciones. Node.js conserva API, fachada, servicios, modelos y configuración, incorporando las responsabilidades de IA progresivamente.

```mermaid
flowchart TB
    User[Usuario] --> Portal[QA Portal · Angular 21]
    Portal -->|OIDC Code + PKCE| KC[Keycloak]
    Portal -->|REST autenticado| TM[Test Management]
    Portal -->|REST autenticado| TE[Test Execution]
    Portal -->|REST autenticado| EV[Test Evidence]
    TE -->|REST · definición del caso| TM
    TE <-->|Comandos y eventos| K[Kafka]
    TE -->|Coordinación interna por REST| AI[AI Agent]
    AI -->|HTTP · alias autorizado| L[LiteLLM]
    L --> Model[Modelo autorizado]
    AI -->|MCP| MCP[Playwright MCP]
    MCP --> Browser[Navegador aislado]
    Browser --> AUT[Aplicación de prueba autorizada]
    AI -->|REST · transferencia| EV
    TM --> TMDB[(BD Management)]
    TE --> TEDB[(BD Execution)]
    EV --> EVDB[(BD Evidence)]
    EV --> FS[(Archivos persistentes)]
```

El diagrama no fija endpoints, tópicos ni una distribución de procesos. El procesamiento de trabajos prolongados pertenece a Execution; la entrega durable al ejecutor y el transporte concreto de progreso se definirán en REQ-005.

## Comunicación e IA

- REST para administración, consulta y transferencia de evidencias. Contratos versionados en `Documentación/contracts/` cuando se definan en cada requerimiento.
- Kafka para coordinación asíncrona, con entrega al menos una vez, duplicados e idempotencia contemplados. No enviar binarios ni prometer exactly-once para efectos del navegador. Claves, esquemas, confirmaciones, recuperación y consistencia BD/publicación se resolverán en REQ-005; outbox es una alternativa por evaluar, no una decisión implementada.
- MCP únicamente entre AI Agent y Playwright MCP. Evaluar stdio inicialmente; comprobar negociación, herramientas, transporte, aislamiento y cierre en la versión seleccionada.
- LiteLLM como gateway exclusivo de modelos. Endpoint, alias, credenciales y límites externalizados. Comprobar tool calling, salida estructurada y cancelación efectiva; no seleccionar SDK o modelo en REQ-000.
- El portal no accede directamente a Kafka, MCP, LiteLLM, bases o filesystem.

## Persistencia y evidencias

Una instancia PostgreSQL 18 local, con bases y credenciales independientes por servicio propietario. Management posee definiciones e importaciones; Execution solicitudes e historial de resultados; Evidence metadatos de evidencias. Keycloak mantendrá su persistencia separada al incorporarse. No hay acceso directo ni claves foráneas entre bases de servicios.

AI Agent no necesita BD propia inicialmente. Esto requiere desacoplar la persistencia de ejemplo en su requerimiento: REQ-000 no modifica Sequelize ni el arranque existente.

Liquibase XML gestionará todas las estructuras persistentes mediante changelog raíz por propietario y nuevos changesets. Antes de adoptar las bases objetivo se resolverán la inicialización SQL de ejemplo de Java y `sync()` de Sequelize; conservar los arquetipos no autoriza DDL automático en bases persistentes. No se crean tablas ni migraciones en REQ-000.

Test Evidence es el único propietario del almacenamiento definitivo. AI Agent y MCP usan temporales aislados y transfieren archivos por interfaz autorizada. Los clientes reciben referencias, no rutas físicas. Archivos y metadatos no comparten transacción: prever publicación segura, idempotencia, reconciliación y recuperación conjunta. Retención, tamaños, formatos y permisos se concretarán en REQ-004.

## Seguridad

Keycloak proporciona identidad. Portal público con Authorization Code + PKCE, sin secreto de cliente; APIs con validación de firma, emisor, expiración y audiencia y autorización por proyecto/recurso. Las identidades técnicas y permisos se concretarán al integrar cada componente, sin esperar al portal para proteger APIs expuestas.

Excel, páginas, salidas del modelo y herramientas son datos no confiables. Las políticas de destinos, herramientas, parámetros, límites y acceso se aplican fuera del modelo. Aislar sesiones, perfiles, temporales y red; las opciones de Playwright MCP no sustituyen controles técnicos. Un entorno compartido no se considera aislado por defecto. No enviar secretos al modelo ni registrarlos en logs, mensajes o evidencias.

## Infraestructura local

Docker Compose se incorporará progresivamente en `infrastructure/`, con volúmenes persistentes, configuración externalizada y exposición mínima de puertos. El primer recorrido solo necesita motor, LiteLLM, MCP y aplicación autorizada; no requiere levantar toda la plataforma. Después se incorporarán PostgreSQL, almacenamiento, Kafka, Keycloak y portal según las dependencias reales. La configuración transversal requerirá alcance y responsable autorizados.

REQ-000 no crea Compose, contenedores, volúmenes ni configuraciones de acceso. Los Dockerfile y manifiestos existentes no acreditan un entorno integrado validado.

## Flujo general de ejecución

1. Usuario autenticado selecciona caso, ambiente y datos autorizados.
2. Execution valida permisos y obtiene de Management una definición identificable/versionada del caso.
3. Registra la solicitud y dispone su procesamiento durable mediante Kafka.
4. Execution coordina AI Agent sin mantener una transacción de BD ni un consumo bloqueado durante toda la prueba.
5. AI Agent valida entrada y límites, consulta LiteLLM y realiza el ciclo acotado observar → proponer → validar política → actuar → evaluar mediante MCP.
6. El navegador aislado opera únicamente contra destinos autorizados; los resultados esperados se contrastan con observaciones verificables y aserciones deterministas cuando proceda.
7. Las evidencias se transfieren a Evidence; AI Agent devuelve referencias y resultado estructurado a Execution.
8. Execution conserva progreso, resultado e historial; el portal consulta las APIs autorizadas.
9. La cancelación solicitada se distingue de su confirmación efectiva; se detienen nuevas acciones y se cierran recursos. No repetir acciones ambiguas con efectos secundarios sin reconciliación.

Finalización técnica no significa aprobación funcional. Estados, eventos, esquemas y reglas exactas de cancelación se definirán en sus requerimientos.

### Primer recorrido independiente

Entrada local controlada → AI Agent → LiteLLM → Playwright MCP → aplicación autorizada → resultado estructurado y evidencia temporal aislada. No depende de Kafka, PostgreSQL, Angular ni los otros servicios. No acredita persistencia definitiva ni recuperación distribuida.

## Roadmap

| Requerimiento | Resultado y dependencia principal |
|---|---|
| REQ-000 | Arquitectura, decisiones, README y referencias coherentes; sin cambios funcionales. |
| REQ-001 | Habilitar Playwright MCP: versión, negociación, herramientas, acción y captura verificables, aislamiento y cierre. No necesita IA. |
| REQ-002 | Primer caso funcional con IA y LiteLLM sobre MCP; límites, resultados y errores verificables, sin otros servicios. |
| REQ-003 | Gestión e importación Excel, sustituyendo progresivamente la entrada local por casos administrados. |
| REQ-004 | Custodia persistente, metadatos y consulta autorizada de evidencias. |
| REQ-005 | Ejecuciones durables con Kafka, progreso, cancelación, idempotencia y recuperación; integra componentes previos. |
| REQ-006 | Portal Angular e integración de experiencia Keycloak; no difiere la seguridad backend hasta esta fase. |
| REQ-007 | Integración extremo a extremo, fallos, aislamiento y estabilización del MVP. |

Las rutas adicionales se crearán cuando sean necesarias: `frontend/qa-portal/`, `mcp/playwright-mcp/`, `infrastructure/`, `tests/integration/` y `Documentación/contracts/`. No se crean proyectos duplicados ni se renombra `Backend` o `Documentación`.
