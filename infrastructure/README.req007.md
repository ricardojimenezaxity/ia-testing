# Operación local REQ007

Implementación en validación, **no declarar entorno VERIFIED** hasta completar las pruebas integrales. No despliega Keycloak ni llama modelos reales. Conservar Node 26.13.0/TypeScript 5.6.3 y los tres JAR REQ007 provistos por Java.

Docker Desktop 28.3.2 no publica puertos sobre estas redes internas, incluso con `gateway_mode_ipv4:nat` explícito: `HostConfig.PortBindings` contiene loopback pero `NetworkSettings.Ports` queda vacío. No se habilita `internal:false`. Alternativa comprobada: `-HostRelay` quita la publicación Docker y utiliza un relay **host-only** a destino fijo `http://portal:8080` a través del driver propietario. Sin shell, socket montado, secretos en CLI, proxy CONNECT ni URL arbitraria. Autorization circula solo en memoria/stdin hacia nginx; no se registra. Límite 8 solicitudes, cuerpos 6 MiB y plazos finitos. No es un gateway productivo ni acredita login Keycloak.

Operación comprobada (dos terminales; relay en foreground, detener con Ctrl+C):

```powershell
# Terminal 1: no reinicializar el estado ya creado.
./infrastructure/run.req007.ps1 -Action resume -ConfigPath ./infrastructure/req007.test.config.json -UseBuiltImages -HostRelay
# Terminal 2, después de BACKENDS_READY:
node infrastructure/portal-loopback.req007.cjs req007-test
# Terminal 1: portal http://127.0.0.1:8080/ y JSON público devuelven 200.
./infrastructure/run.req007.ps1 -Action fresh -ConfigPath ./infrastructure/req007.test.config.json -HostRelay
./infrastructure/run.req007.ps1 -Action persist -ConfigPath ./infrastructure/req007.test.config.json -HostRelay
./infrastructure/run.req007.ps1 -Action stop -ConfigPath ./infrastructure/req007.test.config.json -HostRelay
```

`fresh` reutiliza catálogo/casos y genera solo claves nuevas de ejecución, conserva summary original y escribe `fresh-<runId>.json`. `persist` comprueba originales y nuevos. Después de stop detener también el relay foreground; resume no arranca procesos host implícitos. Sin `-HostRelay`, el script exige acceso host directo y falla cerrado si Docker no publica.

## Perfil sintético TEST ONLY

El emisor HTTPS de pruebas genera una clave RSA efímera por proceso y publica JWKS; valida credenciales técnicas sintéticas. No es Keycloak ni acredita login SPA/Code+PKCE. Los tokens permanecen en memoria, no en reportes o argumentos. El portal mantiene la configuración del Keycloak real: el driver sintético prueba APIs por HTTP, no suplanta login UI.

Desde la raíz, Windows PowerShell:

```powershell
./infrastructure/run.req007.ps1 -Action init -ConfigPath ./infrastructure/req007.test.config.json -AllowLocalSecretStore
./infrastructure/run.req007.ps1 -Action start -ConfigPath ./infrastructure/req007.test.config.json
./infrastructure/run.req007.ps1 -Action test -ConfigPath ./infrastructure/req007.test.config.json
./infrastructure/verify-persistence.req007.ps1 -Project req007-test -Action capture
./infrastructure/run.req007.ps1 -Action stop -ConfigPath ./infrastructure/req007.test.config.json
./infrastructure/run.req007.ps1 -Action resume -ConfigPath ./infrastructure/req007.test.config.json
./infrastructure/run.req007.ps1 -Action persist -ConfigPath ./infrastructure/req007.test.config.json
./infrastructure/verify-persistence.req007.ps1 -Project req007-test -Action compare
./infrastructure/run.req007.ps1 -Action verify -ConfigPath ./infrastructure/req007.test.config.json
```

