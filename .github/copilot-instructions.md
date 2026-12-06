# QA Automation Hub — contexto de GitHub Copilot

Leer y respetar [AGENTS.md](../AGENTS.md). El Orchestrator Agent es el punto único de interacción. Los especialistas trabajan únicamente bajo delegación y alcance autorizado.

## Contexto del producto
Plataforma de automatización de pruebas web: importar casos Excel, ejecutar mediante IA y Playwright MCP, gestionar ejecuciones asíncronas, almacenar evidencias persistentes y consultar resultados en un portal autenticado. Azure DevOps Test Plans queda para una evolución posterior. Los agentes de desarrollo son independientes del agente de ejecución del producto.

## Línea base aprobada
- Java 21, Spring Boot 4.2.0 y Maven multimódulo; conservar Spring Data JPA/Hibernate, Dozer, Springdoc, JUnit, Mockito y JaCoCo.
- Node.js 26.13.0 y TypeScript 5.6.3 para el backend; conservar Express, Sequelize, KafkaJS, Winston, Mocha, Chai y NYC.
- Angular 21 con una versión Node.js independiente y compatible; no heredar automáticamente el runtime ni TypeScript del backend.
- PostgreSQL 18, Liquibase XML, Apache Kafka, Keycloak, LiteLLM, Playwright MCP.
- Sistema de archivos persistente, Docker Compose local, monorepo, estándares propios.
- Sin AWS S3, MinIO, RabbitMQ, Flyway ni estándares de Omnicanal en el MVP.
- Validar disponibilidad y compatibilidad de versiones antes de instalar; no sustituir versiones aprobadas unilateralmente.
- Conservar versiones, dependencias y estructuras de los arquetipos. No realizar downgrade para ajustarse a la línea base anterior. Java mantiene commons, model, persistence, service, facade, api y coverage-module, y Controller → Facade → Service → Repository. El proyecto Node.js conserva su estructura existente.

## Componentes y roadmap
| Requerimiento | Componente | Ruta existente o futura |
|---|---|---|
| REQ-000 | Arquitectura | Documentación/ |
| REQ-001 | Playwright MCP | mcp/playwright-mcp/ |
| REQ-002 | AI Agent | Backend/aiagent-service/ |
| REQ-003 | Test Management | Backend/testmanagement-service/ |
| REQ-004 | Test Evidence | Backend/testevidence-service/ |
| REQ-005 | Test Execution | Backend/testexecution-service/ |
| REQ-006 | Portal | frontend/qa-portal/ |
| REQ-007 | Integración | infrastructure/, tests/integration/ (futuras) |

## Fuentes de referencia
Consultar según la tarea los diez estándares disponibles: java, spring-boot, openapi-ddd, liquibase, postgresql, kafka, nodejs, mcp, ai-agent y angular (archivos `.instructions.md` en `.github/instructions/`). Leer las fuentes pertinentes dentro del alcance autorizado. Usar comunicación sencilla entre agentes según `.github/contracts/delegation-contract.md`; los esquemas JSON son referencias opcionales, no requisitos de ejecución. Consultar `Documentación/architecture/`, `Documentación/adr/`, `Documentación/contracts/` y `Documentación/requirements/` cuando existan. Los contratos se definirán en sus requerimientos; no duplicar estándares en la documentación del producto.

FASE-00 está concluida para efectos de habilitación del desarrollo por decisión del desarrollador; esto no acredita validaciones operativas pendientes. Seguir el ciclo definido en AGENTS.md. REQ-000 autoriza documentación y referencias, sin cambios funcionales ni de dependencias. La primera ejecución IA + Playwright MCP será independiente de Kafka, PostgreSQL, portal y demás servicios. No iniciar REQ-001 automáticamente.
