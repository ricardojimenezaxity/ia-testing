[CmdletBinding()]
param(
    [ValidateSet('start','run','stop')][string]$Action = 'run',
    [string]$BootstrapScript,
    [Guid]$RunId = [Guid]::Empty,
    [ValidatePattern('^req005(?:-[a-z0-9-]{1,48})?$')][string]$Project = 'req005'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$dc = @('compose','-p',$Project,'-f',(Join-Path $PSScriptRoot 'compose.req005.yaml'))
function CheckExit($message) { if ($LASTEXITCODE -ne 0) { throw $message } }
function Id($role) {
    $id = & docker @dc ps -q $role; CheckExit 'Cannot resolve role'
    if (-not $id) { throw "Missing role $role" }; return $id
}
function Secret() {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes); return ([BitConverter]::ToString($bytes)).Replace('-','').ToLowerInvariant() }
    finally { $rng.Dispose(); [Array]::Clear($bytes,0,$bytes.Length) }
}
function InstallPassword($role, $password, $uid) {
    # Secret travels through stdin only, never CLI arguments, compose environment or host files.
    $password | & docker exec -i --user 0:0 (Id $role) /bin/sh -c 'umask 077; dd bs=1 count=64 of=/run/req005/password status=none; chmod 0444 /run/req005/password'
    CheckExit 'Cannot install synthetic runtime password'
}
function StopOwnedHelpers() {
    $containers = @(& docker ps -aq --filter "label=com.docker.compose.project=$Project")
    CheckExit 'Cannot inspect owned helpers'
    foreach ($container in $containers) {
        $c = (& docker inspect $container | ConvertFrom-Json)[0]
        if ($c.Config.Labels.'com.docker.compose.project.config_files' -notlike '*compose.req005.yaml*') { throw 'Configuration ownership mismatch' }
    }
    if ($containers.Count) { & docker @dc down; CheckExit 'Owned helper stop failed' }
}
function WaitHttp($role, $url) {
    $driver = Id 'driver'
    for ($i=0; $i -lt 90; $i++) {
        $roleId = & docker @dc ps -a -q $role
        CheckExit 'Cannot inspect readiness role'
        if (-not $roleId) { throw "Missing readiness role: $role" }
        $running = & docker inspect $roleId --format '{{.State.Running}}'
        CheckExit 'Cannot inspect readiness state'
        if ($running -ne 'true') { throw "Service exited before HTTP readiness: $role" }
        & docker exec $driver node -e "fetch(process.argv[1],{redirect:'error',signal:AbortSignal.timeout(1500)}).then(async r=>{await r.body?.cancel();process.exit(r.status===200?0:2)}).catch(()=>process.exit(2));" $url
        if ($LASTEXITCODE -eq 0) { return }; Start-Sleep -Seconds 2
    }
    throw "HTTP readiness unavailable: $role"
}
try {
    if ($Action -eq 'stop') {
        StopOwnedHelpers
        Write-Output 'STOPPED: owned containers/networks removed; PostgreSQL and Evidence named volumes retained. No -v executed.'
        exit 0
    }
    if (-not $BootstrapScript -or -not (Test-Path -LiteralPath $BootstrapScript -PathType Leaf)) {
        throw 'BLOCKED: supply the authorized Liquibase bootstrap wrapper via -BootstrapScript; no ad-hoc SQL fallback exists'
    }
    $bootstrap = (Resolve-Path -LiteralPath $BootstrapScript).Path
    if (-not $bootstrap.StartsWith(($PSScriptRoot + [IO.Path]::DirectorySeparatorChar),[StringComparison]::OrdinalIgnoreCase)) { throw 'Bootstrap must be owned infrastructure configuration' }
    if (@(& docker ps -aq --filter "label=com.docker.compose.project=$Project").Count) { throw 'Owned project already exists; refusing collision' }
    $retainedVolumes = @(& docker volume ls -q --filter "label=com.docker.compose.project=$Project")
    CheckExit 'Cannot inspect retained volumes'
    if ($retainedVolumes.Count) { throw ('Retained volumes exist; refusing credential reset or data replacement: ' + ($retainedVolumes -join ', ')) }
    foreach ($service in @('testmanagement','testevidence','testexecution')) {
        $context = Join-Path $root "Backend/$service-service"
        $dockerfile = Get-Content (Join-Path $context 'Dockerfile.req005') -Raw
        $artifact = [regex]::Match($dockerfile, '(?m)^ARG JAR_FILE=([^\r\n]+)\r?$')
        if (-not $artifact.Success -or $artifact.Groups[1].Value -match '\.\.|^[\\/]') { throw "Invalid owned Dockerfile artifact for $service" }
        $jar = Join-Path $context $artifact.Groups[1].Value.Trim()
        if (-not (Test-Path $jar -PathType Leaf)) { throw "BLOCKED: Java package missing for $service" }
    }
    if ($RunId -eq [Guid]::Empty) { $RunId = [Guid]::NewGuid() }
    & docker @dc config --quiet; CheckExit 'Compose invalid'
    & docker @dc build; CheckExit 'Build failed'
    & docker @dc up -d postgres kafka management evidence execution aiagent playwright-mcp test-fixture driver
    $createdOwnProject = $true
    CheckExit 'Start failed'
    $admin = Secret; $managementPassword = Secret; $evidencePassword = Secret; $executionPassword = Secret
    try {
        # Volume ownership is initialized by a bounded helper with only CHOWN capability.
        # No app runtime receives additional capabilities; no host paths are mounted.
        & docker run --rm --network none --read-only --cap-drop ALL --cap-add CHOWN --security-opt no-new-privileges:true --memory 64m --cpus 0.25 --pids-limit 16 --user 0:0 --mount "type=volume,source=${Project}_postgres-data,target=/owned" --entrypoint /bin/sh postgres:18 -c 'chown 999:999 /owned'
        CheckExit 'Postgres volume ownership failed'
        InstallPassword 'postgres' $admin 999
        & docker exec --user 0:0 (Id 'postgres') touch /run/req005/ready; CheckExit 'Postgres release failed'
        for ($i=0; $i -lt 60; $i++) {
            & docker exec (Id 'postgres') pg_isready -q -U req005_admin -d postgres
            if ($LASTEXITCODE -eq 0) { break }; Start-Sleep -Seconds 2
        }
        CheckExit 'Postgres not ready'
        # Interface to separately authorized Liquibase owner. The wrapper must use XML only,
        # no business DDL, no command-line passwords, no echo or SQL/error logging of secrets.
        $credentials = @{ Admin=$admin; Management=$managementPassword; Evidence=$evidencePassword; Execution=$executionPassword }
        & $bootstrap -Project $Project -ComposeFile (Join-Path $PSScriptRoot 'compose.req005.yaml') -Credentials $credentials
        if (-not $?) { throw 'Liquibase bootstrap failed' }
        $credentials.Clear()
        InstallPassword 'management' $managementPassword 10001
        InstallPassword 'evidence' $evidencePassword 10001
        InstallPassword 'execution' $executionPassword 10001
    } finally { $admin=$null; $managementPassword=$null; $evidencePassword=$null; $executionPassword=$null; $credentials=$null }
    & docker run --rm --network none --read-only --cap-drop ALL --cap-add CHOWN --security-opt no-new-privileges:true --memory 64m --cpus 0.25 --pids-limit 16 --user 0:0 --mount "type=volume,source=${Project}_evidence-data,target=/owned" --entrypoint /bin/sh postgres:18 -c 'chown 10001:10001 /owned'
    CheckExit 'Evidence volume ownership failed'
    foreach ($topic in @('qa.execution.requested.v1','qa.execution.invalid.v1')) {
        for ($i=0; $i -lt 30; $i++) {
            & docker exec (Id 'kafka') /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --create --if-not-exists --topic $topic --partitions 1 --replication-factor 1
            if ($LASTEXITCODE -eq 0) { break }; Start-Sleep -Seconds 2
        }
        CheckExit 'Governed topic provisioning failed'
    }
    foreach ($role in @('management','evidence')) { & docker exec --user 0:0 (Id $role) touch /run/req005/ready; CheckExit 'Cannot release Java service' }
    WaitHttp 'management' 'http://management:9090/api/v1/projects'
    # Management HTTP seed creates project/application/environment/cases; no database writes from driver.
    $seedRaw = & docker exec (Id 'driver') node /opt/req005/driver.cjs seed; CheckExit 'API fixture generation failed'
    $seed = $seedRaw | ConvertFrom-Json
    WaitHttp 'evidence' ('http://evidence:9091/api/v1/projects/' + $seed.projectId + '/executions/' + [Guid]::NewGuid().ToString() + '/evidences')
    $aiInspect = (& docker inspect (Id 'aiagent') | ConvertFrom-Json)[0]
    $bindAddress = $aiInspect.NetworkSettings.Networks.PSObject.Properties["${Project}_execution-control"].Value.IPAddress
    if (-not $bindAddress) { throw 'Missing dedicated Node control interface' }
    $config = @{mode='MOCK';runId=$RunId.ToString();environmentId=$seed.environmentId;targetUrl='http://test-fixture:8080/';mcpEndpoint='http://playwright-mcp:8931/mcp';evidenceUrl='http://evidence:9091/';bindAddress=$bindAddress;port=3000;deadlineMs=120000;registryCapacity=1000}
    $config | ConvertTo-Json -Compress | & docker exec -i --user 0:0 (Id 'aiagent') node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const f=require('fs');f.writeFileSync('/run/req005/config.json',s,{mode:292});f.chmodSync('/run/req005/config.json',292)});"
    CheckExit 'Cannot install Node config'
    Start-Sleep -Seconds 3
    & (Join-Path $PSScriptRoot 'verify.req005.ps1') -RunId $RunId -Project $Project
    if (-not $?) { throw 'Isolation preflight failed' }
    & docker exec --user 0:0 (Id 'execution') touch /run/req005/ready; CheckExit 'Cannot release Execution'
    WaitHttp 'execution' ("http://execution:9092/api/v1/projects/" + $seed.projectId + '/executions')
    $seedRaw | & docker exec -i --user 0:0 (Id 'driver') node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const f=require('fs');f.writeFileSync('/run/req005/seed.json',s,{mode:292});f.chmodSync('/run/req005/seed.json',292)});"
    CheckExit 'Cannot preserve synthetic seed in driver tmpfs'
    if ($Action -eq 'start') { Write-Output ('READY MOCK runId=' + $RunId + '; execute driver run via stdin seed; stop with -Action stop. Attestation expires in one hour.'); exit 0 }
    $summaryRaw = $seedRaw | & docker exec -i (Id 'driver') node /opt/req005/driver.cjs run
    $driverExit = $LASTEXITCODE
    if ($driverExit -eq 0) {
        $seedRaw | & docker exec -i (Id 'driver') node /opt/req005/driver.cjs cancel
        $driverExit = $LASTEXITCODE
    }
    $report = Join-Path $root ('.tmp/req005/integration-' + $RunId.ToString())
    [void][IO.Directory]::CreateDirectory($report)
    # Docker archive/cp does not reliably traverse tmpfs mounts on this daemon.
    # Export only bounded synthetic report files, never filesystem/environment dumps.
    & docker exec (Id 'driver') node -e "const f=require('fs'),p='/tmp/req005-report',a=f.readdirSync(p);if(a.length>100)throw Error();let total=0;console.log(JSON.stringify(a.map(name=>{if(!/^[a-zA-Z0-9_.-]+$/.test(name))throw Error();const s=f.lstatSync(p+'/'+name);if(!s.isFile()||s.isSymbolicLink()||(total+=s.size)>20000000)throw Error();return{name,base64:f.readFileSync(p+'/'+name).toString('base64')}})))" | & node -e "let s='';process.stdin.on('data',b=>{s+=b;if(s.length>28000000)process.exit(2)});process.stdin.on('end',()=>{const f=require('fs'),p=process.argv[1];for(const x of JSON.parse(s)){if(!/^[a-zA-Z0-9_.-]+$/.test(x.name))throw Error();f.writeFileSync(require('path').join(p,x.name),Buffer.from(x.base64,'base64'),{flag:'wx'})}});" $report
    CheckExit 'Report export failed'
    Write-Output ('Host evidence: ' + $report)
    $global:LASTEXITCODE = $driverExit
    CheckExit 'Integrated scenarios failed'
    $summary = $summaryRaw | ConvertFrom-Json
    if ($summary.status -ne 'PASS') { throw 'Integration result not PASS' }
    Write-Output $summaryRaw
    $summaryBytes = [Text.Encoding]::UTF8.GetBytes($summaryRaw)
    $sha = [Security.Cryptography.SHA256]::Create()
    try { Write-Output ('summarySha256=' + ([BitConverter]::ToString($sha.ComputeHash($summaryBytes))).Replace('-','').ToLowerInvariant()) }
    finally { $sha.Dispose() }
    StopOwnedHelpers
    Write-Output 'Integration helpers stopped; PostgreSQL and Evidence named volumes retained. No -v executed.'
} catch {
    Write-Output ('BLOCKED/FAIL: ' + $_.Exception.Message)
    if ($createdOwnProject) {
        try { StopOwnedHelpers; Write-Output 'Owned helpers stopped after failure; persistent volumes retained.' }
        catch { Write-Output 'Cleanup incomplete; use -Action stop for owned project. Persistent volumes were not deleted.' }
    }
    exit 2
}
