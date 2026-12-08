[CmdletBinding()]
param([Parameter(Mandatory=$true)][Guid]$RunId, [ValidatePattern('^req005(?:-[a-z0-9-]{1,48})?$')][string]$Project = 'req005')
$ErrorActionPreference = 'Stop'
$dc = @('compose','-p',$Project,'-f',(Join-Path $PSScriptRoot 'compose.req005.yaml'))
function Owned($role) {
    $id = & docker @dc ps -q $role
    if ($LASTEXITCODE -ne 0 -or -not $id) { throw "Missing role $role" }
    $c = (& docker inspect $id | ConvertFrom-Json)[0]
    if ($c.Config.Labels.'com.docker.compose.project' -ne $Project -or $c.Config.Labels.'com.docker.compose.service' -ne $role -or $c.Config.Labels.'com.docker.compose.project.config_files' -notlike '*compose.req005.yaml*') { throw 'Resource ownership mismatch' }
    return $c
}
try {
    $topology = @{
        postgres=@('management-db','evidence-db','execution-db','bootstrap-db'); kafka=@('kafka-private')
        management=@('management-db','management-api'); evidence=@('evidence-db','evidence-api','node-evidence')
        execution=@('execution-db','kafka-private','management-api','execution-control','evidence-api','public-api')
        aiagent=@('execution-control','node-evidence','browser-private'); 'playwright-mcp'=@('browser-private')
        'test-fixture'=@('browser-private'); driver=@('public-api','management-api','evidence-api')
    }
    $ids = @(& docker @dc ps -q)
    if ($LASTEXITCODE -ne 0 -or $ids.Count -ne $topology.Count) { throw 'Unexpected role count' }
    foreach ($role in $topology.Keys) {
        $c = Owned $role; $h = $c.HostConfig
        $user = '1000:1000'
        if ($role -eq 'postgres') { $user = '999:999' }
        if (@('management','evidence','execution') -contains $role) { $user = '10001:10001' }
        if ($c.Config.User -ne $user -or $h.Privileged -or -not $h.ReadonlyRootfs -or $h.NetworkMode -eq 'host' -or $h.PidMode -or $h.IpcMode -eq 'host') { throw "Unsafe runtime $role" }
        if (@($h.CapDrop) -notcontains 'ALL' -or $h.CapAdd -or @($h.SecurityOpt) -notcontains 'no-new-privileges:true') { throw 'Capabilities violation' }
        if ($h.Memory -le 0 -or $h.NanoCpus -le 0 -or $h.PidsLimit -le 0) { throw 'Missing resource limits' }
        if ($h.PortBindings -and @($h.PortBindings.PSObject.Properties).Count) { throw 'Published ports denied' }
        foreach ($mount in $c.Mounts) {
            if ($mount.Type -eq 'tmpfs') { continue }
            $expectedVolume = if ($role -eq 'postgres') { "${Project}_postgres-data" } elseif ($role -eq 'evidence') { "${Project}_evidence-data" } else { '' }
            if ($mount.Type -ne 'volume' -or $mount.Name -ne $expectedVolume) { throw "Unexpected persistent mount for role=$role destination=$($mount.Destination) type=$($mount.Type)" }
        }
        $networks = @($c.NetworkSettings.Networks.PSObject.Properties)
        if ($networks.Count -ne $topology[$role].Count) { throw 'Network count mismatch' }
        foreach ($n in $networks) {
            $net = (& docker network inspect $n.Value.NetworkID | ConvertFrom-Json)[0]
            if ($net.Labels.'com.docker.compose.project' -ne $Project -or $topology[$role] -notcontains $net.Labels.'com.docker.compose.network' -or -not $net.Internal -or $net.Driver -ne 'bridge' -or $net.Options.'com.docker.network.bridge.gateway_mode_ipv4' -ne 'isolated' -or @($net.IPAM.Config | Where-Object { $_.Gateway }).Count) { throw 'Network ownership/isolation mismatch' }
            foreach ($member in @($net.Containers.PSObject.Properties)) { if ($ids -notcontains $member.Name) { throw 'Unknown network member' } }
        }
    }
    $ai = Owned 'aiagent'; $mcp = Owned 'playwright-mcp'
    # Reachability denial tested by IP, not just non-resolving DNS. Java/broker/DB canaries are real.
    foreach ($entry in @(@('execution',9092),@('evidence',9091),@('management',9090),@('postgres',5432),@('kafka',9092))) {
        $remote = Owned $entry[0]
        foreach ($n in @($remote.NetworkSettings.Networks.PSObject.Properties)) {
            & docker exec $mcp.Id node -e "const s=require('net').connect({host:process.argv[1],port:Number(process.argv[2])});s.setTimeout(1000);s.on('connect',()=>{s.destroy();process.exit(2)});s.on('timeout',()=>{s.destroy();process.exit(0)});s.on('error',()=>process.exit(0));" $n.Value.IPAddress $entry[1]
            if ($LASTEXITCODE -ne 0) { throw 'Browser reached a forbidden service network' }
        }
    }
    foreach ($role in @('management','postgres','kafka')) {
        $remote = Owned $role
        $port = if ($role -eq 'management') { 9090 } elseif ($role -eq 'postgres') { 5432 } else { 9092 }
        foreach ($n in @($remote.NetworkSettings.Networks.PSObject.Properties)) {
            & docker exec $ai.Id node -e "const s=require('net').connect({host:process.argv[1],port:Number(process.argv[2])});s.setTimeout(1000);s.on('connect',()=>{s.destroy();process.exit(2)});s.on('timeout',()=>{s.destroy();process.exit(0)});s.on('error',()=>process.exit(0));" $n.Value.IPAddress $port
            if ($LASTEXITCODE -ne 0) { throw 'Node reached forbidden Management/DB/Kafka network' }
        }
    }
    foreach ($role in @('aiagent','playwright-mcp','test-fixture','driver')) {
        $c = Owned $role
        & docker exec $c.Id node -e "const f=require('fs');if(f.readFileSync('/proc/net/route','utf8').trim().split('\n').slice(1).some(s=>s.trim().split(/\s+/)[1]==='00000000'))process.exit(2);"
        if ($LASTEXITCODE -ne 0) { throw 'Unexpected default route' }
    }
    $controlIp = $ai.NetworkSettings.Networks.PSObject.Properties["${Project}_execution-control"].Value.IPAddress
    foreach ($n in @($ai.NetworkSettings.Networks.PSObject.Properties)) {
        & docker exec $mcp.Id node -e "const s=require('net').connect({host:process.argv[1],port:3000});s.setTimeout(1000);s.on('connect',()=>{s.destroy();process.exit(2)});s.on('timeout',()=>{s.destroy();process.exit(0)});s.on('error',()=>process.exit(0));" $n.Value.IPAddress
        if ($LASTEXITCODE -ne 0) { throw 'Browser reached Node control API' }
    }
    $health = (& docker exec $ai.Id node -e "fetch('http://'+process.argv[1]+':3000/internal/v1/health',{signal:AbortSignal.timeout(3000)}).then(async r=>{if(r.status!==200)process.exit(2);console.log(JSON.stringify(await r.json()))}).catch(()=>process.exit(2));" $controlIp) | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0 -or $health.mode -ne 'MOCK' -or -not $health.instanceId) { throw 'Node health unavailable' }
    $issued = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $attestation = @{profile='req005';status='PASS';runId=$RunId.ToString();clientHostname=$ai.Config.Hostname;instanceId=$health.instanceId;issuedAt=$issued;expiresAt=($issued+3600000);browserPrivate=$true;rolesVerified=$true}
    $attestation | ConvertTo-Json -Compress | & docker exec -i --user 0:0 $ai.Id node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const f=require('fs'),p='/run/req005/isolation.json';if(f.existsSync(p))f.chmodSync(p,384);f.writeFileSync(p,s,{mode:292});f.chmodSync(p,292)});"
    if ($LASTEXITCODE -ne 0) { throw 'Attestation write failed' }
    Write-Output 'PASS: owned role topology, runtime limits, forbidden-service canaries and instance-bound attestation'
} catch { Write-Output ('BLOCKED: ' + $_.Exception.Message); exit 2 }
