# QA Automation Hub

Plataforma para administrar e importar casos Excel, ejecutar pruebas funcionales web mediante IA y Playwright MCP, conservar evidencias y consultar resultados desde un portal autenticado. Azure DevOps Test Plans queda fuera del MVP.

## Estado

REQ-000 a REQ-004 cerrados documentalmente por el desarrollador. Playwright MCP mediante Streamable HTTP en Docker cuenta con [validación del fixture sintético](Documentación/requirements/REQ-001.md). El motor de REQ-002 está implementado y probado con proveedor simulado y navegador real; ya admite [pruebas controladas](Documentación/requirements/REQ-002.md). La interpretación por modelo/LiteLLM reales sigue pendiente de configuración y presupuesto, aun después del cierre. [REQ-003](Documentación/requirements/REQ-003.md) implementa gestión e importación Excel atómica, validada con PostgreSQL 18 temporal y HTTP local. [REQ-004](Documentación/requirements/REQ-004.md) implementa custodia PNG y consulta local, con pruebas HTTP, PostgreSQL 18 y recuperación tras reinicio de contexto. [REQ-005](Documentación/requirements/REQ-005.md) tiene implementación autorizada para orquestación integrada con Kafka y modelo simulado. Los cuatro backend conservan sus arquetipos; no se acredita por ello funcionalidad completa del producto.

## Proyectos existentes

**REQ-006 cerrado documentalmente; REQ-007 en implementación autorizada:** [portal Angular](frontend/qa-portal/README.md) con lazy loading y [perfiles JWT/configuración](Documentación/requirements/REQ-006.md) aceptados por el desarrollador, conservando los pendientes de integración real. [REQ-007](Documentación/requirements/REQ-007.md) incorpora arranque autenticado reproducible, persistencia y estabilización. El desarrollador autorizó Keycloak existente y cliente SPA para la primera prueba; no se aprovisionará ni modificará esa instancia y las identidades técnicas siguen pendientes de datos. No se publican perfiles anónimos ni se consideran ejecutados login y recorrido autenticado real.

**Cierre REQ-005 e implementación REQ-006:** el desarrollador aceptó y cerró documentalmente REQ-005. El [recorrido integrado local](Documentación/requirements/REQ-005.md#resultado-integrado-final) pasó para Ana, expectativa incorrecta y Luis con Kafka/PostgreSQL/MCP/Evidence reales y proveedor MOCK. La cancelación en marcha terminó ERROR, no cancelación confirmada; recuperación incierta del worker y fallos/rebalance Kafka siguen pendientes. Los contenedores se retiraron y los volúmenes se conservaron. [REQ-006](Documentación/requirements/REQ-006.md) tiene implementación autorizada para portal Angular, lazy loading y autenticación JWT; Keycloak local será levantado por el desarrollador y todos los usuarios autenticados tendrán acceso global a proyectos en este MVP.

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
- [REQ-001: Playwright MCP, ejecución y resultados de validación](Documentación/requirements/REQ-001.md).
- [REQ-002: motor IA, configuración y pruebas controladas](Documentación/requirements/REQ-002.md).
- [REQ-003: gestión e importación Excel](Documentación/requirements/REQ-003.md) y [contrato REST v1](Documentación/contracts/testmanagement-v1.openapi.yaml).
- [REQ-004: custodia y consulta de evidencias](Documentación/requirements/REQ-004.md) y [contrato Evidence v1](Documentación/contracts/testevidence-v1.openapi.yaml).
- [REQ-005: ejecuciones asíncronas](Documentación/requirements/REQ-005.md) y [contratos locales de ejecución](Documentación/contracts/execution-v1.md).
- [REQ-006: portal y autenticación](Documentación/requirements/REQ-006.md), [acceso del portal](Documentación/contracts/portal-security-v1.md) y [OpenAPI Execution](Documentación/contracts/testexecution-v1.openapi.yaml).
- [REQ-007: integración y estabilización](Documentación/requirements/REQ-007.md).
- [Gobierno existente](AGENTS.md) y [estándares técnicos](.github/instructions/).

## Desarrollo local

La [configuración Compose de REQ-001](infrastructure/compose.req001.yaml) se validó funcionalmente con Streamable HTTP contra el fixture sintético: recorrido positivo, expectativa incorrecta, PNG, sesiones independientes, restricciones y limpieza. Consultar [comandos y evidencias](Documentación/requirements/REQ-001.md). No es una configuración de producción ni un arranque integrado del producto. No ejecutar scripts de base de datos ni iniciar los arquetipos contra destinos compartidos: se conservan configuraciones y efectos de arranque que deberán adaptarse en sus requerimientos.

El primer recorrido con IA será AI Agent → LiteLLM existente → herramientas Playwright MCP → aplicación de prueba autorizada, sin depender de Kafka, PostgreSQL, portal ni otros microservicios. REQ-002 implementa el ciclo de IA reutilizando el cliente MCP de REQ-001 y sin modificar el arranque principal. Las llamadas reales requieren URL, alias con tool calling, Virtual Key y presupuesto autorizados; no compartir secretos en el chat. No se despliega otra instancia LiteLLM.

REQ-001 incorpora [configuración MCP y fixture](mcp/playwright-mcp/) e [infraestructura de validación](infrastructure/). Las rutas futuras `frontend/qa-portal/`, `tests/integration/` y `Documentación/contracts/` se crearán cuando sean necesarias, sin proyectos duplicados ni carpetas vacías anticipadas. Se conserva la carpeta `Documentación` y su contenido previo.
