[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][ValidateSet('init','init-tls','start','stop','resume','verify','test','fresh','persist')][string]$Action,
    [Parameter(Mandatory=$true)][string]$ConfigPath,
    [switch]$AllowLocalSecretStore,
    [switch]$UseBuiltImages,
    [switch]$HostRelay,
    [string]$TechnicalKeyFile
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$compose=Join-Path $PSScriptRoot 'compose.req007.yaml'
$stage='config'
$utf8=New-Object Text.UTF8Encoding($false)
function Check($code) { if($LASTEXITCODE -ne 0){throw $code} }
function Json($v) { ConvertTo-Json -InputObject $v -Depth 20 -Compress }
function PrivateDirectory($path) {
    if(Test-Path -LiteralPath $path){
        $s=Get-Item -LiteralPath $path -Force
        if(-not $s.PSIsContainer -or ($s.Attributes -band [IO.FileAttributes]::ReparsePoint)){throw 'UNSAFE_STATE_DIRECTORY'}
    } else { [void][IO.Directory]::CreateDirectory($path) }
    $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl=New-Object Security.AccessControl.DirectorySecurity
    $acl.SetOwner($sid);$acl.SetAccessRuleProtection($true,$false)
    $rule=New-Object Security.AccessControl.FileSystemAccessRule($sid,'FullControl','ContainerInherit,ObjectInherit','None','Allow')
    $acl.AddAccessRule($rule);Set-Acl -LiteralPath $path -AclObject $acl
    AssertAcl $path
}
function AssertAcl($path) {
    $s=Get-Item -LiteralPath $path -Force
    if($s.Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'STATE_LINK_DENIED'}
    $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
    $acl=Get-Acl -LiteralPath $path
    if($acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -ne $sid.Value){throw 'STATE_OWNER_REQUIRED'}
    foreach($r in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])){
        if($r.IdentityReference.Value -ne $sid.Value -or $r.AccessControlType -ne 'Allow'){throw 'STATE_ACL_CURRENT_OWNER_ONLY_REQUIRED'}
    }
}
function SaveState { [IO.File]::WriteAllText($statePath,(Json $script:state),$utf8);AssertAcl $statePath }
function RandomSecret { $b=New-Object byte[] 32;$rng=[Security.Cryptography.RandomNumberGenerator]::Create();try{$rng.GetBytes($b);return ([BitConverter]::ToString($b)).Replace('-','').ToLowerInvariant()}finally{$rng.Dispose();[Array]::Clear($b,0,$b.Length)} }
function Id($role) {
    $id=& docker @script:dc ps -a -q $role;Check 'CONTAINER_LOOKUP'
    if(-not $id){throw "MISSING_ROLE_$role"};return $id
}
function InspectOwned($role) {
    $c=@((& docker inspect (Id $role) | ConvertFrom-Json))[0];Check 'INSPECT'
    if($c.Config.Labels.'com.docker.compose.project' -cne $script:c.project -or $c.Config.Labels.'qa.hub.scope' -ne 'req007' -or $c.Config.Labels.'com.docker.compose.service' -ne $role){throw 'CONTAINER_OWNERSHIP'}
    return $c
}
function Install($role,$path,[string]$text,$uid=0,$gid=1000,$mode='0440') {
    if($path -notmatch '^/(run/(req005|req006|req007|req002)|tmp/req007)/[a-zA-Z0-9_.-]+$'){throw 'INSTALL_PATH'}
    $id=Id $role
    if($role -eq 'egress-proxy'){
        $text | & docker exec -i --user 0:1000 $id node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const f=require('fs'),p=process.argv[1];if(!['/run/req002/hosts','/run/req002/squid.conf'].includes(p))throw Error();if(f.existsSync(p))f.chmodSync(p,416);f.writeFileSync(p,s,{mode:288});f.chmodSync(p,288)});" $path
        Check 'INSTALL_EGRESS_CONFIG';return
    }
    # Fixed-size stdin transport; no credentials in process arguments, Docker env or logs.
    $bytes=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($text))
    $cmd='set -e; umask 027; p=${1%/*}; mkdir -p $p; chgrp $3 $p; chmod 0750 $p; if [ -f $1 ]; then chmod 0640 $1; fi; tr -d [:space:] | base64 -d > $1; chgrp $3 $1; chmod $4 $1'
    $bytes | & docker exec -i --user "0:$gid" $id /bin/sh -c $cmd -- $path $uid $gid $mode
    Check "INSTALL_$role"
    $bytes=$null
}
function Ready($role,$path='/run/req007/ready') { & docker exec --user 0:0 (Id $role) touch $path;Check "RELEASE_$role" }
function Volumes($new) {
    $definitions=@{'postgres-data'=@('/var/lib/postgresql','999:999');'evidence-data'=@('/evidence','10001:10001');'kafka-data'=@('/var/lib/kafka/data','1000:1000')}
    $existing=@(& docker volume ls -q --filter "label=com.docker.compose.project=$($script:c.project)");Check 'VOLUME_LIST'
    if($new -and $existing.Count -and $script:state.bootstrapped){throw 'RETAINED_VOLUMES_REFUSE_INIT'}
    foreach($v in $definitions.Keys){
        $name=$script:c.project+'_'+$v
        if($new){
            $collision=& docker volume ls -q --filter "name=^${name}$";Check 'VOLUME_COLLISION_CHECK'
            if($collision -and $existing -notcontains $name){throw 'VOLUME_NAME_COLLISION'}
            if(-not $collision){$null=& docker volume create --label "com.docker.compose.project=$($script:c.project)" --label "com.docker.compose.volume=$v" --label 'qa.hub.scope=req007' $name;Check 'VOLUME_CREATE'}
        }
        $raw=& docker volume inspect $name;Check 'RETAINED_VOLUME_MISSING';$s=@(($raw|ConvertFrom-Json))[0]
        if($s.Name -cne $name -or $s.Driver -ne 'local' -or $s.Labels.'qa.hub.scope' -ne 'req007' -or $s.Labels.'com.docker.compose.project' -cne $script:c.project -or $s.Labels.'com.docker.compose.volume' -cne $v -or ($null -ne $s.Options -and @($s.Options.PSObject.Properties).Count)){throw 'VOLUME_OWNERSHIP'}
        if($new){
            $null=& docker run --rm --network none --read-only --cap-drop ALL --cap-add CHOWN --security-opt no-new-privileges:true --memory 64m --cpus 0.25 --pids-limit 16 --user 0:0 --mount "type=volume,source=$name,target=/owned" --entrypoint /bin/sh postgres:18 -c 'set -e; if find /owned -mindepth 1 -maxdepth 1 | grep -q .; then exit 2; fi; chown $1 /owned' -- $definitions[$v][1]
            Check 'VOLUME_OWNER_INIT'
        }
    }
    if(-not $new -and $existing.Count -ne 3){throw 'UNEXPECTED_RETAINED_VOLUMES'}
}
function Driver($action) { & docker exec (Id 'driver') node /run/req007/driver.cjs $action;Check "DRIVER_$action" }
function WaitManagement {
    for($i=0;$i -lt 90;$i++){
        $ErrorActionPreference='Continue'
        $null=& docker exec (Id 'driver') node /run/req007/driver.cjs ready 2>$null
        $exit=$LASTEXITCODE;$ErrorActionPreference='Stop'
        if($exit -eq 0){return};Start-Sleep -Seconds 2
    };throw 'MANAGEMENT_AUTHENTICATED_READINESS'
}
function ExportReports {
    $target=Join-Path $root ('.tmp/req007/'+$script:c.project)
    [void][IO.Directory]::CreateDirectory($target)
    $raw=& docker exec (Id 'driver') node -e "const f=require('fs'),p='/tmp/req007-report';if(!f.existsSync(p)){console.log('[]');process.exit(0)}let total=0;console.log(JSON.stringify(f.readdirSync(p).map(name=>{if(!/^[a-zA-Z0-9_.-]+$/.test(name))throw Error();const s=f.lstatSync(p+'/'+name);if(!s.isFile()||s.isSymbolicLink()||(total+=s.size)>20000000)throw Error();return{name,data:f.readFileSync(p+'/'+name).toString('base64')}})));"
    Check 'REPORT_EXPORT'
    foreach($f in ($raw|ConvertFrom-Json)){
        if($f.name -notmatch '^[a-zA-Z0-9_.-]+$'){throw 'REPORT_NAME'}
        [IO.File]::WriteAllBytes((Join-Path $target $f.name),[Convert]::FromBase64String($f.data))
    }
    Write-Output "Artifacts: .tmp/req007/$($script:c.project) (synthetic only; no tokens)"
}
try {
    if($env:OS -ne 'Windows_NT'){throw 'CURRENT_SCRIPT_REQUIRES_WINDOWS_OWNER_ACL'}
    $configFull=(Resolve-Path -LiteralPath $ConfigPath).Path
    $raw=& node (Join-Path $PSScriptRoot 'req007-config.cjs') $configFull;Check 'INVALID_PUBLIC_CONFIG'
    $script:c=$raw|ConvertFrom-Json
    $test=$c.profile -eq 'TEST_ONLY_SYNTHETIC_ISSUER'
    $base=Join-Path $root '.local/req007';$directory=Join-Path $base $c.project;$statePath=Join-Path $directory 'state.json'
    $ignored=& git -C $root check-ignore -- $statePath;Check 'SECRET_STORE_MUST_BE_IGNORED'
    if($Action -eq 'init'){
        $stage='init-opt-in'
        if(-not $AllowLocalSecretStore){throw 'EXPLICIT_ALLOW_LOCAL_SECRET_STORE_REQUIRED'}
        if(Test-Path -LiteralPath $statePath){throw 'STATE_EXISTS_NEVER_REGENERATE'}
        if(Test-Path -LiteralPath $directory){throw 'STATE_DIRECTORY_EXISTS_RECONCILE_MANUALLY_NO_REGENERATION'}
        PrivateDirectory $base;PrivateDirectory $directory
        $technical=$null
        if(-not $test){
            if(-not $TechnicalKeyFile){throw 'MISSING_TECHNICAL_KEY_FILE_EXECUTION_AND_NODE_CLIENT_SECRETS'}
            $keyPath=(Resolve-Path -LiteralPath $TechnicalKeyFile).Path
            if(-not $keyPath.StartsWith(($base+[IO.Path]::DirectorySeparatorChar),[StringComparison]::OrdinalIgnoreCase)){throw 'TECHNICAL_KEY_MUST_BE_IN_OWNED_LOCAL_NAMESPACE'}
            AssertAcl $keyPath;$technical=Get-Content -LiteralPath $keyPath -Raw|ConvertFrom-Json
            foreach($k in @('executionSecret','nodeSecret')){if(-not $technical.$k -or $technical.$k -match '[\s\x00-\x1f]' -or $technical.$k.Length -gt 4096){throw "MISSING_TECHNICAL_SECRET_$k"}}
        }
        $clusterBytes=New-Object byte[] 16;$rng=[Security.Cryptography.RandomNumberGenerator]::Create();try{$rng.GetBytes($clusterBytes)}finally{$rng.Dispose()}
        $cluster=[Convert]::ToBase64String($clusterBytes).TrimEnd('=').Replace('+','-').Replace('/','_')
        $script:state=@{version=1;config=$c;clusterId=$cluster;runId=[Guid]::NewGuid().ToString();bootstrapped=$false;volumesCreated=$false;seed=$null;
            credentials=@{Admin=(RandomSecret);Management=(RandomSecret);Evidence=(RandomSecret);Execution=(RandomSecret)};
            executionSecret=$(if($test){RandomSecret}else{$technical.executionSecret});nodeSecret=$(if($test){RandomSecret}else{$technical.nodeSecret});userSecret=$(if($test){RandomSecret}else{$null})}
        SaveState
        $stage='tls-init'
        $ErrorActionPreference='Continue'
        $tlsResult=& openssl req -x509 -newkey rsa:2048 -nodes -config (Join-Path $PSScriptRoot 'req007-openssl.cnf') -keyout (Join-Path $directory 'tls.key') -out (Join-Path $directory 'tls.pem') -days 7 2>&1
        $ErrorActionPreference='Stop';Check 'LOCAL_TLS_GENERATION_FAILED';$tlsResult=$null
        AssertAcl (Join-Path $directory 'tls.key');AssertAcl (Join-Path $directory 'tls.pem')
        Write-Output 'INITIALIZED: owner-only ACL verified; retained state created. No services started. Use start with same config.'
        exit 0
    }
    $stage='retained-state'
    AssertAcl $base;AssertAcl $directory;AssertAcl $statePath
    $script:state=Get-Content -LiteralPath $statePath -Raw|ConvertFrom-Json
    if($state.version -ne 1 -or (Json $state.config) -cne (Json $c)){throw 'CONFIG_CHANGED_REFUSE_CREDENTIAL_OR_IDENTITY_RESET'}
    if($Action -eq 'init-tls'){
        if(-not $AllowLocalSecretStore){throw 'EXPLICIT_ALLOW_LOCAL_SECRET_STORE_REQUIRED'}
        if((Test-Path (Join-Path $directory 'tls.key')) -or (Test-Path (Join-Path $directory 'tls.pem'))){throw 'TLS_MATERIAL_EXISTS_REFUSE_REPLACEMENT'}
        $ErrorActionPreference='Continue'
        $tlsResult=& openssl req -x509 -newkey rsa:2048 -nodes -config (Join-Path $PSScriptRoot 'req007-openssl.cnf') -keyout (Join-Path $directory 'tls.key') -out (Join-Path $directory 'tls.pem') -days 7 2>&1
        $ErrorActionPreference='Stop';Check 'LOCAL_TLS_GENERATION_FAILED';$tlsResult=$null
        AssertAcl (Join-Path $directory 'tls.key');AssertAcl (Join-Path $directory 'tls.pem')
        Write-Output 'INITIALIZED TLS only: original retained DB credentials and KRaft identity unchanged';exit 0
    }
    AssertAcl (Join-Path $directory 'tls.key');AssertAcl (Join-Path $directory 'tls.pem')
    $map=@{ISSUER='issuer';JWKS_URI='jwksUri';USER_AUDIENCE='userAudience';USER_CLIENT_ID='userClientId';EXECUTION_CLIENT_ID='executionClientId';NODE_CLIENT_ID='nodeClientId';MANAGEMENT_AUDIENCE='managementAudience';EVIDENCE_AUDIENCE='evidenceAudience';EXECUTION_AUDIENCE='executionAudience';TOKEN_ENDPOINT='tokenEndpoint'}
    foreach($k in $map.Keys){[Environment]::SetEnvironmentVariable('REQ007_'+$k,[string]$c.($map[$k]),'Process')}
    $env:REQ007_CLUSTER_ID=$state.clusterId
    $script:dc=@('compose','-p',$c.project,'-f',$compose);if($test){$script:dc+=@('-f',(Join-Path $PSScriptRoot 'compose.req007.test.yaml'))}
    if($HostRelay){$script:dc+=@('-f',(Join-Path $PSScriptRoot 'compose.req007.host-relay.yaml'))}
    if($Action -eq 'stop'){
        foreach($id in @(& docker @dc ps -a -q)){
            $obj=@((& docker inspect $id|ConvertFrom-Json))[0]
            if($obj.Config.Labels.'qa.hub.scope' -ne 'req007' -or $obj.Config.Labels.'com.docker.compose.project' -cne $c.project){throw 'STOP_OWNERSHIP'}
        }
        if($test){
            $running=& docker inspect (Id 'driver') --format '{{.State.Running}}';Check 'DRIVER_STATUS'
            if($running -eq 'true'){ExportReports}
        }
        & docker @dc stop --timeout 65;Check 'STOP_FAILED'
        Write-Output 'STOPPED: containers/networks, PostgreSQL, Evidence, Kafka volumes and original credentials retained; no volume deletion.';exit 0
    }
    if($Action -eq 'verify'){
        & (Join-Path $PSScriptRoot 'verify.req007.ps1') -Project $c.project -RunId $state.runId -TestProfile:$test -HostRelay:$HostRelay
        if(-not $?){throw 'VERIFY_FAILED'};exit 0
    }
    if($Action -in @('test','fresh','persist')){
        if(-not $test){throw 'REAL_OIDC_TEST_REQUIRES_OPERATOR_AUTH_NOT_IMPLEMENTED_BY_SYNTHETIC_DRIVER'}
        & (Join-Path $PSScriptRoot 'verify.req007.ps1') -Project $c.project -RunId $state.runId -TestProfile -HostRelay:$HostRelay
        if(-not $?){throw 'VERIFY_BEFORE_TEST_FAILED'}
        if($Action -eq 'test'){Driver 'security';Driver 'run'}elseif($Action -eq 'fresh'){Driver 'security';Driver 'fresh'}else{Driver 'persist'}
        ExportReports;exit 0
    }
    $stage='volumes'
    if($Action -eq 'resume' -and -not $state.bootstrapped){throw 'INITIAL_START_NOT_COMPLETED'}
    & docker @dc config --quiet;Check 'COMPOSE_CONFIG'
    if(-not $state.volumesCreated){Volumes $true;$state.volumesCreated=$true;SaveState}else{Volumes $false}
    $stage='images'
    if(-not $UseBuiltImages){
        foreach($service in @('testmanagement','testevidence','testexecution')){
            $jar=Join-Path $root "Backend/$service-service/axity.$service-api/.tmp/req007/build/$service-api-1.0.0.jar"
            if(-not (Test-Path -LiteralPath $jar -PathType Leaf)){throw 'MISSING_STABLE_JAVA_REQ007_JAR'}
        }
        & docker @dc build;Check 'COMPOSE_BUILD'
    }
    & docker @dc up -d --no-build --pull never;Check 'COMPOSE_UP'
    $stage='ownership'
    foreach($role in @('postgres','kafka','management','evidence','execution','aiagent','driver','evidence-upload','egress-proxy','portal','playwright-mcp','test-fixture')){$null=InspectOwned $role}
    $stage='postgres'
    Install 'postgres' '/run/req005/password' $state.credentials.Admin 0 999 '0440';Ready 'postgres' '/run/req005/ready'
    for($i=0;$i -lt 90;$i++){& docker exec (Id 'postgres') pg_isready -q -U req005_admin -d postgres;if($LASTEXITCODE -eq 0){break};Start-Sleep -Seconds 2};Check 'POSTGRES_READINESS'
    if(-not $state.bootstrapped){
        $credentials=@{};foreach($p in $state.credentials.PSObject.Properties){$credentials[$p.Name]=$p.Value}
        $bootstrapArgs=@{Project=$c.project;ComposeFile=$compose;Credentials=$credentials}
        if($test){$bootstrapArgs.AdditionalComposeFile=Join-Path $PSScriptRoot 'compose.req007.test.yaml'}
        if($HostRelay){$bootstrapArgs.HostRelay=$true}
        & (Join-Path $PSScriptRoot 'bootstrap.req005.ps1') @bootstrapArgs
        if(-not $?){throw 'LIQUIBASE_BOOTSTRAP'};$credentials.Clear();$state.bootstrapped=$true;SaveState
    }
    $stage='runtime-secrets-tls'
    $key=[IO.File]::ReadAllText((Join-Path $directory 'tls.key'));$cert=[IO.File]::ReadAllText((Join-Path $directory 'tls.pem'))
    foreach($role in @('aiagent','driver','evidence-upload')){Install $role '/run/req007/ca.pem' $cert}
    Install 'evidence-upload' '/run/req007/tls.key' $key;Install 'evidence-upload' '/run/req007/tls.pem' $cert
    Install 'evidence-upload' '/run/req007/tls-proxy.cjs' ([IO.File]::ReadAllText((Join-Path $PSScriptRoot 'req007-tls-proxy.cjs')))
    Ready 'evidence-upload'
    if($test){
        $null=InspectOwned 'test-issuer'
        Install 'test-issuer' '/run/req007/tls.key' $key;Install 'test-issuer' '/run/req007/tls.pem' $cert
        $issuer=@{};foreach($p in $c.PSObject.Properties){$issuer[$p.Name]=$p.Value};$issuer.nodeSecret=$state.nodeSecret;$issuer.executionSecret=$state.executionSecret;$issuer.userSecret=$state.userSecret
        Install 'test-issuer' '/run/req007/issuer.json' (Json $issuer)
        Install 'test-issuer' '/run/req007/test-issuer.cjs' ([IO.File]::ReadAllText((Join-Path $root 'tests/integration/req007/test-issuer.cjs')))
        Ready 'test-issuer'
    }
    $key=$null;$issuer=$null
    foreach($role in @('management','evidence','execution')){
        Install $role '/run/req007/ca.pem' $cert 0 10001
        Install $role '/run/req007/db-password' $state.credentials.($role.Substring(0,1).ToUpper()+$role.Substring(1)) 0 10001
        # Public truststore password protects integrity only; it is not an application credential.
        & docker exec --user 0:10001 (Id $role) /bin/sh -c 'set -e; if [ ! -f /run/req007/truststore ]; then cp "$JAVA_HOME/lib/security/cacerts" /run/req007/truststore; keytool -importcert -noprompt -alias req007-local-test -file /run/req007/ca.pem -keystore /run/req007/truststore -storepass changeit >/dev/null 2>&1; fi; chmod 0440 /run/req007/truststore'
        Check 'JVM_TRUSTSTORE'
    }
    Install 'execution' '/run/req007/client-secret' $state.executionSecret 0 10001
    Install 'aiagent' '/run/req006/node-evidence' $state.nodeSecret
    # readClientSecret requires root-controlled ancestors and actual uid 1000 group readability.
    & docker exec --user 0:1000 (Id 'aiagent') /bin/sh -c 'set -e; mkdir -p /run/req006/secrets; chgrp 1000 /run/req006/secrets; chmod 0750 /run/req006/secrets; mv /run/req006/node-evidence /run/req006/secrets/node-evidence'
    Check 'NODE_SCOPED_SECRET'
    foreach($role in @('management','evidence','execution')){
        & docker exec --user 10001:10001 (Id $role) /bin/sh -c 'test -r /run/req007/db-password && test -r /run/req007/truststore';Check 'JAVA_SECRET_ACTUAL_READABILITY'
    }
    & docker exec --user 1000:1000 (Id 'aiagent') /bin/sh -c 'test -r /run/req006/secrets/node-evidence';Check 'NODE_SECRET_ACTUAL_READABILITY'
    $stage='egress'
    $addresses=@($c.identityIpv4)
    if($test){$ti=InspectOwned 'test-issuer';$addresses=@($ti.NetworkSettings.Networks.PSObject.Properties[($c.project+'_test-identity')].Value.IPAddress)}
    $input=Json @{addresses=$addresses;test=$test}
    $egressRaw=$input|& node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const c=JSON.parse(s);console.log(JSON.stringify(require(process.argv[1]).egress(c.addresses,c.test)))});" (Join-Path $PSScriptRoot 'req007-config.cjs');Check 'EGRESS_CONFIG'
    $egress=$egressRaw|ConvertFrom-Json
    Install 'egress-proxy' '/run/req002/hosts' $egress.hosts
    Install 'egress-proxy' '/run/req002/squid.conf' $egress.config
    $stage='topics'
    foreach($topic in @('qa.execution.requested.v1','qa.execution.invalid.v1')){
        for($i=0;$i -lt 60;$i++){$out=& docker exec (Id 'kafka') /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --create --if-not-exists --topic $topic --partitions 1 --replication-factor 1 2>&1;if($LASTEXITCODE -eq 0){break};Start-Sleep -Seconds 2};Check 'KAFKA_TOPIC_READINESS'
    }
    if($test){
        Install 'driver' '/run/req007/driver.cjs' ([IO.File]::ReadAllText((Join-Path $root 'tests/integration/req007/driver.cjs')))
        Install 'driver' '/run/req007/driver.json' (Json @{profile=$c.profile;issuer=$c.issuer;userSecret=$state.userSecret;userAudience=$c.userAudience;userClientId=$c.userClientId})
    }
    Ready 'management';Ready 'evidence'
    if($test){
        WaitManagement
        if(-not $state.seed){$seedRaw=Driver 'seed';$state.seed=$seedRaw|ConvertFrom-Json;SaveState}
        Install 'driver' '/run/req007/seed.json' (Json $state.seed)
    }
    $stage='node-control'
    $ai=InspectOwned 'aiagent';$bind=$ai.NetworkSettings.Networks.PSObject.Properties[($c.project+'_execution-control')].Value.IPAddress
    $environment=if($test){$state.seed.environmentId}else{$c.environmentId}
    $runtime=@{profile='req007';mode='MOCK';runId=$state.runId;environmentId=$environment;targetUrl='http://test-fixture:8080/';mcpEndpoint='http://playwright-mcp:8931/mcp';evidenceUrl='https://evidence-upload:8443/';bindAddress=$bind;port=3000;
        evidenceAuth=@{type='oauth2-client-credentials';tokenEndpoint=$c.tokenEndpoint;clientId=$c.nodeClientId;clientSecretFile='/run/req006/secrets/node-evidence'}}
    Install 'aiagent' '/run/req005/config.json' (Json $runtime) 0 1000 '0444'
    Start-Sleep -Seconds 3
    & (Join-Path $PSScriptRoot 'verify.req007.ps1') -Project $c.project -RunId $state.runId -TestProfile:$test -HostRelay:$HostRelay
    if(-not $?){throw 'ISOLATION_PREFLIGHT'}
    Ready 'execution'
    $stage='portal'
    # Runtime public JSON is distinct from credentials, never embedded into an image.
    $public=Json @{keycloakUrl='https://appdev.fuller.com.mx/dev/auth';realm='omnicanal';clientId='omnicanal-web';modelMode='MOCK';pollSeconds=10}
    Install 'portal' '/tmp/req007/app-config.json' $public 0 101 '0444'
    $template=[IO.File]::ReadAllText((Join-Path $root 'frontend/qa-portal/nginx.conf.template')).Replace('${KEYCLOAK_ORIGIN}','https://appdev.fuller.com.mx')
    $template=$template.Replace('location = /assets/app-config.json {','location = /assets/app-config.json { alias /tmp/req007/app-config.json;').Replace('        try_files $uri =404;','')
    $nginx="pid /tmp/nginx.pid;`nevents {} `nhttp { include /etc/nginx/mime.types; access_log off; error_log /dev/stderr crit; client_body_temp_path /tmp/client_temp; proxy_temp_path /tmp/proxy_temp; fastcgi_temp_path /tmp/fastcgi_temp; uwsgi_temp_path /tmp/uwsgi_temp; scgi_temp_path /tmp/scgi_temp;`n"+$template+"`n}"
    Install 'portal' '/tmp/req007/nginx.conf' $nginx 0 101 '0444';Ready 'portal' '/tmp/req007/ready'
    if($test -and $Action -eq 'resume'){
        $summary=Join-Path $root ('.tmp/req007/'+$c.project+'/summary.json')
        if(Test-Path $summary){
            [IO.File]::ReadAllText($summary)|& docker exec -i (Id 'driver') node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>{const f=require('fs');f.mkdirSync('/tmp/req007-report',{recursive:true});f.writeFileSync('/tmp/req007-report/summary.json',s)});";Check 'RESTORE_SYNTHETIC_SUMMARY'
        }
        foreach($fresh in @(Get-ChildItem (Split-Path $summary -Parent) -Filter 'fresh-*.json' -File)){
            if($fresh.Name -notmatch '^fresh-[0-9a-f-]+\.json$'){throw 'SYNTHETIC_SUMMARY_NAME'}
            [IO.File]::ReadAllText($fresh.FullName)|& docker exec -i (Id 'driver') node -e "let s='';process.stdin.on('data',b=>s+=b);process.stdin.on('end',()=>require('fs').writeFileSync('/tmp/req007-report/'+process.argv[1],s));" $fresh.Name
            Check 'RESTORE_FRESH_SUMMARY'
        }
    }
    $stage='host-loopback-readiness'
    if($HostRelay){
        Write-Output "BACKENDS_READY MOCK (not host-ready): start foreground node infrastructure/portal-loopback.req007.cjs $($c.project), then verify http://127.0.0.1:8080/. No Docker published ports in HostRelay mode."
        exit 0
    }
    & node -e "fetch('http://127.0.0.1:8080/assets/app-config.json',{signal:AbortSignal.timeout(5000),redirect:'error'}).then(async r=>{if(r.status!==200)process.exitCode=2;await r.body.cancel()}).catch(()=>{process.exitCode=2});"
    Check 'PORTAL_LOOPBACK_UNREACHABLE_NO_EGRESS_RELAXATION'
    Write-Output "READY MOCK profile=$($c.profile) project=$($c.project); http://127.0.0.1:8080; attestation valid one hour, renew with verify. Real Keycloak login NOT_RUN."
} catch {
    # Never render exception text, native output, secret paths, request bodies or environment.
    $safe=$_.Exception.Message
    if($safe -notmatch '^[A-Z0-9_]+$' -and $safe -notmatch '^BLOCKED: REQ005 bootstrap stage=[a-z-]+$'){$safe='SAFE_DIAGNOSTIC_ONLY'}
    $line=$_.InvocationInfo.ScriptLineNumber
    Write-Output "BLOCKED/FAIL: REQ007 stage=$stage code=$safe line=$line (retained resources/state untouched; stop using same config)"
    exit 2
} finally { $script:state=$null;$technical=$null;$key=$null;$cert=$null;$bytes=$null }
