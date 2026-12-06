---
applyTo: "**/*.java,**/pom.xml,**/application*.yml,**/application*.yaml,**/application*.properties,**/mvnw,**/mvnw.cmd,**/.mvn/**"
---
# Spring Boot Engineering Standards

## Propósito y alcance
Complementar java.instructions.md y openapi-ddd.instructions.md para microservicios Spring Boot. Aplicar únicamente a componentes Spring Boot; no imponer estas reglas a otros proyectos por coincidencia de rutas. Consultar postgresql.instructions.md y liquibase.instructions.md para persistencia, y kafka.instructions.md cuando exista y aplique. Las decisiones de arquitectura y contratos aprobados son vinculantes; reportar conflictos, no resolverlos unilateralmente. Documentación en español, identificadores técnicos en inglés conforme al gobierno del proyecto.

## SB-001 — Plataforma y dependencias
- Respetar versiones aprobadas. Para QA Automation Hub: Java 21 y Spring Boot 4.2.0; conservar Spring Data JPA/Hibernate, Dozer, Springdoc, JUnit, Mockito y JaCoCo y las versiones/dependencias existentes. Validar compatibilidad del BOM, plugins, librerías y herramientas durante la implementación de cada componente; reportar incompatibilidad sin downgrade ni sustituciones no autorizadas.
- Usar Maven y Maven Wrapper cuando estén aprobados. Gestionar versiones mediante BOM de Spring Boot; evitar sobrescribirlas sin justificación. Usar dependencias Jakarta compatibles con el framework; no mezclar APIs incompatibles.
- Incorporar solo dependencias necesarias; justificar cambios, revisar vulnerabilidades y licencias según política. No asumir versiones concretas de JUnit, Mockito o Testcontainers fuera de la línea base compatible.

## SB-002 — Arquitectura y paquetes
- Seguir arquitectura aprobada; en QA Automation Hub conservar los módulos commons, model, persistence, service, facade, api y coverage-module y el patrón Controller → Facade → Service → Repository. Aplicar separación de responsabilidades dentro de esa estructura; no imponer otra arquitectura o DDD completo ni regenerar proyectos o eliminar módulos sin justificación y autorización.
- Controladores como adaptadores HTTP; casos de uso coordinan operaciones; dominio contiene invariantes; adaptadores implementan acceso externo. No acceder a repositorios desde controladores.
- Preferir inyección por constructor y dependencias explícitas. Evitar ciclos, servicios genéricos sin propósito y lógica de negocio en configuración o mapeadores.
- No compartir entidades JPA entre servicios ni acceder directamente a esquemas ajenos.

## SB-003 — REST y contratos
- Implementar desde OpenAPI aprobado; no cambiar paths, códigos, esquemas, seguridad o semántica sin autorización. Si falta contrato indispensable, proponerlo al orquestador antes de implementar.
- Separar DTO de transporte y entidades de persistencia; mapear explícitamente datos. Validar entradas con Jakarta Bean Validation y reglas de negocio en su capa correspondiente.
- Respetar semántica HTTP, paginación acotada y orden determinista cuando corresponda. No inventar envoltorios, formatos de respuesta ni endpoints.
- Documentar y verificar compatibilidad; evitar exponer campos internos o sensibles.

## SB-004 — Errores
- Centralizar traducción de excepciones HTTP mediante mecanismos Spring MVC apropiados, como @RestControllerAdvice. Usar Problem Details cuando el contrato aprobado lo establezca; no reemplazar contratos existentes.
- Distinguir errores de validación, autorización, conflictos, inexistencia y fallos internos. No devolver stack traces, SQL, secretos o mensajes internos al cliente. Conservar causa para diagnóstico seguro.

## SB-005 — Configuración
- Externalizar configuración por ambiente; usar @ConfigurationProperties con validación para grupos de propiedades. No hardcodear URLs, secretos ni parámetros operativos.
- Proveer valores de ejemplo no sensibles; fallar de forma clara ante configuración obligatoria ausente. No activar perfiles inseguros por defecto. No incluir credenciales reales en repositorio, logs o pruebas.

## SB-006 — Seguridad y Keycloak
- Para APIs protegidas, usar Spring Security como OAuth2 Resource Server según arquitectura aprobada. Validar firma, emisor, expiración y audiencia esperada; no confiar en claims de tokens no validados.
- Aplicar autorización por operación y recurso/proyecto, no solo autenticación. Denegar por defecto rutas no autorizadas; mapear roles/claims conforme a contrato de identidad aprobado.
- Diferenciar 401 y 403; configurar CORS con orígenes explícitos y evaluar CSRF según el mecanismo de autenticación. No desactivar controles globalmente para facilitar pruebas.
- No registrar tokens, credenciales, datos sensibles o evidencias sin sanitización. Probar acceso permitido, denegado y acceso cruzado entre proyectos.

