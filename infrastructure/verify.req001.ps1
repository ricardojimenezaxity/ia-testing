# REQ001 only. Does not start a browser or trust Compose as proof of effective isolation.
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$directory = Join-Path $root ('.tmp/req001/preflight-' + [guid]::NewGuid().ToString())
New-Item -ItemType Directory -Path $directory -Force | Out-Null
$report = [ordered]@{ status = 'BLOCKED'; browserStarted = $false; checks = @(); blocker = '' }
$canary = 'req001-canary-' + [guid]::NewGuid().ToString('N').Substring(0,8)
$outside = $canary + '-network'
$canaryCreated = $false
$networkCreated = $false
try {
    $raw = & docker info --format '{{json .}}' 2>&1
    if ($LASTEXITCODE -ne 0) { throw 'Local Docker daemon inaccessible; Linux isolation cannot be inspected.' }
    $info = ($raw -join "`n") | ConvertFrom-Json
    if ($info.OSType -ne 'linux') { throw 'A Linux Docker daemon is required.' }
    $report.checks += 'Linux daemon confirmed'
    $ids = & docker compose -p req001 -f (Join-Path $PSScriptRoot 'compose.req001.yaml') ps -q
    if ($LASTEXITCODE -ne 0 -or @($ids).Count -ne 3) { throw 'Exactly three running REQ001 containers required for inspection (no browser calls).' }
    foreach ($id in $ids) {
        $rawContainer = & docker inspect $id
        if ($LASTEXITCODE -ne 0) { throw 'Container inspect failed.' }
        $c = ($rawContainer | ConvertFrom-Json)[0]
        $h = $c.HostConfig
        if ($c.Config.Labels.'com.docker.compose.project' -ne 'req001' -or $c.Config.User -ne '1000:1000') { throw 'Ownership or non-root user check failed.' }
        if ($h.Privileged -or -not $h.ReadonlyRootfs -or $h.NetworkMode -eq 'host' -or $h.PidMode -or $h.IpcMode -eq 'host') { throw 'Namespace or privilege check failed.' }
        if (@($h.CapDrop) -notcontains 'ALL' -or $h.CapAdd -or @($h.SecurityOpt) -notcontains 'no-new-privileges:true') { throw 'Capability check failed.' }
        if ($h.Memory -le 0 -or $h.NanoCpus -le 0 -or $h.PidsLimit -le 0) { throw 'Resource limits absent.' }
        if ($h.PortBindings -and @($h.PortBindings.PSObject.Properties).Count) { throw 'Host port publication denied.' }
        foreach ($mount in $c.Mounts) { if ($mount.Type -ne 'tmpfs') { throw 'Only tmpfs mounts allowed in this fixture profile.' } }
        $networks = @($c.NetworkSettings.Networks.PSObject.Properties)
        if ($networks.Count -ne 1) { throw 'Exactly one private network required.' }
        $net = (& docker network inspect $networks[0].Name | ConvertFrom-Json)[0]
        if (-not $net.Internal -or $net.Driver -ne 'bridge' -or $net.Options.'com.docker.network.bridge.gateway_mode_ipv4' -ne 'isolated') { throw 'Isolated internal bridge required.' }
        $report.checks += ('Inspected ' + $c.Name)
    }
    $report.containerIds = @($ids)
    $report.networkId = $net.Id
    $mcp = & docker compose -p req001 -f (Join-Path $PSScriptRoot 'compose.req001.yaml') ps -q playwright-mcp
    $client = & docker compose -p req001 -f (Join-Path $PSScriptRoot 'compose.req001.yaml') ps -q mcp-validation-client
    & docker network create --internal --label req001-canary=true $outside | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Canary network creation failed' }; $networkCreated = $true
    & docker run -d --name $canary --label req001-canary=true --network $outside --user 1000:1000 --read-only --cap-drop ALL --security-opt no-new-privileges:true --memory 64m --cpus 0.25 --pids-limit 32 req001-test-fixture node -e "require('net').createServer(s=>s.end('canary')).listen(18080,'0.0.0.0')" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Canary creation failed' }; $canaryCreated = $true
    & docker network connect $net.Id $canary
    if ($LASTEXITCODE -ne 0) { throw 'Canary connection failed' }
    $ci = (& docker inspect $canary | ConvertFrom-Json)[0]
    $insideIp = ($ci.NetworkSettings.Networks.PSObject.Properties | Where-Object { $_.Value.NetworkID -eq $net.Id }).Value.IPAddress
    $outsideIp = $ci.NetworkSettings.Networks.$outside.IPAddress
    $positive = & docker exec $mcp node /app/req001-network-check.cjs $insideIp allowed
    if ($LASTEXITCODE -ne 0) { throw 'Positive controlled canary unreachable' }
    & docker network disconnect $net.Id $canary
    if ($LASTEXITCODE -ne 0) { throw 'Canary disconnect failed' }
    $negative = & docker exec $mcp node /app/req001-network-check.cjs $outsideIp denied
    if ($LASTEXITCODE -ne 0) { throw 'Egress topology or denial failed' }
    $report.checks += ($positive -join "`n")
    $report.checks += ($negative -join "`n")
    # No gateway address and no default route: no host/private/Internet probes are issued.
    if (@($net.IPAM.Config | Where-Object { $_.Gateway }).Count) { throw 'Unexpected bridge gateway' }
    $report.status = 'PASS'
    $report.clientHostname = ((& docker inspect $client | ConvertFrom-Json)[0]).Config.Hostname
    $report.issuedAt = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $report.expiresAt = $report.issuedAt + 600000
    $json = $report | ConvertTo-Json -Depth 12 -Compress
    $json | & docker exec -i --user 0:0 $client node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const f=require('fs'),p='/run/req001/isolation.json';if(f.existsSync(p))f.chmodSync(p,384);f.writeFileSync(p,s,{mode:292});f.chmodSync(p,292);});"
    if ($LASTEXITCODE -ne 0) { throw 'Attestation installation failed' }
} catch { $report.status = 'BLOCKED'; $report.blocker = $_.Exception.Message }
finally {
    if ($canaryCreated) { & docker rm -f $canary | Out-Null }
    if ($networkCreated) { & docker network rm $outside | Out-Null }
    $report | ConvertTo-Json -Depth 8 | Set-Content -Encoding UTF8 (Join-Path $directory 'isolation.json')
    Write-Output ($report | ConvertTo-Json -Depth 8)
    Write-Output ('Evidence: ' + $directory)
}
if ($report.status -eq 'PASS' -and -not $report.blocker) { exit 0 }
exit 2
