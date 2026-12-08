[CmdletBinding()]
param([Parameter(Mandatory=$true)][ValidatePattern('^req007(?:-[a-z0-9-]{1,40})?$')][string]$Project,
    [Parameter(Mandatory=$true)][Guid]$RunId,[switch]$TestProfile,[switch]$HostRelay)
$ErrorActionPreference='Stop'
$dc=@('compose','-p',$Project,'-f',(Join-Path $PSScriptRoot 'compose.req007.yaml'))
if($TestProfile){$dc+=@('-f',(Join-Path $PSScriptRoot 'compose.req007.test.yaml'))}
if($HostRelay){$dc+=@('-f',(Join-Path $PSScriptRoot 'compose.req007.host-relay.yaml'))}
function Owned($role){
    $id=& docker @dc ps -q $role
    if($LASTEXITCODE -ne 0 -or -not $id){throw 'MISSING_RUNNING_ROLE'}
    $c=@((& docker inspect $id|ConvertFrom-Json))[0]
    if($LASTEXITCODE -ne 0 -or $c.Config.Labels.'qa.hub.scope' -ne 'req007' -or $c.Config.Labels.'com.docker.compose.project' -cne $Project -or $c.Config.Labels.'com.docker.compose.service' -ne $role){throw 'OWNERSHIP'}
    return $c
}
function Denied($source,$hostIp,$port){
    & docker exec $source node -e "const s=require('net').connect({host:process.argv[1],port:Number(process.argv[2])});s.setTimeout(700);s.on('connect',()=>{s.destroy();process.exit(2)});s.on('timeout',()=>{s.destroy();process.exit(0)});s.on('error',()=>process.exit(0));" $hostIp $port
    if($LASTEXITCODE -ne 0){throw 'FORBIDDEN_REACHABILITY'}
}
try{
    $topology=@{
        postgres=@('management-db','evidence-db','execution-db','bootstrap-db');kafka=@('kafka-private')
        management=@('management-db','management-api','identity-client');evidence=@('evidence-db','evidence-api','upload-backend','identity-client')
        execution=@('execution-db','kafka-private','management-api','execution-control','evidence-api','public-api','identity-client')
        aiagent=@('execution-control','node-upload','browser-private','identity-client');'evidence-upload'=@('node-upload','upload-backend')
        'egress-proxy'=@('identity-client',$(if($TestProfile){'test-identity'}else{'identity-out'}))
        portal=@('management-api','public-api','evidence-api','portal-edge-nat');'playwright-mcp'=@('browser-private');'test-fixture'=@('browser-private')
        driver=@('public-api','management-api','evidence-api','identity-client')
    }
    if($TestProfile){$topology['test-issuer']=@('test-identity','identity-client')}
    $ids=@(& docker @dc ps -q)
    if($LASTEXITCODE -ne 0 -or $ids.Count -ne $topology.Count){throw 'UNEXPECTED_RUNNING_ROLES'}
    $objects=@{}
    foreach($role in $topology.Keys){
        $c=Owned $role;$objects[$role]=$c;$h=$c.HostConfig
        $user=if($role -eq 'postgres'){'999:999'}elseif(@('management','evidence','execution') -contains $role){'10001:10001'}elseif($role -eq 'portal'){'101:101'}else{'1000:1000'}
        if($c.Config.User -ne $user -or $h.Privileged -or -not $h.ReadonlyRootfs -or $h.NetworkMode -eq 'host' -or $h.PidMode -or $h.IpcMode -eq 'host' -or @($h.CapDrop) -notcontains 'ALL' -or $h.CapAdd -or @($h.SecurityOpt) -notcontains 'no-new-privileges:true' -or $h.Memory -le 0 -or $h.NanoCpus -le 0 -or $h.PidsLimit -le 0){throw 'UNSAFE_RUNTIME'}
        $ports=@();if($null -ne $h.PortBindings){$ports=@($h.PortBindings.PSObject.Properties)}
        if($role -eq 'portal'){
            if($HostRelay){if($ports.Count){throw 'HOST_RELAY_MUST_NOT_PUBLISH_DOCKER_PORT'}}
            elseif($ports.Count -ne 1 -or $ports[0].Name -ne '8080/tcp' -or @($ports[0].Value).Count -ne 1 -or $ports[0].Value[0].HostIp -ne '127.0.0.1' -or $ports[0].Value[0].HostPort -ne '8080'){throw 'PORTAL_BIND'}
        }elseif($ports.Count){throw 'UNEXPECTED_PORT_BIND'}
        foreach($m in $c.Mounts){
            if($m.Type -eq 'tmpfs'){continue}
            $v=if($role -eq 'postgres'){@('postgres-data','/var/lib/postgresql')}elseif($role -eq 'evidence'){@('evidence-data','/evidence')}elseif($role -eq 'kafka'){@('kafka-data','/var/lib/kafka/data')}else{@('','')}
            if($m.Type -ne 'volume' -or $m.Name -cne ($Project+'_'+$v[0]) -or $m.Destination -cne $v[1]){throw 'UNAUTHORIZED_MOUNT'}
            $vol=@((& docker volume inspect $m.Name|ConvertFrom-Json))[0]
            if($vol.Labels.'qa.hub.scope' -ne 'req007' -or $vol.Labels.'com.docker.compose.project' -cne $Project){throw 'VOLUME_LABELS'}
        }
        $nets=@($c.NetworkSettings.Networks.PSObject.Properties)
        if($nets.Count -ne $topology[$role].Count){throw 'NETWORK_COUNT'}
        foreach($n in $nets){
            $net=@((& docker network inspect $n.Value.NetworkID|ConvertFrom-Json))[0]
            $logical=$net.Labels.'com.docker.compose.network'
            if($net.Labels.'com.docker.compose.project' -cne $Project -or $topology[$role] -notcontains $logical -or $net.Driver -ne 'bridge'){throw 'NETWORK_OWNERSHIP'}
            if($logical -eq 'portal-edge-nat') { if(-not $net.Internal -or $net.Options.'com.docker.network.bridge.gateway_mode_ipv4' -ne 'nat' -or @($net.Containers.PSObject.Properties).Count -ne 1){throw 'PORTAL_HOST_BOUNDARY'} }
            elseif($logical -ne 'identity-out' -and (-not $net.Internal -or $net.Options.'com.docker.network.bridge.gateway_mode_ipv4' -ne 'isolated' -or @($net.IPAM.Config|Where-Object{$_.Gateway}).Count)){throw 'NETWORK_NOT_ISOLATED'}
            foreach($peer in @($net.Containers.PSObject.Properties)){if($ids -notcontains $peer.Name){throw 'UNOWNED_NETWORK_PEER'}}
        }
    }
    $mcp=$objects['playwright-mcp'];$ai=$objects['aiagent']
    foreach($pair in @(@('management',9090),@('evidence',9091),@('execution',9092),@('postgres',5432),@('kafka',9092),@('portal',8080),@('egress-proxy',3128),@('evidence-upload',8443),@('aiagent',3000))){
        foreach($n in @($objects[$pair[0]].NetworkSettings.Networks.PSObject.Properties)){Denied $mcp.Id $n.Value.IPAddress $pair[1]}
    }
    if($TestProfile){foreach($n in @($objects['test-issuer'].NetworkSettings.Networks.PSObject.Properties)){Denied $mcp.Id $n.Value.IPAddress 8443}}
    foreach($role in @('aiagent','playwright-mcp','test-fixture','driver')){
        & docker exec $objects[$role].Id node -e "const f=require('fs');if(f.readFileSync('/proc/net/route','utf8').trim().split('\n').slice(1).some(s=>s.trim().split(/\s+/)[1]==='00000000'))process.exit(2);"
        if($LASTEXITCODE -ne 0){throw 'APP_DEFAULT_ROUTE'}
    }
    foreach($ip in @('1.1.1.1','169.254.169.254')){Denied $mcp.Id $ip 443;Denied $ai.Id $ip 443}
    $control=$ai.NetworkSettings.Networks.PSObject.Properties[($Project+'_execution-control')].Value.IPAddress
    $healthRaw=& docker exec $ai.Id node -e "fetch('http://'+process.argv[1]+':3000/internal/v1/health',{signal:AbortSignal.timeout(3000)}).then(async r=>{if(r.status!==200)process.exit(2);console.log(JSON.stringify(await r.json()))}).catch(()=>process.exit(2));" $control
    if($LASTEXITCODE -ne 0){throw 'NODE_HEALTH'};$health=$healthRaw|ConvertFrom-Json
    if($health.mode -ne 'MOCK' -or -not $health.instanceId){throw 'NODE_INSTANCE'}
    $issued=[DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $a=@{profile='req007';status='PASS';runId=$RunId.ToString();clientHostname=$ai.Config.Hostname;instanceId=$health.instanceId;issuedAt=$issued;expiresAt=$issued+3600000;browserPrivate=$true;rolesVerified=$true}
    $a|ConvertTo-Json -Compress|& docker exec -i --user 0:1000 $ai.Id node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const f=require('fs'),p='/run/req005/isolation.json';if(f.existsSync(p))f.chmodSync(p,384);f.writeFileSync(p,s,{mode:292});f.chmodSync(p,292)});"
    if($LASTEXITCODE -ne 0){throw 'ATTESTATION_WRITE'}
    Write-Output 'PASS: REQ007 ownership, scoped mounts, runtime limits, isolated topology, forbidden reachability; renewed instance-bound one-hour attestation'
}catch{
    $code=$_.Exception.Message;if($code -notmatch '^[A-Z0-9_]+$'){$code='SAFE_DIAGNOSTIC_ONLY'}
    Write-Output "BLOCKED/FAIL: REQ007 isolation verifier code=$code line=$($_.InvocationInfo.ScriptLineNumber); no attestation granted";exit 2
}
