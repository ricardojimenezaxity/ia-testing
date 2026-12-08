[CmdletBinding()]
param([Parameter(Mandatory=$true)][ValidateSet('testmanagement','testevidence','testexecution')][string]$Component)
$ErrorActionPreference = 'Stop'
$backend = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$path = Join-Path $backend ($Component + '-service')
$name = 'req007-java-' + [guid]::NewGuid().ToString('N').Substring(0,12)
$network = $name + '-net'
$created = $false
$networkCreated = $false
$environmentKeys = @('POSTGRES_PASSWORD','REQ003_TEST_DB_URL','REQ003_TEST_DB_USER','REQ003_TEST_DB_PASSWORD',
    'REQ003_DB_URL','REQ003_DB_USER','REQ003_DB_PASSWORD','REQ004_DB_URL','REQ004_DB_USER','REQ004_DB_PASSWORD',
    'REQ004_DISPOSABLE_DB','REQ005_TEST_DB_URL','REQ005_TEST_DB_USER','REQ005_TEST_DB_PASSWORD')
$savedEnvironment = @{}
foreach ($key in $environmentKeys) { $savedEnvironment[$key] = [Environment]::GetEnvironmentVariable($key,'Process') }
try {
    docker network create --driver bridge --label qa.scope=req007-java $network
    if ($LASTEXITCODE -ne 0) { throw 'REQ007_TEST_NETWORK_FAILED' }
    $networkCreated = $true
    $env:POSTGRES_PASSWORD = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
    docker run --detach --name $name --label qa.scope=req007-java --network $network `
        --user 999:999 --read-only --cap-drop ALL --security-opt no-new-privileges:true `
        --log-driver none --memory 512m --cpus 1 --pids-limit 128 --publish '127.0.0.1::5432' `
        --tmpfs /var/lib/postgresql:rw,nosuid,nodev,size=536870912,uid=999,gid=999 `
        --tmpfs /var/run/postgresql:rw,nosuid,nodev,size=16777216,uid=999,gid=999 `
        --tmpfs /tmp:rw,nosuid,nodev,size=16777216,uid=999,gid=999 `
        --env POSTGRES_PASSWORD --env POSTGRES_USER=req007_synthetic --env POSTGRES_DB=req007_synthetic postgres:18
    if ($LASTEXITCODE -ne 0) { throw 'REQ007_TEST_POSTGRES_FAILED' }
    $created = $true
    $ready = $false
    for ($i=0; $i -lt 60; $i++) {
        # TCP excludes the temporary socket-only initialization server.
        docker exec $name pg_isready -q -h 127.0.0.1 -U req007_synthetic -d req007_synthetic
        if ($LASTEXITCODE -eq 0) { $ready=$true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw 'REQ007_TEST_POSTGRES_TIMEOUT' }
    $binding = docker port $name 5432/tcp
    if ($LASTEXITCODE -ne 0 -or $binding -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'REQ007_TEST_LOOPBACK_REQUIRED' }
    $url = 'jdbc:postgresql://127.0.0.1:' + $Matches[1] + '/req007_synthetic'
    docker exec $name psql -U req007_synthetic -d req007_synthetic -Atc 'SHOW server_version'
    if ($LASTEXITCODE -ne 0) { throw 'REQ007_TEST_POSTGRES_VERSION_FAILED' }
    $prefix = switch ($Component) { 'testmanagement' {'REQ003_TEST'} 'testevidence' {'REQ004'} 'testexecution' {'REQ005_TEST'} }
    [Environment]::SetEnvironmentVariable($prefix + '_DB_URL', $url, 'Process')
    [Environment]::SetEnvironmentVariable($prefix + '_DB_USER', 'req007_synthetic', 'Process')
    [Environment]::SetEnvironmentVariable($prefix + '_DB_PASSWORD', $env:POSTGRES_PASSWORD, 'Process')
    if ($Component -eq 'testmanagement') {
        $env:REQ003_DB_URL=$url; $env:REQ003_DB_USER='req007_synthetic'; $env:REQ003_DB_PASSWORD=$env:POSTGRES_PASSWORD
    }
    if ($Component -eq 'testevidence') { $env:REQ004_DISPOSABLE_DB='true' }
    Push-Location $path
    try {
        & mvn -o -B -ntp '-Dreq005.build.directory=.tmp/req007/build' "-Dstart-class=com.axity.$Component.api.req006.Req006Application" clean verify
        if ($LASTEXITCODE -ne 0) { throw 'REQ007_MAVEN_VERIFY_FAILED' }
    } finally { Pop-Location }
} finally {
    # Only these generated, owned resources; no retained REQ005 volumes or shared services.
    if ($created) { docker rm --force $name }
    if ($networkCreated) { docker network rm $network }
    foreach ($key in $environmentKeys) { [Environment]::SetEnvironmentVariable($key,$savedEnvironment[$key],'Process') }
}
