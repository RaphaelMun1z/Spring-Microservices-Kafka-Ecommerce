$ErrorActionPreference = 'Stop'
function K {
    $result = & kubectl -n default @args
    if ($LASTEXITCODE) { throw "kubectl $args" }
    $result
}
$dir = Join-Path $env:TEMP ('rr-' + (Get-Date -Format yyyyMMddHHmmss))
New-Item -ItemType Directory $dir | Out-Null
Write-Output $dir
$scales = @{}
$base = if ($env:BASE_URL) { $env:BASE_URL.TrimEnd('/') } else { 'http://127.0.0.1:8765' }
Invoke-RestMethod "$base/api/gateway/instance" | Out-Host
$components = 'api-gateway','order-service'
foreach ($s in $components) {
    $scales[$s] = K get deploy $s -o jsonpath='{.spec.replicas}'
    $hpa = K get hpa $s -o json | ConvertFrom-Json
    foreach ($key in 'uid','resourceVersion','generation','creationTimestamp','managedFields') { $hpa.metadata.PSObject.Properties.Remove($key) }
    $hpa.PSObject.Properties.Remove('status')
    $hpa | ConvertTo-Json -Depth 50 | Set-Content "$dir/$s.json" -Encoding utf8
}
try {
    K delete hpa api-gateway order-service
    K scale deploy/api-gateway --replicas=1
    K rollout status deploy/api-gateway --timeout=4m
    foreach ($n in 1,2,3) {
        K scale deploy/order-service "--replicas=$n"
        K rollout status deploy/order-service --timeout=6m
        $ready = @()
        for ($i=0;$i -lt 60;$i++) {
            $eps = K get endpointslice -l kubernetes.io/service-name=order-service -o json | ConvertFrom-Json
            $ready = @($eps.items.endpoints | Where-Object {$_.conditions.ready -eq $true})
            if ($ready.Count -eq $n) { break }
            Start-Sleep 1
        }
        if ($ready.Count -ne $n) {throw "EndpointSlices: $($ready.Count)/$n"}
        # A publicação de Endpoints e a entrega dos eventos ao Gateway são assíncronas.
        $expected = @($ready | ForEach-Object { $_.targetRef.name })
        $stable = 0
        for ($i=0; $i -lt 60 -and $stable -lt 2*$n; $i++) {
            try {
                $pod = Invoke-RestMethod "$base/api/orders/instance" -TimeoutSec 3
                if ($pod -in $expected) { $stable++ } else { $stable = 0 }
            } catch { $stable = 0 }
            Start-Sleep 1
        }
        if ($stable -lt 2*$n) {throw "Gateway sem destinos estaveis na escala $n"}
        # Mesmo aquecimento por escala antes da janela de medição.
        k6 run --quiet -e "BASE_URL=$base" -e MODE=load -e DURATION=15s tests/k6/replicas-test.js
        if ($LASTEXITCODE) {throw "Falha no aquecimento com $n replicas"}
        if ($n -eq 3) {
            $cycleRun = Start-Process k6 -ArgumentList "run --quiet -e BASE_URL=$base tests/k6/replicas-test.js" -WindowStyle Hidden -PassThru -Wait -RedirectStandardOutput "$dir/cycle.out" -RedirectStandardError "$dir/cycle.log"
            if ($cycleRun.ExitCode) {throw "cycle: $dir/cycle.log"}
        }
        $load = Start-Process k6 -ArgumentList "run --quiet -e BASE_URL=$base -e MODE=load --summary-export=$dir/summary$n.json --out json=$dir/load$n.json tests/k6/replicas-test.js" -WindowStyle Hidden -PassThru -RedirectStandardOutput "$dir/log$n.txt" -RedirectStandardError "$dir/err$n.txt"
        Start-Sleep 30
        kubectl -n default top pods -l app=order-service | Out-File "$dir/cpu$n.txt"
        if ($LASTEXITCODE) { Write-Warning 'Metrics Server indisponivel nesta amostra.' }
        $load.WaitForExit()
        if ($load.ExitCode) {throw "load $n exit $($load.ExitCode)"}
        Write-Output "load $n complete"
    }
    $victim = $ready[0].targetRef.name
    $load = Start-Process k6 -ArgumentList "run --quiet -e BASE_URL=$base -e MODE=load -e DURATION=120s --summary-export=$dir/summaryFail.json --out json=$dir/fail.json tests/k6/replicas-test.js" -WindowStyle Hidden -PassThru -RedirectStandardOutput "$dir/logFail.txt" -RedirectStandardError "$dir/errFail.txt"
    Start-Sleep 15
    "$(Get-Date -Format o) delete $victim" | Set-Content "$dir/failure.txt"
    K delete pod $victim --wait=false
    while (-not $load.HasExited) {
        $eps = K get endpointslice -l kubernetes.io/service-name=order-service -o json | ConvertFrom-Json
        $names = ($eps.items.endpoints | Where-Object {$_.conditions.ready} | ForEach-Object {$_.targetRef.name}) -join ','
        "$(Get-Date -Format o) $names" | Add-Content "$dir/failure.txt"
        Start-Sleep 2
    }
    K rollout status deploy/order-service --timeout=6m
    if (-not (Test-Path "$dir/summaryFail.json")) { throw "Sem resumo k6 em $dir" }
} finally {

    foreach ($s in $components) {
        & kubectl -n default scale "deployment/$s" "--replicas=$($scales[$s])"
        & kubectl -n default apply -f "$dir/$s.json"
    }
    foreach ($s in $components) {
        K get hpa $s
        K rollout status "deployment/$s" --timeout=6m
    }
}

