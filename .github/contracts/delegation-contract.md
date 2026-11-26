# Guía práctica de delegación

Esta guía complementa AGENTS.md. El orquestador es el único interlocutor del desarrollador y delega realmente en Java, Liquibase, Node.js o Angular según sus responsabilidades. No se requiere un formato JSON ni validar cada intercambio mediante JSON Schema.

## Encargo al especialista
- Objetivo de la tarea.
- Contexto y alcance autorizado: componente, fuentes pertinentes, rutas de trabajo y restricciones. Para implementar, comunicar la aprobación real del desarrollador.
- Estándares técnicos aplicables.
- Dependencias y hallazgos relevantes de tareas anteriores, indicando su origen y contexto.

## Respuesta del especialista
- Resultado o propuesta, distinguiendo decisiones aprobadas de alternativas pendientes.
- Archivos modificados, o indicar que no hubo cambios.
- Pruebas realizadas y resultados; indicar las no ejecutadas y su motivo cuando sean relevantes.
- Riesgos, dependencias o bloqueos relevantes.

Usar texto sencillo y adaptar el detalle a la complejidad. No imponer matrices, identificadores de hallazgo, confirmaciones formales de recepción ni múltiples reportes para tareas sencillas. El orquestador transmite lo necesario a las tareas dependientes sin convertir propuestas en decisiones aprobadas.

## Límites y revisión
El análisis es de solo lectura. Implementar únicamente dentro del alcance aprobado y las responsabilidades del especialista. No ampliar lecturas, escrituras, comandos o accesos externos por disponibilidad de herramientas; si falta un permiso indispensable, informar al orquestador sin intentar eludirlo. Proteger secretos y comunicar desviaciones o conflictos; detener la parte afectada. Los especialistas no delegan a otros agentes.

El orquestador revisa los cambios reales, coordina las dependencias y la ejecución de pruebas pertinentes, evita escrituras concurrentes sobre archivos compartidos y presenta un resultado consolidado proporcional. No confundir análisis, compilación o mocks con validación operativa real.

Los archivos delegation-input.schema.json y delegation-output.schema.json se conservan como referencias opcionales del formato anterior. Sus campos y validación no son requisitos del proceso ni pueden bloquear la ejecución de requerimientos. No se exigen hashes globales, seguimiento formal de observaciones ni pruebas adicionales de habilitación de agentes.
