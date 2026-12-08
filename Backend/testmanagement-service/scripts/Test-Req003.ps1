param([switch]$Focused)
$ErrorActionPreference = 'Stop'
$name = 'req003-' + [guid]::NewGuid().ToString('N').Substring(0, 12)
$image = 'postgres@sha256:64c8b0d31e4ab6ea665e8426ea406a94bf52de3c05b3a4a8bf713704eefa9328'
$env:POSTGRES_PASSWORD = [guid]::NewGuid().ToString('N')
$id = $null
$started = Get-Date
$result = $null
$pgEvidence = @()
$pgResult = $null
Push-Location (Join-Path $PSScriptRoot '..')
try {
  $id = docker run -d --name $name --label scope=req003 --memory=512m -e POSTGRES_PASSWORD -e POSTGRES_USER=req003 -e POSTGRES_DB=req003 -p 127.0.0.1::5432 $image
  if ($LASTEXITCODE -ne 0) { throw 'Cannot create disposable PostgreSQL.' }
  $ready = $false
  for ($i = 0; $i -lt 30; $i++) {
    docker exec $id pg_isready -U req003 -d req003
    if ($LASTEXITCODE -eq 0) { $ready = $true; break }
    Start-Sleep 1
  }
  if (-not $ready) { throw 'Disposable PostgreSQL did not become ready.' }
  $port = ((docker port $id 5432/tcp).Trim() -split ':')[-1]
  if ($LASTEXITCODE -ne 0 -or $port -notmatch '^\d+$') { throw 'Cannot discover disposable PostgreSQL port.' }
  $env:REQ003_TEST_DB_URL = "jdbc:postgresql://127.0.0.1:${port}/req003"
  $env:REQ003_TEST_DB_USER = 'req003'
  $env:REQ003_TEST_DB_PASSWORD = $env:POSTGRES_PASSWORD
  if ($Focused) {
    mvn -B -ntp verify '-Dtest=CaseWorkbookTest,ManagementPostgresTest,LocalManagementGuardTest,ManagementProblemHandlerTest' '-Dsurefire.failIfNoSpecifiedTests=false'
  } else {
    # Explicit discovery also forces execution when Surefire incremental state
    # considers an unchanged module up-to-date against a newly created database.
    mvn -B -ntp verify '-Dtest=*Test' '-Dsurefire.failIfNoSpecifiedTests=false'
  }
  $result = $LASTEXITCODE
  $pgEvidence = @(docker exec $id psql -X -v ON_ERROR_STOP=1 -U req003 -d req003 -c 'select version(); select id,author,md5sum from public.databasechangelog order by orderexecuted;')
  $pgResult = $LASTEXITCODE
  $pgEvidence | ForEach-Object { Write-Output $_ }
  if ($result -ne 0) { throw "Maven verification failed (exit $result)." }
  if ($pgResult -ne 0) { throw "PostgreSQL evidence query failed (exit $pgResult)." }
} finally {
  # Preserve reports without uploaded files, database credentials or container metadata.
  $evidence = Join-Path (Get-Location) '.tmp/req003'
  New-Item -ItemType Directory -Force -Path $evidence | Out-Null
  Get-ChildItem -Directory -Filter 'axity.testmanagement-*' | ForEach-Object {
    $source = Join-Path $_.FullName 'target/surefire-reports'
    if (Test-Path $source) {
      $destination = Join-Path $evidence $_.Name
      New-Item -ItemType Directory -Force -Path $destination | Out-Null
      # Text summaries only: XML reports contain JVM environment properties.
      Copy-Item (Join-Path $source '*.txt') $destination -ErrorAction SilentlyContinue
    }
  }
  $totals = @{ tests = 0; failures = 0; errors = 0; skipped = 0 }
  Get-ChildItem -Recurse -Filter 'TEST-*.xml' | Where-Object { $_.LastWriteTime -ge $started -and $_.FullName -match '[\\/]target[\\/]surefire-reports[\\/]' } | ForEach-Object {
    [xml]$report = Get-Content $_.FullName
    foreach ($key in @('tests', 'failures', 'errors', 'skipped')) { $totals[$key] += [int]$report.testsuite.GetAttribute($key) }
  }
  $cleanupExit = $null
  if ($id) {
    docker rm -f -v $id
    $cleanupExit = $LASTEXITCODE
    if ($cleanupExit -ne 0) { Write-Warning "Disposable PostgreSQL cleanup failed (exit $cleanupExit); remove only this run's container." }
  }
  $summary = [ordered]@{
    completedAt = (Get-Date).ToUniversalTime().ToString('o')
    focused = [bool]$Focused
    mavenExit = $result
    totals = $totals
    postgresQueryExit = $pgResult
    postgresEvidence = $pgEvidence
    cleanupExit = $cleanupExit
  }
  [System.IO.File]::WriteAllText((Join-Path $evidence 'summary.json'), ($summary | ConvertTo-Json -Depth 5))
  Remove-Item Env:POSTGRES_PASSWORD,Env:REQ003_TEST_DB_PASSWORD,Env:REQ003_TEST_DB_USER,Env:REQ003_TEST_DB_URL -ErrorAction SilentlyContinue
  Pop-Location
}
