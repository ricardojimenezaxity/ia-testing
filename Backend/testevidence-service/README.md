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
# REQ-004 — Evidencias PNG locales (2026-12-07)

## Estado real y alcance

Implementación nueva independiente del arquetipo: cuatro operaciones bajo
`/api/v1/projects/{projectId}/executions/{executionId}/evidences`, sin PUT/DELETE.
Controller → Facade → Service → Repository, siete módulos conservados, Java 21 /
Boot 4.2.0. Se añaden únicamente driver PostgreSQL y starter Liquibase administrados
por el BOM; Dozer, Springdoc y los ejemplos anteriores permanecen sin sustitución.
El entrypoint REQ004 no escanea controladores/aspectos/entidades de ejemplo.
No hay llamadas a otros servicios, Kafka, Node ni Keycloak. Modo **solo local aislado,
sin autenticación**: los identificadores de proyecto no acreditan identidad.

## Arranque específico (PowerShell, desde este componente)

Se requiere PostgreSQL 18 propio **nuevo**, accesible solo en loopback y provisionado
por el operador, y una raíz persistente absoluta externa al workspace, ya existente,
exclusiva del servicio. No usar bases compartidas ni ejecutar los SQL de ejemplo.
No se crea una raíz implícita; se crean `staging`, `files` y `multipart` dentro de ella.
No montar archivos de otros servicios ni otorgar escritura a terceros. Usar ACL/permisos
del SO para propiedad exclusiva; no se configura ACL desde Java. No usar este perfil
en combinación con local/development/production. El main rechaza perfiles combinados,
bind distinto de 127.0.0.1 y URL JDBC distinta de PostgreSQL loopback con puerto explícito.

```powershell
$env:REQ004_DB_URL = 'jdbc:postgresql://127.0.0.1:5432/evidence_local'
$env:REQ004_DB_USER = '<usuario local exclusivo>'
$env:REQ004_DB_PASSWORD = '<inyectar sin guardar ni registrar>'
$env:REQ004_STORAGE_ROOT = '<raíz absoluta persistente existente fuera del repositorio>'
mvn -Preq004 clean verify -B -ntp
java -jar axity.testevidence-api/target/testevidence-api-1.0.0.jar --spring.profiles.active=req004
```

Puerto 9091, bind 127.0.0.1. `spring.sql.init.mode=never`, Hibernate `none`, sin
dialecto H2 en REQ004. Liquibase habilitado solo en REQ004, historial en `public`,
changelog `classpath:db/changelog/db.changelog-master.xml` del propietario Liquibase.
Los tests de ejemplo retienen perfil local y H2 únicamente para su regresión histórica;
**no** son integración de Evidence. No modificar los changesets publicados.

Ejemplo con un PNG sintético no sensible y UUID de proyecto generado localmente:

```powershell
$project = [guid]::NewGuid().ToString()
$base = "http://127.0.0.1:9091/api/v1/projects/$project/executions/local_run/evidences"
curl.exe -sS -H 'Idempotency-Key: local_capture_1' -F 'caseId=case_1' -F 'file=@synthetic.png;type=image/png' $base
curl.exe -sS "$base`?page=0&size=20&caseId=case_1"
# Sustituir UUID por el id retornado. El cliente decide dónde guardar bytes, nunca el servidor.
curl.exe -sS -D - "$base/<UUID>/content"
```

## Custodia, recuperación y límites

PNG hasta 5,242,880 bytes, MIME exacto `image/png`; extensión/nombre cliente ignorados.
IDs externos `[a-zA-Z0-9_-]{1,80}`, proyecto/evidencia UUID, caso opcional. Listado
ascendente `createdAt,id`, página inicial 0/tamaño 20/máximo 100, filtro por caso.
404 exige coincidencia de proyecto, ejecución e id. DTO no incluye storageKey,
idempotencyKey ni paths. Descarga original verificada con attachment UUID y nosniff.
Problem Details 400/404/409/413/415/422/500; instance URN de correlación generada,
sin reflejar URI arbitraria ni mensajes internos. Logging del perfil restringido a
eventos propios tipo/correlación y conteo de huérfanos, sin stack, SQL o rutas.

Validación PNG: firma, límites de chunks, CRC, IHDR/PLTE/IDAT/IEND, orden contiguo
IDAT, profundidad/tipo de color, zlib exacto, filtros scanline, Adam7 y decoder JDK
ImageIO sin cache en disco. Dimensiones <=8192 por lado, <=16 millones de píxeles,
inflación <=64 MiB; el decode se serializa para acotar presión concurrente. Se
admiten color gris/RGB/indexado/alpha y profundidad PNG legal. Solo ancillary
`tRNS,sRGB,gAMA,cHRM,pHYs,sBIT,bKGD,tIME`, únicos y con longitudes verificadas;
se rechaza APNG, texto, perfiles ICC y chunks desconocidos. Esta política restrictiva
puede rechazar PNG válidos con metadatos ajenos a capturas: se responde 422, nunca
se recodifica ni se eliminan metadatos silenciosamente. Se comprobó aceptación sin
modificar la política contra la captura sintética MCP real autorizada de REQ001,
copiada sin modificaciones a `axity.testevidence-api/src/test/resources/evidence/req001-greeting.png`.
Fixture de 9,848 bytes, SHA-256
`9717525672d1ea31dd170427f7c455f877f90f0cc4c45393b8cccfddbf708e5f`, procedente
únicamente de `greeting.png` del recorrido REQ001 autorizado. `Req001PngCompatibilityTest`
verifica hash/tamaño/validador sin depender de `.tmp`; `EvidencePostgresTest` verifica
multipart 201, hash/tamaño persistidos, descarga byte a byte y repetición 200 con la
misma referencia sobre PG18 real. No se llamó nuevamente a MCP ni LLM ni se leyeron
otras capturas. Los demás casos PNG usan imágenes sintéticas generadas por JDK.
Máximo multipart 5,373,952 bytes (overhead acotado), 8 threads/16 conexiones Tomcat.

SHA-256 y tamaño se calculan durante streaming limitado a staging UUID. `force(true)`
antes de reserva PENDING en transacción corta separada; move atómico sin opción de
reemplazo, verificación final y commit AVAILABLE independiente. No existe transacción
FS/BD. Raíz sin symlinks/reparse en su cadena de padres, FileLock exclusivo obligatorio;
si el SO/filesystem no soporta locks/move atómico, falla, no degrada a copia o lock ficticio.
El no-reemplazo requiere raíz exclusiva sin escritores externos: lock + claves UUID +
comprobación del destino evitan reutilización entre escritores del servicio. No se
promete seguridad frente a un administrador que modifica la raíz simultáneamente.

Reintento idéntico AVAILABLE **verifica el archivo definitivo**; diferencias de caso,
hash/tamaño/tipo, PENDING o ERROR producen 409. Descarga ausente/corrupta marca ERROR y
409; fallo de BD/infraestructura no traducible produce 500 seguro. Ante fallo después
de reserva se preserva el estado recuperable. Antes de reserva solo se borra staging
propio definitivamente no referenciado; si el commit/query es ambiguo, se conserva.
Recuperación solo al arrancar antes de aceptar tráfico, con lock: PENDING staged/final
válido → AVAILABLE; ausentes/corruptos → ERROR. ERROR no se readopta; huérfanos se
inventarían por conteo y se preservan. No hay endpoint de reconciliación ni borrado.

No hay TTL, cuota ni borrado automático; el operador administra capacidad y respaldo
coherente de PostgreSQL + raíz completa. No borrar huérfanos ni hacer rollback
destructivo. fsync del archivo y rename no garantizan supervivencia a corte eléctrico
(no fsync portable del directorio ni transacción conjunta). Recuperar desde copias
consistentes, manteniendo historial Liquibase; investigar ERROR/huérfanos sin adopción
silenciosa. Temporales multipart son transporte gestionado por servlet, no custodia.

## Verificación reproducible y pendientes

No hay Maven Wrapper en este componente; se usó Maven 3.8.5 / JDK 21.0.8.
`./scripts/verify-req004.ps1 -Postgres` ejecuta `mvn -Preq004 clean verify -B -ntp`
con integración PostgreSQL habilitada. Resultado: **191 detectadas: 190 PASS, 0 fallos,
0 errores, 1 omitida**. Regresión histórica: 128 PASS. Nuevas: 62 PASS; prueba
symlink omitida por permisos Windows. La integración PostgreSQL sí fue ejecutada.
Reportes Surefire y JaCoCo en `target` de cada módulo; resumen sanitizado en
`.tmp/req004/summary.json` (ignorado). No confundir mocks de metadatos y filesystem
real con integración PostgreSQL ni reinicio de proceso.
Dependencias empaquetadas verificadas: Boot 4.2.0, Liquibase 5.0.4 y PostgreSQL JDBC
42.7.14 (BOM, sin overrides); el offline 5.0.2 informado por Liquibase worker no
equivale a validación runtime de 5.0.4.

```powershell
./scripts/verify-req004.ps1              # suite sin PostgreSQL
./scripts/verify-req004.ps1 -Postgres    # solo Docker local autorizado, BD desechable
```

El script crea nombre aleatorio/label req004, PostgreSQL 18, memoria 512MiB/1 CPU,
red Docker bridge dedicada y puerto publicado exclusivamente en 127.0.0.1 aleatorio,
credenciales efímeras por entorno; limpia únicamente sus recursos y volúmenes propios.
Topología autorizada para BD local con datos sintéticos, sin navegador ni servicios
externos. Falla si no puede mantener esas condiciones, sin activar Docker Desktop.
No usar opt-in manual contra una BD
existente. La prueba preparada verifica tres changesets, checksums repetidos, esquema,
uniques/índice, una restricción, HTTP, hash, pertenencia, concurrencia y reinicio real de
contexto con la misma BD/FS y liberación/readquisición del FileLock. Incluye recuperación
real de PENDING staged y publicado, PENDING ausente y AVAILABLE corrupto, preservación
de huérfano y rechazo del offset de página fuera del rango entero. No implementa
crash/reinicio de proceso JVM completo. El resumen JSON se genera automáticamente
desde Surefire, consultas PostgreSQL de versión/checksums y códigos de limpieza; no
almacena XML de tests, credenciales ni mensajes internos.

Ejecución real Docker Linux 28.3.2: el intento inicial con red interna no publicó
puerto host; quedó limpio y fue reemplazado por bridge dedicada según autorización.
**PASS PostgreSQL 18.7 (Debian 18.7-1.pgdg13+5)**: tres changesets aplicados, repetición
sin nuevos cambios ni variación de checksums, una tabla/dos restricciones únicas/índice esperado,
restricción size_bytes, HTTP real, idempotencia/concurrencia y reinicio de contexto.
Contenedor con volúmenes y red temporales eliminados. No se modificó configuración host.
Permanecen **NOT_RUN** crash de proceso, disco físicamente lleno/read-only,
pruebas completas de todas las restricciones y validación symlink Linux.
Windows denegó crear symlinks; no se elevaron permisos ni se deshabilitaron controles.
Fallos sintéticos de I/O/commit/reserva complementan, pero no sustituyen, los escenarios
de recuperación parcial ejecutados con PostgreSQL y filesystem reales.

---
