[CmdletBinding()]
param([Parameter(Mandatory=$true)][ValidatePattern('^req007-test(?:-[a-z0-9-]{1,35})?$')][string]$Project,
    [Parameter(Mandatory=$true)][ValidateSet('capture','compare')][string]$Action,
    [ValidatePattern('^[a-z0-9-]{1,30}$')][string]$Snapshot='kafka')
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
$target=Join-Path $root ('.tmp/req007/'+$Project)
try {
    $ids=@(& docker ps -q --filter "label=com.docker.compose.project=$Project" --filter 'label=com.docker.compose.service=kafka')
    if($LASTEXITCODE -ne 0 -or $ids.Count -ne 1){throw 'KAFKA_NOT_RUNNING'}
    $k=@((& docker inspect $ids[0]|ConvertFrom-Json))[0]
    if($k.Config.Labels.'qa.hub.scope' -ne 'req007' -or @($k.Mounts|Where-Object{$_.Type -eq 'volume' -and $_.Name -ceq ($Project+'_kafka-data') -and $_.Destination -ceq '/var/lib/kafka/data'}).Count -ne 1){throw 'KAFKA_VOLUME_OWNERSHIP'}
    $meta=& docker exec $k.Id /bin/sh -c 'sha256sum /var/lib/kafka/data/logs/meta.properties'
    if($LASTEXITCODE -ne 0 -or $meta -notmatch '^([a-f0-9]{64})\s'){throw 'KRAFT_METADATA'}
    $hash=$Matches[1]
    $ends=& docker exec $k.Id /opt/kafka/bin/kafka-get-offsets.sh --bootstrap-server kafka:9092 --topic qa.execution.requested.v1 --time latest
    if($LASTEXITCODE -ne 0){throw 'BROKER_END_OFFSETS'}
    $offsets=@($ends|Where-Object{$_ -match '^qa\.execution\.requested\.v1:\d+:\d+$'}|Sort-Object)
    if($offsets.Count -ne 1 -or $offsets[0] -notmatch ':([1-9][0-9]*)$'){throw 'NO_PERSISTED_REQUEST_MESSAGES'}
    $groups=& docker exec $k.Id /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 --list
    if($LASTEXITCODE -ne 0){throw 'CONSUMER_GROUPS'}
    $committed=@()
    foreach($group in @($groups|Where-Object{$_ -match '^[a-zA-Z0-9._-]+$'})){
        $raw=& docker exec $k.Id /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:9092 --group $group --describe 2>$null
        if($LASTEXITCODE -ne 0){throw 'COMMITTED_OFFSETS'}
        foreach($line in $raw){
            $parts=$line.Trim() -split '\s+'
            if($parts.Count -ge 6 -and $parts[1] -eq 'qa.execution.requested.v1'){
                if($parts[3] -notmatch '^\d+$'){throw 'OFFSET_NOT_COMMITTED'}
                $committed+=($parts[0..4] -join ' ')
            }
        }
    }
    if(-not $committed.Count){throw 'NO_DURABLE_COMMITTED_OFFSETS'}
    # Read-only independent consumer without a group or commits. Hash only synthetic governed messages.
    $ErrorActionPreference='Continue'
    $messages=& docker exec $k.Id /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 --topic qa.execution.requested.v1 --partition 0 --offset earliest --max-messages (($offsets[0] -split ':')[2]) --timeout-ms 10000 --consumer-property enable.auto.commit=false 2>$null
    $exit=$LASTEXITCODE;$ErrorActionPreference='Stop'
    if($exit -ne 0){throw 'RETAINED_MESSAGES'}
    $data=[Text.Encoding]::UTF8.GetBytes(($messages -join "`n"));$sha=[Security.Cryptography.SHA256]::Create()
    try{$messageHash=([BitConverter]::ToString($sha.ComputeHash($data))).Replace('-','').ToLowerInvariant()}finally{$sha.Dispose()}
    $capture=@{version=1;project=$Project;volume=$Project+'_kafka-data';kraftMetadataSha256=$hash;endOffsets=$offsets;committedOffsets=@($committed|Sort-Object);syntheticMessageSha256=$messageHash;messageCount=@($messages).Count}
    [void][IO.Directory]::CreateDirectory($target)
    $path=Join-Path $target ($Snapshot+'-before.json')
    if($Action -eq 'capture'){
        if(Test-Path $path){throw 'BASELINE_EXISTS_REFUSE_OVERWRITE'}
        [IO.File]::WriteAllText($path,($capture|ConvertTo-Json -Depth 5),(New-Object Text.UTF8Encoding($false)))
        Write-Output 'PASS: synthetic Kafka retained-volume baseline captured (KRaft metadata, actual messages, end/committed offsets)'
    }else{
        $before=Get-Content $path -Raw|ConvertFrom-Json
        foreach($key in @('project','volume','kraftMetadataSha256','syntheticMessageSha256','messageCount')){if([string]$before.$key -cne [string]$capture[$key]){throw 'PERSISTENCE_MISMATCH'}}
        foreach($key in @('endOffsets','committedOffsets')){if(($before.$key -join '|') -cne ($capture[$key] -join '|')){throw 'OFFSET_PERSISTENCE_MISMATCH'}}
        [IO.File]::WriteAllText((Join-Path $target ($Snapshot+'-after.json')),($capture|ConvertTo-Json -Depth 5),(New-Object Text.UTF8Encoding($false)))
        Write-Output 'PASS: same Kafka volume, KRaft metadata, original synthetic messages and exact end/committed offsets after resume'
    }
}catch{
    $code=$_.Exception.Message;if($code -notmatch '^[A-Z0-9_]+$'){$code='SAFE_DIAGNOSTIC_ONLY'}
    Write-Output "BLOCKED/FAIL: Kafka persistence $code line=$($_.InvocationInfo.ScriptLineNumber)";exit 2
}
