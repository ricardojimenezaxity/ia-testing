# NODEJS

## Proyecto NodeJs Microservicio  

Proyecto Base NodeJs para microservicios

## Comenzando

Preparación inicial y consideraciones

## Pre-requisitos

Para la instalación se necesita:

* Node.js **26.13.0** (ver `.nvmrc`), npm 11.20.0 validado.
* [VisualStudio Code](https://code.visualstudio.com/)  

## Instalación

Como instalar las dependencias el proyecto:

```bash
npm ci
```

### Dependencias y seguridad

El lockfile incluye dependencias de desarrollo auditadas. Ejecutar `npm audit`
sin `--omit=dev`; no utilizar `npm audit fix --force`. Los overrides fijan las
correcciones transitivas de glob, minimatch, rimraf, uuid, tar, lodash.omit y APM.
OpenTelemetry API queda en 1.9.1 para respetar los peers del SDK de APM.
Se mantienen Express 4, Sequelize 6 y TypeScript 5.6.3.

KafkaJS incluye sus propios tipos; no requiere `@types/kafkajs`. Las pruebas
de ejemplo no usan `ts-sinon`, por lo que tampoco se instala su cadena antigua
de Sinon. Pueden persistir avisos de obsolescencia de `dottie` (Sequelize) y
`prebuild-install` (SQLite); no equivalen por si solos a vulnerabilidades.

Con npm 11.20, `allowScripts` permite exclusivamente el binding nativo de
`sqlite3@6.0.1` y deshabilita el reporte de Scarf. Si se actualiza SQLite,
revisar y actualizar esta autorizacion antes de regenerar el lockfile.
La carga de modelos usa un glob explicito compatible con Windows y Linux.

Compilar:

```bash  
npm run tsc
```

Levantar el servicio:  

```bash  
node ./build/src/config/server/index.js
```

Ejecutar pruebas unitarias:  

```bash  
npm test
```

Mostrar cobertura:  

```bash  
npm run coverage
```

## Swagger  

```bash
npm run docs
```

## Sonar

Node 26 conserva Express 4, Sequelize 6 y CommonJS. Ejecutar `npm run docs`
y `npm run build` antes de arrancar desde la raíz del servicio. Configurar las
conexiones externas mediante variables de entorno; `npm start` conecta a los
servicios configurados. Las pruebas unitarias usan SQLite en memoria y requieren
scripts npm habilitados para instalar su binding nativo. No requieren Kafka,
Postgres, Elasticsearch ni APM. La imagen Docker omite `.env` y dependencias de
desarrollo; inyectar configuración al ejecutar el contenedor.

Incluir la cobertura de pruebas unitarias en Sonar

```bash
sonar-scanner \
	 -Dsonar.projectKey=<Nombre del proyecto> \
	 -Dsonar.sources=src \
	 -Dsonar.coverage.exclusions=src/api/**,src/commons/**,src/config/**,src/models/**,src/to/**,src/facade/index.ts,src/facade/**/index.ts \
	 -Dsonar.host.url=<Sonar Host> \
	 -Dsonar.login=<Sonar Token> \
	 -Dsonar.sourceEncoding=UTF-8 \
	 -Dsonar.tests=tests \
	 -Dsonar.typescript.lcov.reportPaths=coverage/lcov.info
```
## Logger

Para utilizar los logs del proyecto se utiliza la biblioteca de winston el cual tiene configurado dos transport uno para la salida a consola y otro para indexar logs a elasticsearch 

para utilizar los logs solo hace falta importar la siguiente biblioteca en cada lugar donde utilicemos el logger 
```bash
import { logger } from '../logger/logger';
```
Uso del logger
incluir la severidad del log:
```bash
{
  emerg: 0,
  alert: 1,
  crit: 2,
  error: 3,
  warning: 4,
  notice: 5,
  info: 6,
  debug: 7
}
```
Sustituir MENSAJE por el mensaje a loggear
Sustituir CLASS por la clase donde se detona el log
Sustituir DATA por los metadatos que se incluiran en el log, se recomienda utilizar una estructura json o plana
```bash
logger.info("(%s) MENSAJE %s","CLASS",DATA); 
```
Para el uso de elastic search, se debe setear las siguientes variables
```bash
	ELASTIC_SEARCH_HOST
	ELASTIC_SEARCH_USER
	ELASTIC_SEARCH_PASSWORD
	ELASTIC_SEARCH_INDEX_LOGGER
```
Para el caso de ELASTIC_SEARCH_INDEX_LOGGER contendra el nombre de la aplicacion por ejemplo si el service se llama client-service, este sera el valor que contendra esta variable y su resultado del nombre en el indice de ELK sera log-development-client-service-2022.04.12

## Contributors

Javier RodrÃ­guez  
[francisco.rodriguez@axity.com]  
Hugo Meraz  
[hugo.meraz@axity.com]  