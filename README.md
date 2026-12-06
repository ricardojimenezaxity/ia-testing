# QA Automation Hub

Plataforma para administrar e importar casos Excel, ejecutar pruebas funcionales web mediante IA y Playwright MCP, conservar evidencias y consultar resultados desde un portal autenticado. Azure DevOps Test Plans queda fuera del MVP.

## Estado

REQ-000 documentado e implementado en su alcance documental; pendiente de aceptación del desarrollador. Los cuatro backend conservan sus arquetipos y funcionalidades de ejemplo: todavía no representan las funcionalidades del producto. No se ha iniciado REQ-001 ni se acredita validación operativa de los componentes.

## Proyectos existentes

| Proyecto | Responsabilidad objetivo |
|---|---|
| [AI Agent](Backend/aiagent-service/) | Interpretación, LiteLLM, herramientas MCP y evaluación de resultados. |
| [Test Management](Backend/testmanagement-service/) | Proyectos, aplicaciones, ambientes, casos e importación Excel. |
| [Test Evidence](Backend/testevidence-service/) | Custodia de archivos persistentes y metadatos de evidencias. |
| [Test Execution](Backend/testexecution-service/) | Solicitudes, procesamiento asíncrono, estados, cancelación e historial. |

Java conserva Java 21, Spring Boot 4.2.0, Maven multimódulo y Controller → Facade → Service → Repository. El backend Node.js conserva Node.js 26.13.0, TypeScript 5.6.3 y su estructura actual. Angular 21 usará un runtime independiente y compatible. La [línea base completa](Documentación/architecture/arquitectura.md#linea-base-tecnologica) distingue tecnologías existentes de integraciones objetivo.

## Documentación

- [Arquitectura, estrategias, flujo y roadmap](Documentación/architecture/arquitectura.md).
- [Decisiones arquitectónicas aceptadas](Documentación/adr/ADR-001-base-del-mvp.md).
- [REQ-000: alcance, resultado y preparación de REQ-001](Documentación/requirements/REQ-000.md).
- [Gobierno existente](AGENTS.md) y [estándares técnicos](.github/instructions/).

## Desarrollo local

No existe todavía un arranque integrado validado ni un Docker Compose del producto. No ejecutar scripts de base de datos ni iniciar los arquetipos contra destinos compartidos: se conservan configuraciones y efectos de arranque que deberán adaptarse en sus requerimientos.

El primer recorrido será IA → LiteLLM → Playwright MCP → aplicación de prueba autorizada, sin depender de Kafka, PostgreSQL, portal ni otros microservicios. REQ-001 requiere autorización independiente, selección de versión MCP y entorno aislado; REQ-002 incorporará el ciclo de IA.

Las rutas futuras `frontend/qa-portal/`, `mcp/playwright-mcp/`, `infrastructure/`, `tests/integration/` y `Documentación/contracts/` se crearán cuando sean necesarias, sin proyectos duplicados ni carpetas vacías anticipadas. Se conserva la carpeta `Documentación` y su contenido previo.
