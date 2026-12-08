[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidatePattern('^[a-z0-9][a-z0-9_-]{0,62}$')][string]$Project,
    [Parameter(Mandatory=$true)][string]$ComposeFile,
    [Parameter(Mandatory=$true)][hashtable]$Credentials,
    [string]$AdditionalComposeFile,
    [switch]$HostRelay
)
$ErrorActionPreference = 'Stop'
$stage = 'input'
$payload = $null
try {
    $values = @()
    foreach ($key in @('Admin','Management','Evidence','Execution')) {
        if ($Credentials[$key] -isnot [string] -or $Credentials[$key] -cnotmatch '^[a-f0-9]{64}$') { throw 'Invalid credential format' }
        $values += $Credentials[$key]
    }
    if (@($values | Select-Object -Unique).Count -ne 4 -or $Credentials.Count -ne 4) { throw 'Distinct credentials required' }
    $file = (Resolve-Path -LiteralPath $ComposeFile).Path
    $expectedFiles = $file
    if ($AdditionalComposeFile) {
        $extra = (Resolve-Path -LiteralPath $AdditionalComposeFile).Path
        if ($extra -cne (Join-Path $PSScriptRoot 'compose.req007.test.yaml') -or $file -cne (Join-Path $PSScriptRoot 'compose.req007.yaml') -or $Project -notmatch '^req007-test') { throw 'Unapproved overlay' }
        $expectedFiles = $file + ',' + $extra
    }
    if ($HostRelay) {
        if ($file -cne (Join-Path $PSScriptRoot 'compose.req007.yaml') -or $Project -notmatch '^req007') { throw 'Unapproved relay overlay' }
        $expectedFiles += ',' + (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'compose.req007.host-relay.yaml')).Path
    }
    $stage = 'ownership'
    $ids = @(& docker compose -p $Project -f $file ps -q postgres 2>$null)
    if ($LASTEXITCODE -ne 0 -or $ids.Count -ne 1 -or -not $ids[0]) { throw 'Missing owned PostgreSQL' }
    $raw = & docker inspect $ids[0] 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect PostgreSQL' }
    $pg = @($raw | ConvertFrom-Json)[0]
    $labels = $pg.Config.Labels
    $stage = 'postgres-identity'
    if ($labels.'com.docker.compose.project' -cne $Project -or $labels.'com.docker.compose.service' -ne 'postgres' -or
        $labels.'com.docker.compose.project.config_files' -cne $expectedFiles -or
        $pg.Config.User -ne '999:999' -or $pg.Config.Image -ne 'postgres:18' -or
        -not $pg.State.Running -or $pg.HostConfig.Privileged -or ($null -ne $pg.HostConfig.PortBindings -and @($pg.HostConfig.PortBindings.PSObject.Properties).Count -gt 0)) { throw 'Unsafe PostgreSQL identity' }
    $network = $Project + '_bootstrap-db'
    $stage = 'network-identity'
    if (-not $pg.NetworkSettings.Networks.PSObject.Properties[$network]) { throw 'Missing dedicated network' }
    $rawNetwork = & docker network inspect $network 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect network' }
    $net = @($rawNetwork | ConvertFrom-Json)[0]
    if (-not $net.Internal -or $net.Labels.'com.docker.compose.project' -cne $Project -or
        $net.Labels.'com.docker.compose.network' -ne 'bootstrap-db' -or
        @($net.Containers.PSObject.Properties).Count -ne 1 -or -not $net.Containers.PSObject.Properties[$pg.Id]) { throw 'Unexpected network peer' }
    $stage = 'readiness'
    & docker exec $pg.Id pg_isready -q -U req005_admin -d postgres 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL not ready' }
    $stage = 'build'
    $image = 'req005-bootstrap-liquibase:5.0.2-pg42.7.8'
    # Windows PowerShell represents native stderr progress as ErrorRecord even on exit 0.
    $ErrorActionPreference = 'Continue'
    $buildOutput = & docker build --quiet --tag $image (Join-Path $PSScriptRoot 'req005-bootstrap') 2>&1
    $ErrorActionPreference = 'Stop'
    if ($LASTEXITCODE -ne 0) { throw 'Helper build failed' }
    $stage = 'liquibase'
    $payload = [string]::Join("`n", $values) + "`n"
    $ErrorActionPreference = 'Continue'
    $result = $payload | & docker run --rm -i --network $network --read-only --user 1001:1001 `
        --cap-drop ALL --security-opt no-new-privileges:true --log-driver none `
        --memory 512m --cpus 1 --pids-limit 128 `
        --tmpfs /run/bootstrap:rw,nosuid,nodev,noexec,size=16777216,uid=1001,gid=1001,mode=0700 `
        --tmpfs /tmp:rw,nosuid,nodev,size=67108864,uid=1001,gid=1001,mode=0700 $image 2>&1
    $ErrorActionPreference = 'Stop'
    if ($LASTEXITCODE -ne 0 -or ($result -join "`n") -ne 'PASS: bootstrap validate/update-sql/update/repeat') { throw 'Helper failed' }
    Write-Output 'PASS: REQ005 PostgreSQL bootstrap (validate, preview, apply, repeat)'
} catch {
    # Never emit exception details, Docker output, credential values or SQL.
    throw [InvalidOperationException]::new("BLOCKED: REQ005 bootstrap stage=$stage")
} finally {
    $payload = $null; $values = $null; $result = $null; $buildOutput = $null
}
