# Ficha Técnica de ALNILAM 

Proyecto generado para la configuración automática de microservicios con OpenJDK 21 + Spring Boot 4.2.0.

## Requisitos

* Instalar [Node.js 22.18 o superior, o 24.11 o superior](https://nodejs.org/es/).
* Instalar Java JDK 21 o superior.

## Configuración del Servicio

Para realizar la configuración del servicio, se utilizan los siguientes archivos:

* Esquema de Base de Datos: [generators/app/templates/sql/schema.sql](generators/app/templates/sql/schema.sql)

* Datos de ejemplo usados en los Casos de Uso: [generators/app/templates/sql/data.sql](generators/app/templates/sql/data.sql)

* Contenido: Para realizar la configuración del servicio y los casos de uso que se deben generar, se  realiza en el archivo [generators/app/config.json](generators/app/config.json)

Se indica:
* El nombre de la compañía.
* El nombre del servicio. 
* La versión de maven del proyecto.
* El puerto sobre el que se levanta el microservicio.
* El nombre del usuario (autor).
* La bandera lombok para emplear las anotaciones @Getter/@Setter en los DTOs y entidades.
* La bandera de redis para indicar si se habilita el servicio de cache de redis.
* La configuración de 1 o más controladores (microservicios).

```json
{
    "company": "Axity",
    "name": "Office",
    "version": "1.0.0",
    "port": 9090,
    "username": "username@axity.com",
    "lombok": true,
    "redis": false,
    "controllers": [ ... ]
}
```

Los controladores es un arreglo de json que configura cada microservicio, su DTO y entity correspondiente.

* El nombre lógico de la entidad (en PascalCase).
* El nombre o ruta de la api.
* El nombre de la entidad (en PascalCase).
* El nombre de la entidad (en PascalCase).
* El nombre físico de la tabla.
* Las propiedades (atributos) de la entidad.

```json
{
    "name": "Office",
    "apiName": "/api/offices",
    "nameCamel": "Office",
    "entity": "Office",
    "entityLower": "office",
    "table": "TBL_Office",
    "properties": [...]
}
```

Las propiedades o atributos es un arreglo de json que configura cada DTO y entidad.

* El nombre del atributo.
* El nombre del atributo en camel case.
* El tipo del atributo, se deben emplear primitivos, wrappers, String, Date, Entidades o List<Entidad>.
* El tipo del atributo del DTO, se deben emplear primitivos, wrappers, String, Date, Entidades o List<Dto>.
* La descripción para swagger.
* El nombre físico de la columna, puede ser null en el caso de mapeos de @OneToMany, @ManyToOne, @ManyToMany. 
* Bandera **primaryKey**, indica si se empleará la anotación @Id.
* Bandera **manyToOne**, indica si se empleará la anotación @ManyToOne. En caso de que sea true es requerido indicar la configuración **manyToOneConfig**.
* Bandera **oneToMany**, indica si se empleará la anotación @OneToMany. En caso de que sea true es requerido indicar la configuración **oneToManyConfig**.
* Bandera **manyToMany**, indica si se empleará la anotación @ManyToMany. En caso de que sea true es requerido indicar la configuración **manyToManyConfig**.
* Bandera **timestamp**, indica si se empleará la anotación @Temporal(TemporalType.TIMESTAMP).
* Bandera **date**, indica si se empleará la anotación @Temporal(TemporalType.DATE).
* Bandera **time**, indica si se empleará la anotación @Temporal(TemporalType.TIME).
* Bandera **update**, indica si llamará el atributo a actualizar en el método Update del microservicio. Importante, sólo puede usarse en primitivos, wrapper o String.
* Bandera **transient**, indica si se omite la serialización del atributo para la librería Gson. Importante, esto debe activarse en las llamadas bidireccionales entre las entidades para evitar anidación cíclica.
* Bandera **jsonIgnore**,indica si se omite la serialización del atributo para la librería Jackson. Importante, esto debe activarse en las llamadas bidireccionales entre las entidades para evitar anidación cíclica.

```json
{
    "name" : "Id",
    "nameCamel" : "id",
    "type" : "[int|Integer|String|Date|EntityDO]",
    "typeDto" : "[int|Integer|String|Date|EntityDto]",
    "description": "The id",
    "column": "cd_id" | null,
    "primaryKey": true,
    "manyToOne": false,
    "manyToOneConfig" : null | {...},
    "oneToMany": false,
    "oneToManyConfig": null  | {...},
    "manyToMany" : false,
    "manyToManyConfig": null  | {...},
    "timestamp": false,
    "date": false,
    "time": false,
    "update": false,
    "transient": false,
    "jsonIgnore": false
}
```

La configuración de @ManyToOne, requiere indicar:
* la columna de la tabla de la entidad (**joinColumn**) y 
* la columna de la tabla de la entidad referenciada (**joinReferenceColumn**)

```json
{
    "manyToOneConfig":{
        "joinColumn": "cd_country",
        "joinReferenceColumn": "cd_id"
    }
}
```   

La configuración @OneToMany, requiere indicar:
* el nombre lógico de la entidad.

```json
{
    "oneToManyConfig": {
        "mappedBy": "country"
    }
}
``` 

La configuración @ManyToMany permite emplear una tabla relacional MxN, hay dos posibles configuraciones:

* Indicando que la anotación está *mapeada* en la relación @ManyToMany de la otra entidad.
* Requiere indicar el nombre de la entidad *mapeada*.

```json
{
    "manyToManyConfig": {
        "mapped": true,
        "mappedBy": "roles"
    }
}
``` 
La otra configuración posible es indicando:
* El nombre de la tabla de relación (jointTable).
* El nombre de la columna la tabla de relación (joinColumn) y su nombre físico en la tabla (joinReferenceColumn).
* El nombre de la columna en la tabla de relación hacia la otra entidad (inverseJoinColumn) y su nombre físico en la tabla relacionada (inverseJoinReferenceColumn).
* La bandera mapped debe ser falsa.
* El atributo mappedBy no es requerido, puede ser nulo.

```json
{
"manyToManyConfig": {
                    "joinTable": "TRL_UserRole",
                    "joinColumn": "cd_user",
                    "joinReferenceColumn": "cd_id",
                    "inverseJoinColumn": "cd_role",
                    "inverseJoinReferenceColumn": "cd_id",
                    "mapped": false,
                    "mappedBy": null
                }
}
``` 

## Generar Servicio

Para generar el servicio e instalación de los paquetes utilizados por el mismo, se deben seguir los siguientes pasos:

* Extraer el repositorio en una ruta adecuada destinada para él.
* Abrir la carpeta con un editor de texto, se recomienda el IDE de Visual Studio Code.
* Instalar el Yeoman, ejecutando el siguiente comando:

```bash
npm install -g yo
```

Tal como se visualiza:

![Audience](../../assets/VisualNpmInstallYo.png)

* Ejecutar el siguiente comando dentro de la ruta `generator/jdk21/`

```bash
npm link
```

Tal como se visualiza:

![Audience](../../assets/VisualNpmLink.png)

* Ejecutar el siguiente comando para descargar los paquetes y dependencias, tal como se visualiza:

```bash
npm ci
```

![Audience](../../assets/VisualNpmInstall.png)

* Ejecutar el siguiente comando para generar el servicio, tal como se visualiza:

```bash
yo jdk21-springboot4
```
--- 

* Si hay un problema al generar el arquetipo, confirma primero que la versión de Node.js cumple los requisitos anteriores.

* Cuándo se genera el nuevo servicio, podemos visualizar la estructura de los siguientes módulos:

1. Application
2. API
3. Facade
4. Services
5. Persistence
6. Model
7. Commons

## Configuración Local

Para realizar el despliegue del Servicio de manera local, se deben realizar los siguientes pasos:

* Al ejecutar `yo jdk21-springboot4`, se crea el proyecto configurado en `generators/app/config.json` dentro de `output/`. Por defecto, el servicio se crea como `office-service`. Accede a la carpeta generada y ejecuta:

```bash
mvn install
```

Tal como se visualiza a continuación:

![Audience](../../assets/MvnInstall.png)

* Ejecutar el siguiente comando:

```bash
mvn package
```

Tal como se visualiza:

![Audience](../../assets/MvnPackage.png)

* Adicional, podemos ejecutar las pruebas unitarias integradas al proyecto generado, se puede realizar ejecutando el siguiente comando:

```bash
mvn test
```

Tal como se visualiza:

![Audience](../../assets/MvnTest.png)

* Acceder desde la ruta: *\axity.office-api\target* y ejecutar el siguiente comando (office-api-1.0.0.jar es el nombre del archivo generado con la ejecución de los comandos anteriores):

```bash
java -jar office-api-1.0.0.jar
```

Tal como se visualiza:

![Audience](../../assets//java%20jar.png)

Después de la ejecución del comando anterior, el Servicio se despliega y ejecuta en el localhost, por lo que se puede acceder a él mediante: http://localhost:9090/swagger-ui/index.html#/.

## Casos de Uso de Ejemplo

ALNILAM incorpora varios casos de uso de ejemplo, si se toma la configuración del puerto por default (9090) del archivo de configuración, al momento de correr el servicio, se puede acceder a la url: http://localhost:9090/swagger-ui/index.html#/, donde se observan:

![Audience](../../assets/DemoUseCases.png)

A continuación, se especifica la funcionalidad que ejemplifican los casos de uso, así como las peticiones GET y POST de cada uno de ellos:

## Manage User

**ALNILAM** dispone de la arquitectura de componentes diseñadas para implementar los Methods HTTP CRUD que serán expuestos a través del servicio. Para lo cual ejemplifica los siguientes métodos:

![Audience](../../assets/MethodsAdministratorUsers.png)

**Descripción del Methods - GET**

* **Funcionalidad:** Obtener los usuarios de forma paginada.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto:** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:** 

    -	Limit – integer
    -	Offset - integer

* **Ejemplo:** http://localhost:9090/api/users?limit=2&offset=1.


* **Http Verb:** GET 

* **Response:** 200 OK

```json
{
   {"header":{"code":0,"message":"OK"},"page":0,"size":2,"pages":10,"registries":20,"data":[{"id":1,"username":"guy.stark","name":"Guy","lastName":"Stark","roles":[{"id":1,"name":"Ventas"}]},{"id":2,"username":"denise.alford","name":"Denise","lastName":"Alford","roles":[{"id":1,"name":"Ventas"}]}]}
}
``` 

**Descripción del Methods - POST**

* **Funcionalidad:** Método que permite agregar un nuevo Usuario.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto:** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:** N/A

* **Body:**

```json
{
  "id": 0,
  "username": "string",
  "name": "string",
  "lastName": "string",
  "roles": [
    {
      "id": 0,
      "name": "string"
    }
  ]
}
``` 

* **Ejemplo:** http://localhost:9090/api/users.

* **Http Verb:** POST 

* **Response:** 201 CREATED

```json
{
  "header": {
    "code": 0,
    "message": "string",
    "detail": "string"
  },
  "body": {
    "id": 0,
    "username": "string",
    "name": "string",
    "lastName": "string",
    "roles": [
      {
        "id": 0,
        "name": "string"
      }
    ]
  }
}
``` 

## Manage Territorys

**ALNILAM** dispone de la arquitectura de componentes diseñadas para implementar los Methods HTTP CRUD que serán expuestos a través del servicio. Para lo cual ejemplifica los siguientes métodos:

![Audience](../../assets/TerritoryManagerMethods.png)

**Descripción del Methods - GET**

* **Funcionalidad:** Obtener los territorios de forma paginada.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:**

    - Limit – integer
    - Offset - integer

* **Ejemplo:** http://localhost:9090/api/territories?limit=2&offset=1.

* **Http Verb:** GET 

* **Response:** 200 OK 

```json
{"header":{"code":0,"message":"OK"},"page":0,"size":2,"pages":2,"registries":4,"data":[{"id":1,"name":"NA"},{"id":2,"name":"EMEA"}]}
```

**Descripción del Methods - POST**

* **Funcionalidad:** Método que permite agregar un nuevo Territorio.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto:** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:** N/A

* **Body:**

```json
{
  "id": 0,
  "name": "México"
}
```

* **Ejemplo:** http://localhost:9090/api/territories.

* **Http Verb:** POST 

* **Response:** 201 CREATED

```json
{"header":{"code":0,"message":"OK"},"body":{"id":102,"name":"México"}}
```

## Manage Roles

**ALNILAM** dispone de la arquitectura de componentes diseñadas para implementar los Methods HTTP CRUD que serán expuestos a través del servicio. Para lo cual ejemplifica los siguientes métodos:

![Audience](../../assets/MethodsAdministratorRoles.png)

**Descripción del Methods - GET**

* **Funcionalidad:** Obtener los roles de forma paginada.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto:** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:**

    - Limit – integer
    - Offset - integer

* **Ejemplo:** http://localhost:9090/api/roles?limit=2&offset=1.

* **Http Verb:** GET 
	
* **Response:** 200 OK 

```json
{"header":{"code":0,"message":"OK"},"page":0,"size":2,"pages":2,"registries":4,"data":[{"id":1,"name":"Ventas"},{"id":2,"name":"AlmacÃ©n"}]}
```

**Descripción del Methods - POST**

* **Funcionalidad** Método que permite agregar un nuevo Rol.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto:** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:** N/A

* **Body:**

```json
{
  "id": 0,
  "name": "Inventarios"
}
```

* **Ejemplo:** http://localhost:9090/api/roles.

* **Http Verb:** POST 

* **Response:** 201 CREATED

```json
{"header":{"code":0,"message":"OK"},"body":{"id":102,"name":"Inventarios"}}

```

## Manage Offices

**ALNILAM** dispone de la arquitectura de componentes diseñadas para implementar los Methods HTTP CRUD que serán expuestos a través del servicio. Para lo cual ejemplifica los siguientes métodos:

![Audience](../../assets/OfficeAdministratorMethods.png)

**Descripción del Methods - GET**

* **Funcionalidad:** Obtener las oficinas de forma paginada.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto:** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:**

    - Limit – integer
    - Offset - integer

* **Ejemplo:** http://localhost:9090/api/offices?limit=2&offset=1.

* **Http Verb:** GET

* **Response:** 200 OK 

```json
{"header":{"code":0,"message":"OK"},"page":0,"size":2,"pages":4,"registries":7,"data":[{"id":1,"city":"San Francisco","phone":"+1 650 219 4782","addressLine1":"100 Market Street","addressLine2":"Suite 300","state":"CA","country":{"id":1,"name":"USA","territory":{"id":1,"name":"NA"}},"postalCode":"94080"},{"id":2,"city":"Boston","phone":"+1 215 837 0825","addressLine1":"1550 Court Place","addressLine2":"Suite 102","state":"MA","country":{"id":1,"name":"USA","territory":{"id":1,"name":"NA"}},"postalCode":"02107"}]}
```

**Descripción del Methods - POST**

* **Funcionalidad:** Método que permite agregar una nueva Oficina.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto:** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:** N/A

* **Body:**

```json
{
  "id": 0,
  "city": "México",
  "phone": "5555555555",
  "addressLine1": "Privada",
  "addressLine2": "Privada",
  "state": "México",
  "country": {
    "id": 1,
    "name": "México",
    "territory": {
      "id": 102,
      "name": "México"
    }
  },
  "postalCode": "86000"
}
```

* **Ejemplo:** http://localhost:9090/api/offices.

* **Http Verb:** POST 

* **Response:** 201 CREATED

```json
{"header":{"code":0,"message":"OK"},"body":{"id":100,"city":"México","phone":"5555555555","addressLine1":"Privada","addressLine2":"Privada","state":"México","country":{"id":1,"name":"USA","territory":{"id":102,"name":"México"}},"postalCode":"86000"}}
```

## Manage Countrys

**ALNILAM** dispone de la arquitectura de componentes diseñadas para implementar los Methods HTTP CRUD que serán expuestos a través del servicio. Para lo cual ejemplifica los siguientes métodos:

![Audience](../../assets/CityManagerMethods.png)

**Descripción del Methods - GET**

* **Funcionalidad:** Obtener los países de forma paginada.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto:** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:**

    - Limit – integer
    - Offset - integer

* **Ejemplo:** http://localhost:9090/api/countries?limit=2&offset=1.

* **Http Verb:** GET 

* **Response:** 200 OK 

```json
{"header":{"code":0,"message":"OK"},"page":0,"size":2,"pages":3,"registries":5,"data":[{"id":1,"name":"USA","territory":{"id":1,"name":"NA"}},{"id":2,"name":"France","territory":{"id":2,"name":"EMEA"}}]}
```

**Descripción del Methods - POST**

* **Funcionalidad:** Método que permite agregar un nuevo país.

* **Url:** Dirección Ip donde se encuentre publicado el servicio (Se utiliza localhost de prueba).

* **Puerto:** Puerto donde se encuentre publicado el servicio (Se utiliza el puerto 9090 de prueba).

* **Parámetros:** N/A

* **Body:**

```json
{
  "id": 0,
  "name": "México",
  "territory": {
    "id": 1,
    "name": "México"
  }
}
```

* **Ejemplo:** http://localhost:9090/api/countries.

* **Http Verb:** POST 

* **Response:** 201 CREATED

```json
{"header":{"code":0,"message":"OK"},"body":{"id":100,"name":"México","territory":{"id":1,"name":"México"}}}
```

## Coverage-module
Se añadió un módulo adicional, con la finalidad de poder concentrar todos los reportes generados por JaCoCo. Este módulo se llama *coverage-module* y para ejecutarlo basta con ejecutar:
```bash
mvn verify -DskipTests
```
Se sugiere anteriormente haber hecho un ```mvn install``` o ```mvn package```, con las pruebas unitarias, y no volver a ejecutarlas en el *verify*.

## Contributors

Javier Rodríguez [francisco.rodriguez@axity.com]  

Hugo Meraz [hugo.meraz@axity.com]

Guillermo Segura Olivera [guillermo.segura@axity.com]  

Cesar Cruz Arredondo [cesar.cruz@axity.com]  

José Alejandro Barbosa Casillas [jose.barbosa@axity.com]  

## License

[MIT](https://opensource.org/licenses/MIT)

## CReA

<div align="center">
  <img src="assets/CReA.png" alt="CReA - Componentes Reutilizables Aceleradores">
</div>
# REQ-003: API de gestión local aislada

Esta sección describe la implementación REQ-003; las secciones anteriores conservan
las instrucciones del arquetipo. Requiere Java 21, Maven (no hay Wrapper) y una base
**propia y autorizada PostgreSQL 18**. No utilizar bases compartidas ni perfiles
`local`, `development` o `production` para este recorrido. No integra Keycloak,
Kafka, IA ni otros servicios. **No es una configuración de producción.**

## Construcción y ejecución

Desde `Backend/testmanagement-service`:

```powershell
mvn -B -ntp verify
mvn -B -ntp install
# Proporcionar estas variables mediante el entorno, sin guardarlas en Git:
# REQ003_DB_URL=jdbc:postgresql://127.0.0.1:<puerto>/<base-propia>
# REQ003_DB_USER y REQ003_DB_PASSWORD
java -jar .\axity.testmanagement-api\target\testmanagement-api-1.0.0.jar --spring.profiles.active=req003
```

El perfil `req003` es optativo y exclusivo; rechaza otros perfiles simultáneos y
un `server.address` distinto de `127.0.0.1`, incluso si viene del entorno. Escucha
en `127.0.0.1:9090`. No publicar mediante proxy/túnel ni usar en redes compartidas:
no hay autenticación ni autorización de usuarios en este alcance. La pertenencia
de recursos **no** sustituye la autorización futura. Los ejemplos legacy siguen
existiendo, no son endpoints v1 y no deben usarse contra esta base.

Liquibase aplica automáticamente el changelog XML existente en el módulo
`persistence`, con metadatos en `public` y datos en `management`. La cuenta debe
tener permisos para las migraciones aprobadas. Se detiene si encuentra un esquema
`management` no registrado. No activar SQL init, no ejecutar `schema.sql`, no
activar DDL Hibernate. El perfil configura `spring.sql.init.mode=never`,
`ddl-auto=none`, sin validación de las tablas legacy de ejemplo. Fuera de `req003`,
Liquibase queda desactivado para preservar el recorrido H2 del arquetipo.

## Contrato implementado

Fuente: [contrato REST v1](../../Documentación/contracts/testmanagement-v1.openapi.yaml).
Los 22 métodos HTTP se implementan en `api.v1.ManagementController`, fuera del
pointcut legacy `controller.*` y con Problem Details propio de mayor prioridad.

| Colección | Métodos |
|---|---|
| `/api/v1/projects` | GET paginado, POST |
| `/api/v1/projects/{projectId}/applications` | GET paginado, POST |
| `/api/v1/projects/{projectId}/applications/{applicationId}/environments` | GET paginado, POST |
| `/api/v1/projects/{projectId}/applications/{applicationId}/cases` | GET paginado, POST |

Cada colección tiene un recurso `/{projectId}`, `/{applicationId}`,
`/{environmentId}` o `/{caseId}` con GET, PUT y DELETE. POST responde 201,
GET/PUT 200, DELETE 204. PUT exige `lockVersion` en JSON y DELETE lo exige como
query parameter. No hay cascadas: dependencias, duplicados o versiones obsoletas
responden 409. Las operaciones hijas comprueban todos los padres (404 si difieren).
Listados: `page=0`, `size=20`, máximo 100; orden `code,id`; respuesta
`items,page,size,totalElements,totalPages`. Códigos recortados en extremos,
sensibles a mayúsculas y únicos por padre (proyecto global); pueden modificarse.
Un PUT de caso aceptado **siempre** incrementa `revision`, aun con contenido igual.
Es un contador actual, sin historial inmutable. Los casos no tienen ambiente.

Ambientes aceptan URL HTTP(S) absoluta con host, sin credenciales. Guardarla no
resuelve DNS ni permite navegar. Los DTO de respuesta son explícitos; las entidades
JPA no se serializan. Dozer y sus mapeos legacy se conservan; no se fuerza Dozer
para records ni para mapear asociaciones. Transacciones en `ManagementService`,
con flush antes de responder. La fachada valida Excel antes de invocar el bean
transaccional separado; un conflicto durante flush revierte el lote completo.

## Excel

- Plantilla generada: `GET /api/v1/case-import-template`, descarga
  `case-import-template.xlsx`, hoja vacía `Cases` con encabezados, sin seeds.
- Importación: `POST /api/v1/projects/{projectId}/applications/{applicationId}/cases/import`,
  `multipart/form-data`, parte `file`. Respuesta 201: `importedCount,caseIds`.
- Exactamente una hoja `Cases` y cuatro columnas textuales, en este orden:
  `caseCode,title,instructions,expectedText`. Una fila por caso; las instrucciones
  conservan saltos de línea. No se aceptan columnas extra ni filas vacías dentro
  del rango utilizado. La fila 1 es el encabezado; el primer dato es fila 2.
- Máximos: 5 MiB comprimidos, 1000 filas, 100 errores; código 80 caracteres,
  título 200, instrucciones 8000 y esperado 1000; todos obligatorios no blancos.
- Duplicados en archivo o existentes: 422; cualquier error: cero inserciones.
  Reimportar no sobrescribe. Conflictos concurrentes de BD: 409, rollback total.
- Se verifica ZIP/OOXML real, no solo extensión/MIME. Se rechazan fórmulas (sin
  evaluarlas), macros, cifrado, partes binarias, enlaces externos y XML con DTD.
  ZIP: máximo 1000 entradas, 10 MiB por entrada, 50 MiB expandidos totales,
  ratio mínimo 1%; lectura real acotada además del tamaño declarado. XML:
  100000 elementos/entrada, profundidad 128, 100 atributos por elemento y
  presupuesto textual 10 MiB/entrada. No se extrae a rutas del cliente.
- Formato inseguro/no OOXML: 415; semántica/encabezados/filas: 422; tamaño: 413;
  sintaxis REST: 400. Errores `application/problem+json`, sin SQL/stack traces,
  con `errors` hasta 100 y coordenadas Excel 1-based. No se registran archivos
  ni contenido de casos.

Dependencias añadidas: POI OOXML 6.0.0 (metadata oficial Maven Central comprobada,
licencia Apache-2.0), starter Liquibase y driver PostgreSQL gestionados por el BOM.
Commons IO 2.22.0 se declara en API: es la versión requerida por POI y evita que
la transitiva antigua de Dozer provoque `NoSuchMethodError`; sin cambiar Dozer,
Boot ni Java. No hay herramienta de auditoría CVE configurada: no se afirma
un análisis de vulnerabilidades completo.

## Pruebas reproducibles

```powershell
# Todas las pruebas existentes y nuevas, con PG efímero y HTTP loopback:
.\scripts\Test-Req003.ps1
# Solo lector Excel + integración PostgreSQL/REST:
.\scripts\Test-Req003.ps1 -Focused
```

El script crea exclusivamente un contenedor propio con nombre aleatorio y etiqueta
`scope=req003`, contraseña sintética aleatoria, memoria limitada y puerto dinámico
publicado solo en `127.0.0.1`. Usa PostgreSQL 18.7 verificado mediante imagen fijada
`postgres@sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328`.
No reutiliza bases existentes. Ejecuta `mvn verify`, muestra versión/checksums,
elimina su propio contenedor/volúmenes en `finally` y elimina las variables de
prueba. Copia resúmenes de texto a `.tmp/req003/` (ignorado); no copia XML de
Surefire, que contiene propiedades del proceso. `summary.json` conserva resultado
Maven, totales de pruebas del recorrido actual y versión/checksums PostgreSQL,
sin contraseñas ni propiedades JVM. Los fallos nativos de consulta y limpieza
se notifican explícitamente. El fallback 500 registra solo tipo de excepción y
UUID generado por servidor, devuelto como `X-Correlation-ID`, sin mensajes ni causas.
Informes JaCoCo quedan en
`coverage-module/target/site/jacoco-aggregate/` con las exclusiones heredadas;
no se interpreta su porcentaje como cobertura completa del código nuevo.

Sin el script, `mvn verify` ejecuta las pruebas legacy/lector y omite explícitamente
`ManagementPostgresTest` si no existe `REQ003_TEST_DB_URL`. Para usar esa clase
manualmente se exige una BD PostgreSQL 18 recién creada y desechable mediante
`REQ003_TEST_DB_URL` (loopback), `REQ003_TEST_DB_USER`, `REQ003_TEST_DB_PASSWORD`.
Nunca apuntar a una BD compartida. La clase aplica migraciones, repite Liquibase
verificando cero cambios/checksums y prueba CRUD, ownership, versiones, deletes
restrictivos, importación multipart, reimportación, rollback y concurrencia.

---
