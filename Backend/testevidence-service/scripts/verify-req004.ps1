param([switch]$Postgres)
$ErrorActionPreference = 'Stop'
$component = Split-Path $PSScriptRoot -Parent
Push-Location $component
$name = 'req004-' + [guid]::NewGuid().ToString('N').Substring(0,12)
$network = $name + '-network'
$created = $false
$networkCreated = $false
$summary = [ordered]@{ requirement='REQ-004'; command='mvn -Preq004 clean verify -B -ntp'; build='NOT_RUN'; postgres=[ordered]@{status='NOT_RUN'; version=$null; changesets=@(); checksums=@()}; cleanup=[ordered]@{container='NOT_CREATED'; network='NOT_CREATED'}; tests=$null }
$savedEnvironment = @{}
foreach ($key in 'POSTGRES_PASSWORD','REQ004_DB_URL','REQ004_DB_USER','REQ004_DB_PASSWORD','REQ004_DISPOSABLE_DB') {
    $savedEnvironment[$key] = [Environment]::GetEnvironmentVariable($key,'Process')
}
try {
    if ($Postgres) {
        docker version --format '{{.Server.Version}}'
        if ($LASTEXITCODE -ne 0) { throw 'BLOCKED: Docker Linux unavailable; no host changes attempted.' }
        docker network create --driver bridge --label qa.scope=req004 $network
        if ($LASTEXITCODE -ne 0) { throw 'Temporary isolated network failed.' }
        $networkCreated = $true
        $env:POSTGRES_PASSWORD = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
        docker run --detach --name $name --label qa.scope=req004 --network $network --memory 512m --cpus 1 --publish '127.0.0.1::5432' --env POSTGRES_PASSWORD --env POSTGRES_USER=req004 --env POSTGRES_DB=req004 postgres:18
        if ($LASTEXITCODE -ne 0) { throw 'Temporary PostgreSQL creation failed.' }
        $created = $true
        $ready = $false
        for ($i=0; $i -lt 60; $i++) {
            docker exec $name pg_isready -U req004 -d req004
            if ($LASTEXITCODE -eq 0) { $ready=$true; break }
            Start-Sleep -Seconds 1
        }
        if (-not $ready) { throw 'Temporary PostgreSQL readiness timeout.' }
        $binding = docker port $name 5432/tcp
        if ($LASTEXITCODE -ne 0 -or -not $binding) { throw 'BLOCKED: Docker did not publish the requested loopback port.' }
        if ($binding -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'Unexpected non-loopback binding.' }
        $env:REQ004_DB_URL = 'jdbc:postgresql://127.0.0.1:' + $Matches[1] + '/req004'
        $env:REQ004_DB_USER = 'req004'
        $env:REQ004_DB_PASSWORD = $env:POSTGRES_PASSWORD
        $env:REQ004_DISPOSABLE_DB = 'true'
        $summary.postgres.version = docker exec $name psql -U req004 -d req004 -Atc 'SHOW server_version'
        if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL version check failed.' }
        $summary.postgres.status = 'READY'
    }
    & mvn -Preq004 clean verify -B -ntp
    $buildExit = $LASTEXITCODE
    $summary.build = if ($buildExit -eq 0) { 'PASS' } else { 'FAIL' }
    if ($Postgres) {
        $summary.postgres.changesets = @(docker exec $name psql -U req004 -d req004 -Atc 'SELECT id FROM public.databasechangelog ORDER BY id')
        if ($LASTEXITCODE -ne 0) { $summary.postgres.status='FAIL' }
        $summary.postgres.checksums = @(docker exec $name psql -U req004 -d req004 -Atc "SELECT id || ':' || md5sum FROM public.databasechangelog ORDER BY id")
        if ($LASTEXITCODE -ne 0) { $summary.postgres.status='FAIL' }
        $report = Join-Path $component 'axity.testevidence-api/target/surefire-reports/TEST-com.axity.testevidence.api.v1.EvidencePostgresTest.xml'
        if (Test-Path $report) {
            [xml]$pgReport = Get-Content $report
            $suite = $pgReport.testsuite
            $summary.postgres.status = if ([int]$suite.tests -gt 0 -and [int]$suite.failures -eq 0 -and [int]$suite.errors -eq 0 -and [int]$suite.skipped -eq 0) { 'PASS' } else { 'FAIL' }
        }
    }
    if ($buildExit -ne 0) { throw 'Maven verification failed.' }
} finally {
    if ($created) { docker rm --force --volumes $name; $summary.cleanup.container=if ($LASTEXITCODE -eq 0) {'REMOVED_WITH_VOLUMES'} else {'FAIL'} }
    if ($networkCreated) { docker network rm $network; $summary.cleanup.network=if ($LASTEXITCODE -eq 0) {'REMOVED'} else {'FAIL'} }
    $counts = [ordered]@{detected=0; passed=0; failures=0; errors=0; skipped=0; legacyPassed=0; newPassed=0}
    if ($summary.build -ne 'NOT_RUN') {
        Get-ChildItem $component -Recurse -Filter TEST-*.xml | Where-Object { $_.FullName -match 'surefire-reports' } | ForEach-Object {
            [xml]$report = Get-Content $_.FullName
            $suite=$report.testsuite
            $passed=[int]$suite.tests-[int]$suite.failures-[int]$suite.errors-[int]$suite.skipped
            $counts.detected += [int]$suite.tests; $counts.passed += $passed
            $counts.failures += [int]$suite.failures; $counts.errors += [int]$suite.errors; $counts.skipped += [int]$suite.skipped
            if ($suite.name -match '\.evidence\.|\.api\.v1\.') { $counts.newPassed += $passed } else { $counts.legacyPassed += $passed }
        }
    }
    $summary.tests=$counts
    $captureReport=Join-Path $component 'axity.testevidence-api/target/surefire-reports/TEST-com.axity.testevidence.api.v1.Req001PngCompatibilityTest.xml'
    $captureStatus='NOT_RUN'
    if ($summary.build -ne 'NOT_RUN' -and (Test-Path $captureReport)) {
        [xml]$captureResult=Get-Content $captureReport
        $captureSuite=$captureResult.testsuite
        $captureStatus=if ([int]$captureSuite.tests -gt 0 -and [int]$captureSuite.errors -eq 0 -and [int]$captureSuite.failures -eq 0 -and [int]$captureSuite.skipped -eq 0) {'PASS'} else {'FAIL'}
    }
    $captureFile=Join-Path $component 'axity.testevidence-api/src/test/resources/evidence/req001-greeting.png'
    $summary.req001Capture=[ordered]@{validation=$captureStatus; bytes=(Get-Item $captureFile).Length; sha256=(Get-FileHash $captureFile -Algorithm SHA256).Hash.ToLowerInvariant(); httpPostgres=$summary.postgres.status}
    $summary.finishedAt=[DateTime]::UtcNow.ToString('o')
    $evidenceDirectory=Join-Path $component '.tmp/req004'
    [System.IO.Directory]::CreateDirectory($evidenceDirectory) | Out-Null
    [System.IO.File]::WriteAllText((Join-Path $evidenceDirectory 'summary.json'),($summary | ConvertTo-Json -Depth 8))
    foreach ($key in $savedEnvironment.Keys) { [Environment]::SetEnvironmentVariable($key,$savedEnvironment[$key],'Process') }
    Pop-Location
}