`init` exige opt-in, directorio ignorado y ACL exclusiva del propietario Windows. Genera solo contraseñas de BD y credenciales sintéticas en el perfil de pruebas. No repetir init para reparar un estado existente. `init-tls` únicamente completa una inicialización interrumpida antes de existir archivos TLS; nunca reemplaza claves/contraseñas existentes. Certificado local público válido siete días; no se desactiva TLS. El estado secreto está en `.local/req007/<project>/`, los reportes sintéticos saneados en `.tmp/req007/<project>/`. No imprimir el estado ni incluirlo en tickets.

Tres volúmenes exclusivos conservan PostgreSQL, Evidence y logs KRaft. `stop` conserva contenedores, redes y volúmenes; `resume` valida propiedad, reutiliza identidad/contraseñas, no vuelve a sembrar casos ni ejecuta navegador. No usar `down -v`, prune ni adoptar volúmenes REQ005. Verificación renueva atestación ligada a instancia durante una hora; vencida, Node no inicia otra ejecución hasta verificar. No se permite binding arbitrario del workspace/socket Docker.

Arranque falla cerrado por etapas. Después de un fallo detener con el mismo config; no borrar el estado para obtener otro cluster. Un init incompleto de volúmenes solo puede completar volúmenes vacíos y con etiquetas del namespace retenido.

## Perfil real

`req007.config.example.json` contiene los datos públicos confirmados y placeholders **obligatoriamente inválidos**. Requiere IDs técnicos Execution/Node distintos de SPA, audiencias técnicas distintas de `account`, IPv4 públicas aprobadas para pinning de egreso e ID de ambiente existente. No asignar esos valores por analogía con `omnicanal-web`. El archivo técnico de entrada contiene exclusivamente `executionSecret` y `nodeSecret`, debe estar dentro de `.local/req007/`, excluido y con ACL exclusiva del usuario actual; se recibe por `-TechnicalKeyFile` al init autorizado, nunca por argumentos de contraseña.

La única salida de red es CONNECT por proxy al hostname de identidad exacto y puerto 443 fijado a IP pública; Java recibe propiedades JVM y Node usa proxy de entorno con excepciones internas exactas. MCP/fixture no tienen ruta por defecto ni acceso a ese proxy. El upload técnico Node usa `https://evidence-upload:8443/` con CA pública confiada, ruta POST exacta y validación JWT adicional en Evidence. El gateway público no recibe upload técnico.

Ejemplo de comandos del perfil real, **no ejecutados** (primero completar archivo público y preparar archivo técnico privado con ACL exclusiva, nunca pegar secretos en terminal/chat):

```powershell
./infrastructure/run.req007.ps1 -Action init -ConfigPath ./infrastructure/req007.real.config.json -TechnicalKeyFile ./.local/req007/technical-keys.json -AllowLocalSecretStore
./infrastructure/run.req007.ps1 -Action start -ConfigPath ./infrastructure/req007.real.config.json -HostRelay
node infrastructure/portal-loopback.req007.cjs req007
./infrastructure/run.req007.ps1 -Action verify -ConfigPath ./infrastructure/req007.real.config.json -HostRelay
./infrastructure/run.req007.ps1 -Action stop -ConfigPath ./infrastructure/req007.real.config.json -HostRelay
```

`req007.real.config.json` es copia pública propia del ejemplo con todos los placeholders resueltos, no archivo de secretos. No cambiar el config después de init. Falta proporcionar IDs técnicos, audiencias, secretos y pins aprobados; ninguna audiencia se deduce de `account`. El script no crea clientes Keycloak.

Login real y llamadas técnicas reales: pendientes hasta proporcionar identidades/configuración/credenciales mediante mecanismo local seguro. Nunca introducir bearer de usuario como credencial técnica. No ejecutar el driver sintético con perfil real.

Pruebas puras: `node --test tests/integration/req007/config.spec.cjs`. Regresión Node: scripts `req001:test`, `req002:test`, `req005:test` existentes. No hay script lint configurado. Las pruebas pendientes de broker/rebalance/ACK, reinicio de worker, persistencia de offsets y UI real deben informarse separadamente; un PASS de mocks no las acredita.
