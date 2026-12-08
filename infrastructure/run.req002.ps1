[CmdletBinding()]
param([ValidateSet('mock','real')][string]$Profile = 'mock', [string]$ConfigFile, [string[]]$ApprovedAddresses = @(), [string]$CaFile, [string]$Case = 'ana')
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$directory = Join-Path $root ('.tmp/req002/integration-' + [guid]::NewGuid().ToString())
New-Item -ItemType Directory -Path $directory -Force | Out-Null
$compose = Join-Path $PSScriptRoot 'compose.req002.yaml'
$dc = @('compose','-p','req002','-f',$compose)
if ($Profile -eq 'mock') { $dc += @('--profile','mock') } else { $dc += @('-f',(Join-Path $PSScriptRoot 'compose.req002.real.yaml')) }
$summary = [ordered]@{ status='BLOCKED'; modelMode=$Profile; realModelInference=$false; runs=@(); resourcesReleased=$false; error='' }
$owned = $false
function CheckExit($message) { if ($LASTEXITCODE -ne 0) { throw $message } }
function Role($name) { $id = & docker @dc ps -q $name; CheckExit 'Role inspection failed'; if (-not $id) { throw 'Missing role' }; return $id }
function InstallText($id, $path, $value) {
    $value | & docker exec -i --user 0:0 $id node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const f=require('fs'),p=process.argv[1];if(f.existsSync(p))f.chmodSync(p,384);f.writeFileSync(p,s,{mode:292});f.chmodSync(p,292)});" $path
    CheckExit 'Bounded root-owned configuration installation failed'
}
try {
    $existing = @(& docker @dc ps -aq)
    CheckExit 'Docker ownership inspection failed'
    if ($existing.Count -gt 0) { throw 'REQ002 project already exists; preserve it and stop' }
    if ($Profile -eq 'real') {
        if (-not $ConfigFile -or -not $ApprovedAddresses.Count) { throw 'Real mode requires explicitly chosen config file and approved public IPv4 list' }
        # This branch is only used by a later, explicitly configured human run. Never echo values.
        $configText = [IO.File]::ReadAllText((Resolve-Path $ConfigFile))
        if ($configText.Length -gt 32000) { throw 'Explicit config file too large' }
        $configText | & node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{try{const c=require('./Backend/aiagent-service/.tmp/req002/build/src/config/env/agent.js').loadAgentConfig(require('./Backend/aiagent-service/node_modules/dotenv').parse(s));if(c.AGENT_TARGET_URL!=='http://test-fixture:8080/'||c.AGENT_ENVIRONMENT_ID!=='synthetic')throw Error();}catch{console.error('Real configuration incomplete or outside controlled fixture; run npm run req002:build first');process.exitCode=2}});"
        CheckExit 'Real configuration incomplete; no network startup allowed'
        $baseLine = @($configText -split "`n" | Where-Object { $_ -match '^AGENT_BASE_URL=' })
        if ($baseLine.Count -ne 1) { throw 'Explicit AGENT_BASE_URL required' }
        $base = $baseLine[0].Substring(15).Trim()
        $uri = [uri]$base
        $resolved = @([Net.Dns]::GetHostAddresses($uri.Host) | ForEach-Object { $_.IPAddressToString })
        if (-not $resolved.Count -or @($resolved | Where-Object { $ApprovedAddresses -notcontains $_ }).Count -or @($ApprovedAddresses | Where-Object { $resolved -notcontains $_ }).Count) { throw 'DNS differs from approved pinned address list' }
        $proxyInput = @{profile='real';baseUrl=$base;addresses=$ApprovedAddresses} | ConvertTo-Json -Compress
    } else {
        $base = 'https://mock-litellm:8443/v1'
        # Exercise the published example limits unchanged; replace ONLY the three mock provider settings.
        $configText = [IO.File]::ReadAllText((Join-Path $root 'Backend/aiagent-service/.env.req002.example'))
        $configText = [regex]::Replace($configText, '(?m)^AGENT_BASE_URL=[^\r\n]*', ('AGENT_BASE_URL=' + $base))
        $configText = [regex]::Replace($configText, '(?m)^AGENT_MODEL=[^\r\n]*', 'AGENT_MODEL=scripted-mock-NOT-LLM')
        $configText = [regex]::Replace($configText, '(?m)^AGENT_API_KEY=[^\r\n]*', 'AGENT_API_KEY=synthetic-not-a-real-key')
    }
    & docker @dc build; CheckExit 'REQ002 build failed'
    $owned = $true
    & docker @dc up -d; CheckExit 'REQ002 startup failed'
    $ai = Role 'aiagent'; $proxy = Role 'egress-proxy'
    InstallText $ai '/run/req002/config.env' $configText
    if ($Profile -eq 'mock') {
        $mock = Role 'mock-litellm'
        $m = (& docker inspect $mock | ConvertFrom-Json)[0]
        $ip = (@($m.NetworkSettings.Networks.PSObject.Properties)[0]).Value.IPAddress
        $proxyInput = @{profile='mock';ip=$ip} | ConvertTo-Json -Compress
        # A short-lived synthetic self-signed trust anchor with exact SAN; TLS verification stays enabled.
        $ErrorActionPreference = 'Continue'
        & openssl req -x509 -newkey rsa:2048 -nodes -config (Join-Path $PSScriptRoot 'req002-openssl.cnf') -keyout (Join-Path $directory 'mock.req002.secret') -out (Join-Path $directory 'mock.pem') -days 1 2>&1 | ForEach-Object { Write-Verbose ([string]$_) }
        $ErrorActionPreference = 'Stop'
        CheckExit 'Synthetic TLS certificate generation failed'
        InstallText $mock '/run/req002/tls.key' ([IO.File]::ReadAllText((Join-Path $directory 'mock.req002.secret')))
        InstallText $mock '/run/req002/tls.pem' ([IO.File]::ReadAllText((Join-Path $directory 'mock.pem')))
        InstallText $ai '/run/req002/ca.pem' ([IO.File]::ReadAllText((Join-Path $directory 'mock.pem')))
        InstallText $mock '/run/req002/tls-ready' 'ready'
    } else {
        # System trust remains active; an explicitly chosen PEM may extend (never disable) it.
        $ca = ''
        if ($CaFile) {
            $caStat = Get-Item -LiteralPath $CaFile
            if ($caStat.Length -gt 100000 -or $caStat.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Invalid explicit CA file' }
            $ca = [IO.File]::ReadAllText($caStat.FullName)
            if ($ca -match 'PRIVATE KEY' -or $ca -notmatch 'BEGIN CERTIFICATE') { throw 'CA must contain public PEM certificates only' }
        }
        InstallText $ai '/run/req002/ca.pem' $ca
    }
    $proxySettings = $proxyInput | & node (Join-Path $PSScriptRoot 'req002-egress.cjs')
    CheckExit 'Invalid fail-closed proxy trust list'
    $settings = $proxySettings | ConvertFrom-Json
    # Bounded host installation; no runtime root process and no bind mounts.
    foreach ($pair in @(@('/run/req002/hosts',$settings.hosts),@('/run/req002/squid.conf',$settings.config))) {
        InstallText $proxy $pair[0] $pair[1]
    }
    Start-Sleep -Seconds 3
    $addressCsv = $ApprovedAddresses -join ','; if ($Profile -eq 'mock') { $addressCsv = 'mock' }
    & powershell -NoProfile -File (Join-Path $PSScriptRoot 'verify.req002.ps1') -Profile $Profile -BaseUrl $base -ApprovedAddressCsv $addressCsv
    CheckExit 'Isolation/TLS route not confirmed; no browser execution allowed'
    $cases = @($Case)
    if ($Profile -eq 'mock') { $cases = @('ana','ana-mismatch','luis') }
    foreach ($name in $cases) {
        if (@('ana','ana-mismatch','luis') -notcontains $name) { throw 'Select a controlled local example' }
        $output = & docker exec $ai node .tmp/req002/build/src/services/aiagent-execution/runner.js --case ('tests/aiagent-execution/cases/' + $name + '.json') --outdir .tmp/req002/evidence --env-file /run/req002/config.env
        $code = $LASTEXITCODE; $expected = 0; if ($name -eq 'ana-mismatch') { $expected = 1 }
        $summary.runs += @{case=$name;exitCode=$code;expectedExitCode=$expected}
        Write-Output $output
        if ($Profile -eq 'real') { $summary.realModelInference = $true }
        if ($code -ne $expected) { throw 'Unexpected controlled case outcome' }
        $mcp = Role 'playwright-mcp'; $released = $false
        for ($i=0;$i -lt 30;$i++) {
            $top = & docker top $mcp -eo pid,comm; CheckExit 'Residual process inspection failed'
            if (-not ($top -match 'chrome|chromium|crashpad|defunct')) { $released=$true; break }
            Start-Sleep -Milliseconds 250
        }
        if (-not $released) { throw 'Browser resources remain after cleanup' }
    }
    $summary.resourcesReleased=$true; $summary.status='PASS'
} catch { $summary.status='BLOCKED'; $summary.error=$_.Exception.Message }
finally {
    if ($owned) {
        if ($summary.status -ne 'PASS' -and $Profile -eq 'mock') { & docker @dc logs --no-color egress-proxy mock-litellm }
        $ai = & docker @dc ps -q aiagent
        if ($ai) {
            $bundle = & docker exec $ai node -e "const f=require('fs'),p='.tmp/req002/evidence',out=[];for(const id of f.readdirSync(p)){if(!/^[a-zA-Z0-9_-]{1,80}$/.test(id))throw Error('id');for(const name of ['result.json','final.png']){const q=p+'/'+id+'/'+name;if(f.existsSync(q)){const b=f.readFileSync(q);if(b.length>3000000)throw Error('size');out.push({id,name,data:b.toString('base64')})}}}console.log(JSON.stringify(out));"
            if ($LASTEXITCODE -eq 0) {
                foreach ($f in ($bundle | ConvertFrom-Json)) { $d=Join-Path $directory $f.id; New-Item -ItemType Directory -Force $d | Out-Null; [IO.File]::WriteAllBytes((Join-Path $d $f.name),[Convert]::FromBase64String($f.data)) }
            } else { $summary.status='BLOCKED'; $summary.error='Evidence export failed' }
        }
        $containers = @(& docker @dc ps -aq)
        foreach ($id in $containers) {
            $c=(& docker inspect $id | ConvertFrom-Json)[0]
            if ($c.Config.Labels.'com.docker.compose.project' -ne 'req002' -or $c.Config.Labels.'com.docker.compose.project.config_files' -notlike '*compose.req002.yaml*') { throw 'Refuse down: ownership mismatch' }
        }
        & docker @dc down
        if ($LASTEXITCODE -ne 0) { $summary.status='BLOCKED'; $summary.error='Owned resource teardown failed' }
    }
    $key = Join-Path $directory 'mock.req002.secret'; if (Test-Path $key) { Remove-Item -LiteralPath $key }
    $summary | ConvertTo-Json -Depth 8 | Set-Content -Encoding UTF8 (Join-Path $directory 'summary.json')
    Write-Output ($summary | ConvertTo-Json -Depth 8)
    Write-Output ('Evidence: ' + $directory)
}
if ($summary.status -eq 'PASS') { exit 0 }; exit 2
