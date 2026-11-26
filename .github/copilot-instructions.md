# QA Automation Hub — contexto de GitHub Copilot

Leer y respetar [AGENTS.md](../AGENTS.md). El Orchestrator Agent es el punto único de interacción. Los especialistas trabajan únicamente bajo delegación y alcance autorizado.

## Contexto del producto
Plataforma de automatización de pruebas web: importar casos Excel, ejecutar mediante IA y Playwright MCP, gestionar ejecuciones asíncronas, almacenar evidencias persistentes y consultar resultados en un portal autenticado. Azure DevOps Test Plans queda para una evolución posterior. Los agentes de desarrollo son independientes del agente de ejecución del producto.

## Línea base aprobada
- Java 21 LTS, Spring Boot 4.1.0, Angular 21.
- Node.js 24 LTS y TypeScript aprobados para el motor de IA.
- PostgreSQL 18, Liquibase XML, Apache Kafka, Keycloak, LiteLLM, Playwright MCP.
- Sistema de archivos persistente, Docker Compose local, monorepo, estándares propios.
- Sin AWS S3, MinIO, RabbitMQ, Flyway ni estándares de Omnicanal en el MVP.
- Validar disponibilidad y compatibilidad de versiones antes de instalar; no sustituir versiones aprobadas unilateralmente.

## Componentes y roadmap
| Requerimiento | Componente | Ruta prevista |
|---|---|---|
| REQ-000 | Arquitectura | docs/ |
| REQ-001 | Playwright MCP | mcp/playwright-mcp/ |
| REQ-002 | AI Agent | backend/ai-agent-service/ |
| REQ-003 | Test Management | backend/test-management-service/ |
| REQ-004 | Test Evidence | backend/test-evidence-service/ |
| REQ-005 | Test Execution | backend/test-execution-service/ |
| REQ-006 | Portal | frontend/qa-portal/ |
| REQ-007 | Integración | infrastructure/, tests/ |

## Fuentes de referencia
Consultar según la tarea los diez estándares disponibles: java, spring-boot, openapi-ddd, liquibase, postgresql, kafka, nodejs, mcp, ai-agent y angular (archivos `.instructions.md` en `.github/instructions/`). Leer las fuentes pertinentes dentro del alcance autorizado. Usar comunicación sencilla entre agentes según `.github/contracts/delegation-contract.md`; los esquemas JSON son referencias opcionales, no requisitos de ejecución. La arquitectura, ADR, contratos y requerimientos se documentarán en REQ-000 y posteriores, con profundidad proporcional a la necesidad. No duplicar estándares en docs/standards/; usar referencias si se necesita un índice.

FASE-00 está concluida para efectos de habilitación del desarrollo por decisión del desarrollador; esto no acredita validaciones operativas pendientes. Seguir el ciclo de recepción, análisis y propuesta, autorización humana, implementación mediante especialistas y verificación con presentación de resultados definido en AGENTS.md. No realizar más pruebas de habilitación por obligación ni iniciar REQ-000 hasta una nueva instrucción del desarrollador.
