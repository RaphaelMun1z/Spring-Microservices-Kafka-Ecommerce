<#
.SYNOPSIS
    Avalia a continuidade do atendimento durante a remoção
    de uma instância do Order Service.

.DESCRIPTION
    Configura um Gateway e três réplicas do Order Service.

    Executa 20 requisições por segundo durante 120 segundos.
    Após 15 segundos, remove uma das réplicas.

    Durante o experimento, verifica:
        - Atendimento pelos Pods sobreviventes.
        - Criação de uma réplica substituta.
        - Tempo aproximado de recuperação.
        - Quantidade de erros.
        - Latência média e P95.
        - Respostas tardias.

    A remoção utiliza a exclusão normal de um Pod,
    não representando necessariamente uma pane abrupta.

    Restaura as configurações originais ao finalizar.
#>

. "$PSScriptRoot/common.ps1"

$resultsDir = Initialize-Experiment -Name 'failure'

$load = $null

Backup-Cluster


# ============================================================
# PREPARAÇÃO E SIMULAÇÃO DA FALHA
# ============================================================

try {
    Prepare-Cluster

    Set-Replicas `
        -Component 'order-service' `
        -Replicas 3

    $initialPods = @(
        Wait-OrderDiscovery -Replicas 3
    )

    Invoke-Warmup

    # Seleciona o Pod que será removido.
    $victim = $initialPods[0]

    $survivors = @(
        $initialPods |
            Where-Object { $_ -ne $victim }
    )

    Write-Host ""
    Write-Host '=== TESTE DE TOLERANCIA A FALHAS ===' `
        -ForegroundColor Cyan

    Write-Host "Pod selecionado: $victim"

    # Inicia a carga permitindo registrar falhas HTTP.
    $load = Start-LoadTest `
        -Identifier 'Fail' `
        -Duration '120s' `
        -AllowFailures

    Start-Sleep -Seconds 15

    if ($load.HasExited) {
        throw 'k6 encerrou antes da simulacao de falha.'
    }

    # Registra o instante em que a exclusão é solicitada.
    $removedAt = [DateTimeOffset]::Now

    "$($removedAt.ToString('o')) delete $victim" |
        Set-Content "$resultsDir/failure.txt"

    Write-Host "Removendo Pod: $victim" `
        -ForegroundColor Yellow

    Invoke-Kubectl delete pod $victim --wait=false |
        Out-Host

    $offlineAt = $null
    $restoredAt = $null
    $replacement = $null


    # --------------------------------------------------------
    # Monitoramento dos endpoints durante a recuperação
    # --------------------------------------------------------

    while (-not $load.HasExited) {

        $members = @(Get-ReadyPods)
        $now = [DateTimeOffset]::Now

        "$($now.ToString('o')) $($members -join ',')" |
            Add-Content "$resultsDir/failure.txt"

        # Identifica quando o Pod removido deixa de estar pronto.
        if (-not $offlineAt -and $victim -notin $members) {
            $offlineAt = $now
        }

        # Identifica os Pods que não existiam anteriormente.
        $newPods = @(
            $members |
                Where-Object { $_ -notin $initialPods }
        )

        # Confirma a recuperação das três réplicas.
        if (
            $offlineAt -and
            -not $restoredAt -and
            $members.Count -eq 3 -and
            $newPods.Count -eq 1 -and
            @(
                $survivors |
                    Where-Object { $_ -notin $members }
            ).Count -eq 0
        ) {
            $restoredAt = $now
            $replacement = $newPods[0]

            Write-Host "[OK] Replica substituta: $replacement" `
                -ForegroundColor Green
        }

        Start-Sleep -Seconds 2

        $load.Refresh()
    }

    $exitCode = Wait-LoadExit -Process $load

    if ($exitCode -ne 0) {
        throw 'k6 encerrou com erro; consulte errFail.txt.'
    }

    Invoke-Kubectl rollout status deployment/order-service `
        --timeout=6m | Out-Host
}
finally {
    try {
        Stop-LoadTest -Process $load
    }
    finally {
        Restore-Cluster
    }
}


# ============================================================
# ANÁLISE DA RECUPERAÇÃO
# ============================================================

if (-not $restoredAt) {
    throw 'Recuperacao nao observada durante o teste. Consulte failure.txt.'
}

$latencies = New-Object 'System.Collections.Generic.List[double]'

$errors = 0
$lateResponses = 0
$seen = @{}
$replacementSeen = $false


# Analisa as métricas registradas durante o experimento.
Get-MetricPoints `
    -Path "$resultsDir/loadFail.json" `
    -Pattern 'http_req_duration|http_req_failed|pod_responses' |
    ForEach-Object {

        $time = [DateTimeOffset]::Parse($_.data.time)

        # Métricas da janela de recuperação.
        if (
            $time -ge $removedAt -and
            $time -lt $restoredAt
        ) {

            if ($_.metric -eq 'http_req_duration') {
                $latencies.Add([double]$_.data.value)
            }

            if ($_.metric -eq 'http_req_failed') {
                $errors += $_.data.value
            }
        }

        # Identifica quais Pods continuaram atendendo.
        if (
            $_.metric -eq 'pod_responses' -and
            $time -ge $offlineAt
        ) {

            $pod = $_.data.tags.pod

            if ($pod -eq $victim) {
                $lateResponses++
            }

            if (
                $time -lt $restoredAt -and
                $pod -in $survivors
            ) {
                $seen[$pod] = $true
            }

            if ($pod -eq $replacement) {
                $replacementSeen = $true
            }
        }
    }


# ============================================================
# CÁLCULO DAS MÉTRICAS
# ============================================================

$sorted = @($latencies | Sort-Object)

$average = $null
$p95 = $null

if ($sorted.Count) {

    $average = [Math]::Round(
        ($sorted | Measure-Object -Average).Average, 2
    )

    $p95Index = [int][Math]::Ceiling(
        $sorted.Count * 0.95
    ) - 1

    $p95 = [Math]::Round(
        $sorted[$p95Index], 2
    )
}

$summary = (
    Get-Content "$resultsDir/summaryFail.json" -Raw |
        ConvertFrom-Json
).metrics

$result = [PSCustomObject]@{

    PodRemovido = $victim

    PodSubstituto = $replacement

    RecuperacaoSegundos = [Math]::Round(
        ($restoredAt - $removedAt).TotalSeconds, 2
    )

    RequisicoesNaJanela = $sorted.Count

    ErrosNaJanela = $errors

    MediaMs = $average

    P95Ms = $p95

    IteracoesDescartadasTotal = [int]$summary.dropped_iterations.count

    RespostasTardias = $lateResponses

    SobreviventesAtenderam = (
        $seen.Count -eq $survivors.Count
    )

    SubstitutoAtendeu = $replacementSeen
}


# ============================================================
# APRESENTAÇÃO E EXPORTAÇÃO
# ============================================================

$result |
    Export-Csv "$resultsDir/failure.csv" `
        -NoTypeInformation -Encoding utf8

Write-Host ""
Write-Host '=== RESULTADOS DE TOLERANCIA A FALHAS ===' `
    -ForegroundColor Cyan

$result | Format-List | Out-Host

if (
    -not $result.SobreviventesAtenderam -or
    -not $replacementSeen -or
    -not $sorted.Count
) {
    Write-Warning 'Evidencia insuficiente de continuidade na janela observada.'
}

if ($lateResponses) {
    Write-Warning 'Respostas tardias podem incluir requisicoes em andamento antes da exclusao.'
}

Write-Host "Resultados: $resultsDir"