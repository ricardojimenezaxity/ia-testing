# REQ001 owned project only. Build/up are explicit prerequisites; this script always copies before down.
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$compose = Join-Path $PSScriptRoot 'compose.req001.yaml'
$directory = Join-Path $root ('.tmp/req001/integration-' + [guid]::NewGuid().ToString())
New-Item -ItemType Directory -Path $directory -Force | Out-Null
$summary = [ordered]@{ status = 'FAIL'; runs = @(); resourcesReleased = $false; blocker = '' }
try {
    & powershell -NoProfile -File (Join-Path $PSScriptRoot 'verify.req001.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Isolation not confirmed; browser execution blocked' }
    foreach ($mode in @('positive', 'mismatch')) {
        # Root-owned at runtime, but only this Docker-capable host orchestrator may refresh it.
        # Recheck all IDs/topology immediately before each browser run.
        if ($mode -eq 'mismatch') {
            & powershell -NoProfile -File (Join-Path $PSScriptRoot 'verify.req001.ps1')
            if ($LASTEXITCODE -ne 0) { throw 'Isolation recheck failed' }
        }
        $arguments = @('compose', '-p', 'req001', '-f', $compose, 'exec', '-T', 'mcp-validation-client', 'node', '.tmp/req001/build/src/services/mcp-validation/runner.js')
        if ($mode -eq 'mismatch') { $arguments += '--mismatch' }
        $output = & docker @arguments
        $code = $LASTEXITCODE
        $output | Set-Content -Encoding UTF8 (Join-Path $directory ($mode + '.txt'))
        $expected = 0
        if ($mode -eq 'mismatch') { $expected = 1 }
        $summary.runs += [ordered]@{ mode = $mode; exitCode = $code; expected = $expected }
        # Poll only our own process namespace; cleanup must remove Chromium, crashpad and zombies.
        $released = $false
        for ($i = 0; $i -lt 20; $i++) {
            $top = & docker top req001-playwright-mcp-1 -eo pid,comm
            if ($LASTEXITCODE -ne 0) { throw 'Residual resource inspection failed' }
            if (-not ($top -match 'chrome|chromium|crashpad|defunct')) { $released = $true; break }
            Start-Sleep -Milliseconds 250
        }
        $top | Set-Content -Encoding UTF8 (Join-Path $directory ($mode + '-processes.txt'))
        if (-not $released) { throw 'Browser processes remain after DELETE/404 cleanup' }
        if ($code -ne $expected) { throw ('Unexpected scenario exit: ' + $mode + ' = ' + $code) }
    }
    $summary.resourcesReleased = $true
    $summary.scope = 'Synthetic fixture only; controlled egress denial plus no gateway/default route, no public or corporate probes'
    $summary.status = 'PASS'
} catch { $summary.blocker = $_.Exception.Message }
finally {
    $client = & docker compose -p req001 -f $compose ps -q mcp-validation-client
    if ($client) {
        # Docker cp can omit tmpfs contents. Export bounded, fixed-layout evidence via exec instead.
        $bundle = & docker exec $client node -e "const f=require('fs'),p='.tmp/req001/evidence',out=[];for(const id of f.readdirSync(p)){if(!/^[a-f0-9-]{36}$/.test(id))throw Error('id');for(const name of ['report.json','greeting.png']){const file=p+'/'+id+'/'+name;if(f.existsSync(file)){const b=f.readFileSync(file);if(b.length>3000000)throw Error('size');out.push({id,name,data:b.toString('base64')});}}}console.log(JSON.stringify(out));"
        if ($LASTEXITCODE -ne 0) { $summary.status = 'FAIL'; $summary.blocker += '; evidence export failed' }
        else {
            foreach ($file in ($bundle | ConvertFrom-Json)) {
                $target = Join-Path $directory $file.id
                New-Item -ItemType Directory -Path $target -Force | Out-Null
                [IO.File]::WriteAllBytes((Join-Path $target $file.name), [Convert]::FromBase64String($file.data))
            }
        }
    }
    & docker compose -p req001 -f $compose logs --no-color | Set-Content -Encoding UTF8 (Join-Path $directory 'containers.log')
    $summary | ConvertTo-Json -Depth 8 | Set-Content -Encoding UTF8 (Join-Path $directory 'summary.json')
    Get-ChildItem $directory -Recurse -File | Get-FileHash -Algorithm SHA256 | Select-Object Path,Hash | ConvertTo-Json -Depth 5 | Set-Content -Encoding UTF8 (Join-Path $directory 'hashes.json')
    & docker compose -p req001 -f $compose down
    Write-Output ('Evidence: ' + $directory)
    Write-Output ($summary | ConvertTo-Json -Depth 8)
}
if ($summary.status -eq 'PASS') { exit 0 }
exit 2
