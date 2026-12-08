[CmdletBinding()]
param([ValidateSet('mock','real')][string]$Profile = 'mock', [string]$BaseUrl, [string]$ApprovedAddressCsv = '')
$ErrorActionPreference = 'Stop'
$compose = Join-Path $PSScriptRoot 'compose.req002.yaml'
$dc = @('compose','-p','req002','-f',$compose)
if ($Profile -eq 'mock') { $dc += @('--profile','mock') } else { $dc += @('-f',(Join-Path $PSScriptRoot 'compose.req002.real.yaml')) }
function Container($role) {
    $id = & docker @dc ps -q $role
    if ($LASTEXITCODE -ne 0 -or -not $id) { throw "Missing owned role: $role" }
    $c = (& docker inspect $id | ConvertFrom-Json)[0]
    if ($c.Config.Labels.'com.docker.compose.project' -ne 'req002' -or $c.Config.Labels.'com.docker.compose.service' -ne $role -or $c.Config.Labels.'com.docker.compose.project.config_files' -notlike ('*' + 'compose.req002.yaml' + '*')) { throw 'Ownership mismatch' }
    return $c
}
try {
    $roles = @('playwright-mcp','test-fixture','aiagent','egress-proxy')
    if ($Profile -eq 'mock') { $roles += 'mock-litellm'; $BaseUrl = 'https://mock-litellm:8443/v1' }
    $ids = @(& docker @dc ps -q)
    if ($LASTEXITCODE -ne 0 -or $ids.Count -ne $roles.Count) { throw 'Unexpected running role count' }
    foreach ($role in $roles) {
        $c = Container $role; $h = $c.HostConfig
        if ($c.Config.User -ne '1000:1000' -or $h.Privileged -or -not $h.ReadonlyRootfs -or $h.NetworkMode -eq 'host' -or $h.PidMode -or $h.IpcMode -eq 'host') { throw 'Runtime isolation violation' }
        if (@($h.CapDrop) -notcontains 'ALL' -or $h.CapAdd -or @($h.SecurityOpt) -notcontains 'no-new-privileges:true') { throw 'Capabilities violation' }
        if ($h.Memory -le 0 -or $h.NanoCpus -le 0 -or $h.PidsLimit -le 0) { throw 'Missing resource limits' }
        if ($h.PortBindings -and @($h.PortBindings.PSObject.Properties).Count) { throw 'Published port denied' }
        foreach ($m in $c.Mounts) { if ($m.Type -ne 'tmpfs') { throw 'Only tmpfs mounts permitted' } }
        $expected = @('browser-private')
        if ($role -eq 'aiagent') { $expected = @('browser-private','proxy-link') }
        if ($role -eq 'egress-proxy') { $expected = @('proxy-link','proxy-outbound') }
        if ($role -eq 'mock-litellm') { $expected = @('proxy-outbound') }
        $networks = @($c.NetworkSettings.Networks.PSObject.Properties)
        if ($networks.Count -ne $expected.Count) { throw 'Unexpected network count for role' }
        foreach ($n in $networks) {
            $net = (& docker network inspect $n.Value.NetworkID | ConvertFrom-Json)[0]
            if ($net.Labels.'com.docker.compose.project' -ne 'req002' -or $expected -notcontains $net.Labels.'com.docker.compose.network' -or $net.Driver -ne 'bridge') { throw 'Role/network ownership mismatch' }
            $outbound = $Profile -eq 'real' -and $net.Labels.'com.docker.compose.network' -eq 'proxy-outbound'
            if (-not $outbound -and (-not $net.Internal -or $net.Options.'com.docker.network.bridge.gateway_mode_ipv4' -ne 'isolated' -or @($net.IPAM.Config | Where-Object { $_.Gateway }).Count)) { throw 'Network must be internal and gateway-free' }
            if ($outbound -and ($net.Internal -or $net.Options.'com.docker.network.bridge.gateway_mode_ipv4' -ne 'nat')) { throw 'Proxy outbound route invalid' }
        }
        if ($role -ne 'egress-proxy') {
            & docker exec $c.Id node -e "const f=require('fs');const a=f.readFileSync('/proc/net/route','utf8').trim().split('\n').slice(1);if(a.some(s=>s.trim().split(/\s+/)[1]==='00000000'))process.exit(2);const v=f.readFileSync('/proc/net/ipv6_route','utf8').trim().split('\n');if(v.some(s=>/^0{32} 00 /.test(s)&&!s.endsWith('       lo')))process.exit(2);"
            if ($LASTEXITCODE -ne 0) { throw 'Unexpected default route' }
        }
        if ($role -eq 'aiagent') {
            $e = @($c.Config.Env)
            if ($e -notcontains 'NODE_USE_ENV_PROXY=1' -or $e -notcontains 'HTTPS_PROXY=http://egress-proxy:3128' -or $e -notcontains 'NO_PROXY=playwright-mcp,test-fixture' -or $e -contains 'NODE_TLS_REJECT_UNAUTHORIZED=0') { throw 'Proxy or TLS environment mismatch' }
        }
    }
    $ai = Container 'aiagent'; $mcp = Container 'playwright-mcp'; $proxy = Container 'egress-proxy'
    $trustInput = @{profile='real';baseUrl=$BaseUrl;addresses=@($ApprovedAddressCsv -split ',' | Where-Object { $_ })}
    if ($Profile -eq 'mock') {
        $mock = Container 'mock-litellm'
        $trustInput = @{profile='mock';ip=(@($mock.NetworkSettings.Networks.PSObject.Properties)[0]).Value.IPAddress}
    }
    $expectedProxy = ($trustInput | ConvertTo-Json -Compress | & node (Join-Path $PSScriptRoot 'req002-egress.cjs')) | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0) { throw 'Proxy trust list invalid' }
    $actualProxy = (& docker exec $proxy.Id node -e "const f=require('fs'),o={};for(const [k,p] of [['config','/run/req002/squid.conf'],['hosts','/run/req002/hosts']]){const s=f.lstatSync(p);if(s.uid!==0||s.isSymbolicLink()||!s.isFile()||(s.mode&146)||s.size>32000)process.exit(2);o[k]=f.readFileSync(p,'utf8').trim()}console.log(JSON.stringify(o));") | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0 -or $actualProxy.config -ne $expectedProxy.config.Trim() -or $actualProxy.hosts -ne $expectedProxy.hosts.Trim()) { throw 'Proxy configuration differs from exact approved host/port/address ACL' }
    foreach ($n in @($proxy.NetworkSettings.Networks.PSObject.Properties) + @($ai.NetworkSettings.Networks.PSObject.Properties)) {
        $net = (& docker network inspect $n.Value.NetworkID | ConvertFrom-Json)[0]
        foreach ($member in @($net.Containers.PSObject.Properties)) { if ($ids -notcontains $member.Name) { throw 'Unknown container attached to owned isolation network' } }
    }
    # Controlled positive/negative canary: mock TLS host is reachable ONLY through proxy-link + pinned CONNECT.
    if ($Profile -eq 'mock') {
        $mock = Container 'mock-litellm'
        $ip = (@($mock.NetworkSettings.Networks.PSObject.Properties)[0]).Value.IPAddress
        & docker exec $mcp.Id node -e "const n=require('net'),s=n.connect({host:process.argv[1],port:8443});s.setTimeout(1200);s.on('connect',()=>process.exit(2));s.on('timeout',()=>{s.destroy();process.exit(0)});s.on('error',()=>process.exit(0));" $ip
        if ($LASTEXITCODE -ne 0) { throw 'Browser reached forbidden mock/proxy network' }
        & docker exec $ai.Id node -e "const n=require('net'),s=n.connect({host:process.argv[1],port:8443});s.setTimeout(1200);s.on('connect',()=>process.exit(2));s.on('timeout',()=>{s.destroy();process.exit(0)});s.on('error',()=>process.exit(0));" $ip
        if ($LASTEXITCODE -ne 0) { throw 'AI bypassed CONNECT proxy' }
    }
    # HEAD is a TLS/CONNECT transport smoke only: HTTP status (including 401/404/500) is NOT readiness or model compatibility.
    & docker exec $ai.Id node -e "fetch(process.argv[1],{method:'HEAD',signal:AbortSignal.timeout(6000),redirect:'error'}).then(r=>{r.body?.cancel();console.log('TLS route verified; HTTP status not a readiness assertion; no model inference')}).catch(()=>process.exit(2));" ($BaseUrl.TrimEnd('/') + '/health')
    if ($LASTEXITCODE -ne 0) { throw 'Verified TLS route through allowlisted CONNECT unavailable' }
    if ($Profile -eq 'mock') {
        & docker exec -e NODE_EXTRA_CA_CERTS=/run/req002/absent-ca.pem $ai.Id node -e "fetch('https://mock-litellm:8443/health',{signal:AbortSignal.timeout(5000)}).then(()=>process.exit(2)).catch(()=>console.log('Untrusted TLS correctly rejected'));"
        if ($LASTEXITCODE -ne 0) { throw 'TLS certificate verification not effective' }
    }
    & docker exec $ai.Id node -e "const n=require('net'),s=n.connect(3128,'egress-proxy');let b='';s.setTimeout(3000);s.on('connect',()=>s.write('CONNECT denied.invalid:443 HTTP/1.1\r\nHost: denied.invalid:443\r\n\r\n'));s.on('data',c=>{b+=c;if(b.includes('\r\n')){s.destroy();process.exit(/^HTTP\/1\.[01] 403 /.test(b)?0:2)}});s.on('timeout',()=>process.exit(2));s.on('error',()=>process.exit(2));"
    if ($LASTEXITCODE -ne 0) { throw 'CONNECT destination denial failed' }
    $denied = @('CONNECT denied.invalid:443',('CONNECT ' + ([uri]$BaseUrl).Host + ':1'),'CONNECT 127.0.0.1:443','GET http://denied.invalid/')
    foreach ($request in $denied) {
        & docker exec $ai.Id node -e "const n=require('net'),s=n.connect(3128,'egress-proxy');let b='';s.setTimeout(3000);s.on('connect',()=>s.write(process.argv[1]+' HTTP/1.1\r\nHost: denied.invalid\r\n\r\n'));s.on('data',c=>{b+=c;if(b.includes('\r\n')){s.destroy();process.exit(/^HTTP\/1\.[01] 403 /.test(b)?0:2)}});s.on('timeout',()=>process.exit(2));s.on('error',()=>process.exit(2));" $request
        if ($LASTEXITCODE -ne 0) { throw 'Proxy method/port/IP restriction failed' }
    }
    $issued = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
    $attestation = @{status='PASS';profile='req002';clientHostname=$ai.Config.Hostname;issuedAt=$issued;expiresAt=($issued+600000);tlsRouteConfirmed=$true;targetUrl='http://test-fixture:8080/';baseUrl=$BaseUrl;modelMode=$Profile;containerIds=$ids}
    $attestation | ConvertTo-Json -Compress | & docker exec -i --user 0:0 $ai.Id node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const f=require('fs'),p='/run/req002/isolation.json';if(f.existsSync(p))f.chmodSync(p,384);f.writeFileSync(p,s,{mode:292});f.chmodSync(p,292)});"
    if ($LASTEXITCODE -ne 0) { throw 'Attestation installation failed' }
    Write-Output 'PASS: role-specific isolation, controlled denial, verified TLS route and root-owned attestation'
    exit 0
} catch { Write-Output ('BLOCKED: ' + $_.Exception.Message); exit 2 }