## SB-007 — Persistencia JPA y Liquibase
- Respetar propiedad de datos, esquema y mapeos aprobados; consultar estándares PostgreSQL y Liquibase. El especialista Java no modifica changelogs ni ejecuta DDL.
- Configurar Hibernate sin creación/actualización automática de esquemas; usar validate cuando sea apropiado y el esquema esté disponible, o none según arquitectura. No usar create, create-drop ni update para esquemas gestionados.
- Alinear tipos, nulabilidad, restricciones, precisión y semántica temporal con el esquema. No asumir UUID, cascadas, borrado lógico o auditoría universal.
- Evitar N+1, cargas innecesarias y consultas sin límites. Usar parámetros, proyecciones y paginación cuando proceda. No exponer entidades directamente en REST. Evaluar desactivar Open Session in View y cargar datos necesarios dentro de límites explícitos.

## SB-008 — Transacciones y concurrencia
- Delimitar transacciones en casos de uso o servicios de aplicación; mantenerlas cortas. Evitar llamadas remotas prolongadas dentro de transacciones de BD.
- Definir consistencia, aislamiento y concurrencia según invariantes. Evaluar bloqueo optimista o pesimista solo con justificación. No asumir que @Transactional funciona en autoinvocación ni que cubre recursos externos.
- No afirmar atomicidad entre BD, Kafka y filesystem. Diseñar recuperación y consistencia explícitas conforme a ADR aprobados.

## SB-009 — Kafka e integración asíncrona
- Respetar contratos de eventos, topics, claves, versionamiento y propiedad aprobados. Consultar estándar Kafka cuando esté disponible; si es indispensable y falta, reportar bloqueo.
- Considerar entregas duplicadas, idempotencia, orden por clave, reintentos acotados y tratamiento de fallos. No afirmar exactly-once de efectos externos sin evidencia. Confirmar procesamiento conforme a estrategia aprobada.
- Evaluar outbox transaccional cuando exista necesidad de coordinar BD y publicación; no imponerlo como decisión ya aprobada. No reintentar ciegamente operaciones con efectos secundarios.

## SB-010 — Clientes externos
- Usar clientes HTTP compatibles con el modelo de ejecución aprobado; definir timeouts y límites. No introducir programación reactiva sin necesidad.
- Validar respuestas y manejar fallos explícitamente. Aplicar reintentos solo a operaciones seguras o idempotentes, con límites. No seguir destinos arbitrarios provenientes de datos no confiables; aplicar controles de SSRF cuando corresponda.

## SB-011 — Observabilidad
- Logs estructurados, niveles apropiados y correlación de solicitudes/eventos; no registrar payloads sensibles por defecto. Propagar identificadores de trazabilidad conforme al contrato.
- Exponer health/readiness y métricas según infraestructura aprobada; restringir endpoints Actuator sensibles. Evitar etiquetas de alta cardinalidad y secretos en métricas. No afirmar instrumentación instalada sin evidencia.

## SB-012 — Archivos y evidencias
- Si el servicio gestiona archivos, validar tamaño, formato y contenido según política; prevenir path traversal, enlaces simbólicos no autorizados y nombres manipulados. No confiar en MIME o extensión por sí solos.
- Usar almacenamiento persistente detrás de una abstracción cuando la arquitectura lo defina; solo el servicio propietario accede directamente al almacenamiento definitivo. Autorizar descargas por recurso; no exponer rutas físicas.
- Coordinar metadatos y archivos con recuperación explícita de escrituras parciales; no afirmar transacción atómica entre filesystem y BD. Para importación Excel aplicar límites de descompresión, filas y recursos.

## SB-013 — Pruebas
- Cubrir reglas de negocio con pruebas unitarias y casos positivos, negativos y frontera. Usar versiones de herramientas compatibles con la plataforma aprobada.
- Probar adaptadores REST, validación, errores y seguridad; verificar contratos OpenAPI. Usar pruebas de integración Spring cuando el contexto sea necesario, evitando levantarlo para lógica pura.
- Probar persistencia con PostgreSQL de versión objetivo y migraciones Liquibase aprobadas en entorno desechable autorizado; Testcontainers es una opción sujeta a disponibilidad. Probar restricciones, transacciones y concurrencia relevantes.
- Probar mensajería e idempotencia cuando aplique. No deshabilitar pruebas ni sustituir integración real por mocks y reportarla como ejecutada. Evitar dependencias de servicios externos no autorizados.

## SB-014 — Construcción y verificación
- Usar Maven Wrapper existente y comandos reproducibles (mvnw.cmd verify en Windows, ./mvnw verify en Unix) desde el módulo apropiado, previa autorización. No instalar herramientas ni descargar dependencias sin autorización aplicable.
- Revisar diff, rutas, compilación, pruebas, contratos, seguridad y dependencias según criterios de aceptación. Ejecutar análisis estático/Quality Gate cuando esté configurado y autorizado; no inventar resultados ni confundir análisis histórico con cambios locales.
- Registrar comandos, resultado y evidencia real, incluyendo pruebas omitidas y causas. No declarar VERIFIED con validaciones obligatorias pendientes o fallidas.

## SB-015 — Compatibilidad y entrega
- Preferir cambios compatibles; coordinar migraciones, contratos y consumidores con el orquestador. No modificar otros componentes ni contratos compartidos sin autorización.
- Reportar archivos modificados, justificación, validaciones PASS/FAIL/NOT_RUN/BLOCKED, impactos externos, riesgos y decisiones pendientes. Respetar fases y propiedad definidas en AGENTS.md. No iniciar otro requerimiento automáticamente.
