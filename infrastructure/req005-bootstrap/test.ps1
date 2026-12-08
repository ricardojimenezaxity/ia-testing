# Prueba exclusiva: crea y retira solo contenedor/red propios; datos en tmpfs, sin volumen.
$ErrorActionPreference = 'Stop'
$project = 'req005boot' + [Guid]::NewGuid().ToString('N').Substring(0,10)
$network = $project + '_bootstrap-db'
$name = $project + '-postgres'
$file = (Resolve-Path (Join-Path $PSScriptRoot '../compose.req005.yaml')).Path
$creds = @{}
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
foreach ($key in @('Admin','Management','Evidence','Execution')) {
    $bytes = New-Object byte[] 32
    $rng.GetBytes($bytes)
    $creds[$key] = ([BitConverter]::ToString($bytes)).Replace('-','').ToLowerInvariant()
    [Array]::Clear($bytes,0,$bytes.Length)
}
$rng.Dispose()
function Check { if ($LASTEXITCODE -ne 0) { throw 'Disposable test command failed' } }
try {
    & docker network create --internal --label "com.docker.compose.project=$project" --label com.docker.compose.network=bootstrap-db $network
    Check
    & docker run -d --name $name --network $network --network-alias postgres `
        --label "com.docker.compose.project=$project" --label com.docker.compose.service=postgres `
        --label com.docker.compose.oneoff=False --label com.docker.compose.container-number=1 --label com.docker.compose.config-hash=req005bootstrap-test `
        --label "com.docker.compose.project.config_files=$file" `
        --user 999:999 --read-only --cap-drop ALL --security-opt no-new-privileges:true --log-driver none `
        --tmpfs /var/lib/postgresql:uid=999,gid=999,mode=0700 --tmpfs /var/run/postgresql:uid=999,gid=999 `
        --tmpfs /run/secret:uid=999,gid=999,mode=0700 --tmpfs /tmp:uid=999,gid=999 `
        -e POSTGRES_USER=req005_admin -e POSTGRES_DB=postgres -e POSTGRES_PASSWORD_FILE=/run/secret/password `
        --entrypoint /bin/sh postgres:18 -c 'while [ ! -f /run/secret/ready ]; do sleep 1; done; exec /usr/local/bin/docker-entrypoint.sh postgres -c log_statement=none -c log_min_error_statement=panic'
    Check
    $creds.Admin | & docker exec -i $name /bin/sh -c 'umask 077; tr -d "\r\n" > /run/secret/password; touch /run/secret/ready'
    Check
    for ($i=0; $i -lt 40; $i++) {
        & docker exec $name pg_isready -q -U req005_admin -d postgres
        if ($LASTEXITCODE -eq 0) { break }
        Start-Sleep 1
    }
    Check
    & (Join-Path $PSScriptRoot '../bootstrap.req005.ps1') -Project $project -ComposeFile $file -Credentials $creds
    $query = @'
SELECT current_setting('server_version');
SELECT CASE WHEN (SELECT count(*) FROM public.databasechangelog) = 10
 AND (SELECT count(*) FROM pg_roles WHERE rolname IN ('req005_management','req005_evidence','req005_execution') AND rolcanlogin AND NOT rolsuper AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls AND NOT rolinherit) = 3
 AND NOT EXISTS (SELECT 1 FROM pg_auth_members m JOIN pg_roles r ON r.oid=m.member WHERE r.rolname IN ('req005_management','req005_evidence','req005_execution'))
 AND (SELECT count(*) FROM pg_database d JOIN pg_roles r ON r.oid=d.datdba WHERE d.datname IN ('req005_management','req005_evidence','req005_execution') AND d.datname=r.rolname) = 3
 AND NOT EXISTS (SELECT 1 FROM pg_roles r CROSS JOIN pg_database d WHERE r.rolname IN ('req005_management','req005_evidence','req005_execution') AND d.datname IN ('req005_management','req005_evidence','req005_execution','postgres') AND has_database_privilege(r.oid,d.oid,'CONNECT') <> (r.rolname=d.datname))
 THEN 'PASS: metadata, role attributes, memberships, ownership, CONNECT matrix' ELSE 'FAIL' END;
'@
    $result = & docker exec $name psql -U req005_admin -d postgres -Atc $query
    Check
    $result
    if ($result -contains 'FAIL') { throw 'Isolation check failed' }
    # Repeat wrapper invocation must preserve the ten identities and all checksums.
    $before = & docker exec $name psql -U req005_admin -d postgres -Atc "SELECT md5(string_agg(id || ':' || md5sum || ':' || orderexecuted::text, ',' ORDER BY orderexecuted)) FROM public.databasechangelog"
    Check
    & (Join-Path $PSScriptRoot '../bootstrap.req005.ps1') -Project $project -ComposeFile $file -Credentials $creds
    $after = & docker exec $name psql -U req005_admin -d postgres -Atc "SELECT md5(string_agg(id || ':' || md5sum || ':' || orderexecuted::text, ',' ORDER BY orderexecuted)) FROM public.databasechangelog"
    Check
    if ($before -ne $after) { throw 'Repeat changed migration history' }
    Write-Output 'PASS: repeat preserves migration identities/checksums/order'
} finally {
    & docker rm -f $name
    & docker network rm $network
    $creds.Clear()
}