# A análise ocorre após restaurar o cluster para não interferir nas medições.
foreach ($n in 1,2,3) {
    $metrics = (Get-Content "$dir/summary$n.json" -Raw | ConvertFrom-Json).metrics
    $pods = @(Get-Content "$dir/load$n.json" | Select-String '"metric":"pod_responses"' |
        ForEach-Object { $_.Line | ConvertFrom-Json } | Where-Object type -eq Point |
        Group-Object { $_.data.tags.pod })
    $pods | Select-Object Name,Count | Format-Table
    if ($pods.Count -ne $n) { throw "Distribuicao inesperada com $n replicas" }
    Write-Output ("{0} replicas: {1} GET, {2:N2} req/s, media {3:N2} ms, P95 {4:N2} ms, {5:P2} erros" -f
        $n,$metrics.http_reqs.count,$metrics.http_reqs.rate,$metrics.http_req_duration.avg,
        $metrics.http_req_duration.'p(95)',$metrics.http_req_failed.value)
}

$observations = Get-Content "$dir/failure.txt"
$removedAt,$action,$victim = $observations[0] -split ' '
$removedAt = [DateTimeOffset]::Parse($removedAt)
$offlineAt = $null
$restoredAt = $null
foreach ($line in $observations | Select-Object -Skip 1) {
    $time,$names = $line -split ' ',2
    $members = $names -split ','
    if (!$offlineAt -and $members.Count -eq 2 -and $victim -notin $members) {
        $offlineAt = [DateTimeOffset]::Parse($time)
        $survivors = $members
    }
    if ($offlineAt -and $members.Count -eq 3 -and $victim -notin $members) {
        $restoredAt = [DateTimeOffset]::Parse($time)
        break
    }
}
if (!$restoredAt) { throw 'Amostras de EndpointSlice insuficientes para verificar a recuperacao.' }

$latencies = @()
$errors = 0
$seen = @{}
$replacementSeen = $false
Get-Content "$dir/fail.json" | Select-String '"metric":"(http_req_duration|http_req_failed|pod_responses)"' |
    ForEach-Object {
        $row = $_.Line | ConvertFrom-Json
        if ($row.type -eq 'Point') {
            $time = [DateTimeOffset]::Parse($row.data.time)
            if ($time -ge $removedAt -and $time -lt $restoredAt) {
                if ($row.metric -eq 'http_req_duration') { $latencies += $row.data.value }
                if ($row.metric -eq 'http_req_failed') { $errors += $row.data.value }
            }
            if ($time -ge $offlineAt -and $row.metric -eq 'pod_responses') {
                $pod = $row.data.tags.pod
                if ($pod -eq $victim) { throw "Resposta tardia de $pod em $time; inspecione as amostras." }
                if ($time -lt $restoredAt) { $seen[$pod] = $true }
                if ($pod -notin $survivors) { $replacementSeen = $true }
            }
        }
    }
foreach ($pod in $survivors) {
    if (!$seen.ContainsKey($pod)) { throw "Sem resposta de $pod durante a interrupcao." }
}
if (!$replacementSeen -or !$latencies.Count) { throw 'Faltam respostas na janela de falha ou do substituto.' }
$sorted = @($latencies | Sort-Object)
$p95 = $sorted[[int][Math]::Ceiling($sorted.Count * 0.95) - 1]
Write-Output ("Janela de falha: {0:N2} s, {1} GET, {2} erros, media {3:N2} ms, P95 {4:N2} ms" -f
    ($restoredAt-$removedAt).TotalSeconds,$latencies.Count,$errors,($latencies | Measure-Object -Average).Average,$p95)
