# ADR-001 — Conservación de arquetipos y límites del MVP

- Estado: aceptado por el desarrollador en la autorización de REQ-000.
- Fecha: 2026-12-06.
- Alcance: decisiones conceptuales; no acredita integración operativa.

## Contexto

Los cuatro backend ya contienen arquetipos. El análisis detectó diferencias respecto a la línea base anterior (Spring Boot 4.1.0 y Node.js 24), código de ejemplo e integraciones pendientes. El desarrollador decidió conservar los arquetipos como base, no ajustarlos mediante downgrade ni sustituir su arquitectura.

## Decisión

1. Conservar rutas, estructura, frameworks, versiones y dependencias existentes. Java mantiene Maven multimódulo y Controller → Facade → Service → Repository; Node.js su estructura actual. La [línea base actualizada](../architecture/arquitectura.md#linea-base-tecnologica) reemplaza la anterior. No regenerar ni eliminar masivamente código; adaptar ejemplos por requerimiento.
2. Usar REST, Kafka y MCP según responsabilidad y LiteLLM como gateway de modelos. Definir contratos, SDK, estados, eventos y modelos de datos durante los requerimientos respectivos, no anticiparlos en REQ-000.
3. Usar una instancia PostgreSQL 18 local con bases y credenciales independientes por servicio propietario y Liquibase XML para estructuras persistentes. AI Agent no tendrá BD propia inicialmente.
4. Test Evidence será propietario exclusivo de archivos definitivos y sus metadatos; el motor trabajará con temporales y transferencia por contrato.
5. Usar Keycloak y autorización por proyecto/recurso. Incorporar Docker Compose progresivamente. Azure DevOps queda fuera del MVP.
6. Obtener primero una ejecución IA + MCP sin Kafka, PostgreSQL, portal ni otros servicios. Evaluar stdio con aplicación autorizada y entorno aislado, sin fijar transporte o versión como ya validados.
7. Conservar `Documentación` y las rutas reales de los proyectos. Angular 21 tendrá runtime Node.js independiente y compatible.

## Consecuencias

- La compatibilidad de las versiones conservadas deberá validarse al implementar cada componente; aprobación tecnológica y pruebas exitosas son cosas diferentes.
- No se adopta una reorganización hexagonal o DDD completa: las responsabilidades se separan dentro de las estructuras existentes.
- H2, scripts SQL, sincronización Sequelize y dependencias de arranque del arquetipo no son la persistencia objetivo. Se adaptarán expresamente antes de usar bases persistentes o ejecutar el primer recorrido independiente.
- Mantener Sequelize no obliga a asignar BD al motor. Mantener KafkaJS no obliga a usar Kafka en REQ-002.
- El resultado inicial local no sustituye la custodia de Evidence ni la recuperación durable de Execution.
- REQ-000 solo modifica documentación y referencias. No autoriza negocio, cambios backend, dependencias, infraestructura, commits ni inicio automático de REQ-001.
