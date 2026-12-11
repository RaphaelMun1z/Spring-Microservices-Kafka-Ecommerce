<#
.SYNOPSIS
    Compara throughput e latência com uma, duas e três
    réplicas do Order Service.

.DESCRIPTION
    Configura uma única instância do Gateway e desativa
    temporariamente os HPAs envolvidos.

    Para cada quantidade de réplicas:
        - Realiza um aquecimento de 15 segundos.
        - Executa 60 segundos de carga a 20 req/s.
        - Coleta throughput, latência e erros.
        - Registra a distribuição das requisições.
        - Coleta uma amostra de CPU e memória.

    Restaura o cluster, apresenta os resultados em tabelas
    e remove os arquivos auxiliares após o sucesso do teste.

    A carga fixa não mede a capacidade máxima do sistema.
#>

. "$PSScriptRoot/common.ps1"

$resultsDir = Initialize-Experiment -Name 'performance'

$replicaCounts = @(1, 2, 3)
$load = $null

Backup-Cluster


# ============================================================
# EXECUÇÃO DOS EXPERIMENTOS
# ============================================================

try {
    Prepare-Cluster

    foreach ($replicas in $replicaCounts) {

        Write-Host ""
        Write-Host "=== CENARIO: $replicas REPLICA(S) ===" `
            -ForegroundColor Cyan

        Set-Replicas `
            -Component 'order-service' `
            -Replicas $replicas

        Wait-OrderDiscovery -Replicas $replicas |
            Out-Host

        Invoke-Warmup

        Write-Host '  Medicao: 60 segundos a 20 req/s.'

        $load = Start-LoadTest `
            -Identifier "$replicas" `
            -Duration '60s'

        # Coleta os recursos na metade do teste.
        Start-Sleep -Seconds 30

        $sample = & kubectl -n $namespace top pods `
            -l app=order-service --no-headers

        $sampleCode = $LASTEXITCODE

        if ($sampleCode -eq 0) {

            $sample |
                Set-Content "$resultsDir/cpu$replicas.txt" `
                    -Encoding utf8

        } else {

            Write-Warning 'Amostra de recursos indisponivel.'

            'INDISPONIVEL' |
                Set-Content "$resultsDir/cpu$replicas.txt"
        }

        Write-Host '  Amostra coletada; aguardando conclusao do k6.'

        $exitCode = Wait-LoadExit -Process $load

        if ($exitCode -ne 0) {
            throw "Teste com $replicas replica(s) reprovado (k6: $exitCode). Consulte os logs."
        }

        Write-Host '  [OK] Medicao concluida.' `
            -ForegroundColor Green
    }
}
finally {
    try {
        Stop-LoadTest -Process $load
    }
    finally {
        Restore-Cluster
    }
}

Write-Host '[OK] Cluster restaurado.' -ForegroundColor Green


# ============================================================
# CONSOLIDAÇÃO DOS RESULTADOS
# ============================================================

$distributionRows = @()
$resourceRows = @()
$resourcesComplete = $true

$results = foreach ($replicas in $replicaCounts) {

    # Carrega o resumo das métricas do k6.
    $metrics = (
        Get-Content "$resultsDir/summary$replicas.json" -Raw |
            ConvertFrom-Json
    ).metrics


    # --------------------------------------------------------
    # Distribuição das requisições entre os Pods
    # --------------------------------------------------------

    $distribution = @(
        Get-MetricPoints `
            -Path "$resultsDir/load$replicas.json" `
            -Pattern 'pod_responses' |
            Group-Object { $_.data.tags.pod }
    )

    if ($distribution.Count -ne $replicas) {
        throw "Distribuicao inesperada com $replicas replicas."
    }

    $total = (
        $distribution | Measure-Object Count -Sum
    ).Sum

    foreach ($pod in $distribution) {

        $distributionRows += [PSCustomObject]@{
            Replicas    = $replicas
            Pod         = $pod.Name
            Requisicoes = $pod.Count
            Percentual  = [Math]::Round(
                100 * $pod.Count / $total, 2
            )
        }
    }


    # --------------------------------------------------------
    # Consumo de CPU e memória
    # --------------------------------------------------------

    $sampleCount = 0

    foreach ($line in (
        Get-Content "$resultsDir/cpu$replicas.txt"
    )) {

        if ($line -match '^\s*(order-service-\S+)\s+(\S+)\s+(\S+)\s*$') {

            $resourceRows += [PSCustomObject]@{
                Replicas = $replicas
                Pod      = $Matches[1]
                CPU      = $Matches[2]
                Memoria  = $Matches[3]
            }

            $sampleCount++
        }
    }

    if ($sampleCount -ne $replicas) {

        $resourcesComplete = $false

        $resourceRows += [PSCustomObject]@{
            Replicas = $replicas
            Pod      = 'Amostra incompleta'
            CPU      = ''
            Memoria  = ''
        }
    }


    # --------------------------------------------------------
    # Métricas de desempenho
    # --------------------------------------------------------

    [PSCustomObject]@{
        Replicas    = $replicas
        Requisicoes = $metrics.http_reqs.count

        'Req/s' = [Math]::Round(
            $metrics.http_reqs.rate, 2
        )

        'Media (ms)' = [Math]::Round(
            $metrics.http_req_duration.avg, 2
        )

        'P95 (ms)' = [Math]::Round(
            $metrics.http_req_duration.'p(95)', 2
        )

        'Erros (%)' = [Math]::Round(
            100 * $metrics.http_req_failed.value, 2
        )

        Descartadas = [int]$metrics.dropped_iterations.count
    }
}


# ============================================================
# EXPORTAÇÃO DOS RESULTADOS
# ============================================================

$results |
    Export-Csv "$resultsDir/performance.csv" `
        -NoTypeInformation -Encoding utf8

$distributionRows |
    Export-Csv "$resultsDir/distribution.csv" `
        -NoTypeInformation -Encoding utf8

$resourceRows |
    Export-Csv "$resultsDir/resources.csv" `
        -NoTypeInformation -Encoding utf8


# ============================================================
# APRESENTAÇÃO DOS RESULTADOS
# ============================================================

Write-Host ""
Write-Host '=== RESULTADOS DE DESEMPENHO ===' `
    -ForegroundColor Cyan

$results |
    Format-Table -AutoSize |
    Out-Host


Write-Host '=== DISTRIBUICAO POR POD ===' `
    -ForegroundColor Cyan

$distributionRows |
    Format-Table -AutoSize |
    Out-Host


Write-Host '=== CONSUMO DE RECURSOS POR CENARIO ===' `
    -ForegroundColor Cyan

# Consolida o consumo de recursos por quantidade de réplicas.
$resourceSummary = foreach ($replicas in $replicaCounts) {

    $pods = @(
        $resourceRows | Where-Object {
            $_.Replicas -eq $replicas -and
            $_.CPU -match '^\d+m$' -and
            $_.Memoria -match '^\d+Mi$'
        }
    )

    # Verifica se todos os Pods possuem métricas disponíveis.
    if ($pods.Count -ne $replicas) {
        [PSCustomObject]@{
            Replicas             = $replicas
            'CPU Total (m)'      = 'N/D'
            'Memoria Total (Mi)' = 'N/D'
            'Memoria Media (Mi)' = 'N/D'
        }

        continue
    }

    # Soma o consumo de CPU dos Pods.
    $totalCpu = (
        $pods | ForEach-Object {
            [double]($_.CPU -replace 'm$', '')
        } | Measure-Object -Sum
    ).Sum

    # Soma o consumo de memória dos Pods.
    $totalMemory = (
        $pods | ForEach-Object {
            [double]($_.Memoria -replace 'Mi$', '')
        } | Measure-Object -Sum
    ).Sum

    [PSCustomObject]@{
        Replicas             = $replicas
        'CPU Total (m)'      = $totalCpu
        'Memoria Total (Mi)' = $totalMemory
        'Memoria Media (Mi)' = [Math]::Round(
            $totalMemory / $replicas, 2
        )
    }
}

# Apresenta os resultados consolidados.
$resourceSummary |
    Format-Table -AutoSize |
    Out-Host

# Exporta o resumo para CSV.
$resourceSummary |
    Export-Csv "$resultsDir/resources-summary.csv" `
        -NoTypeInformation -Encoding utf8


# ============================================================
# LIMPEZA DOS ARQUIVOS AUXILIARES
# ============================================================

# Remove os arquivos temporários somente após a restauração
# do cluster e a consolidação bem-sucedida dos resultados.

if ($resourcesComplete) {

    $temporary = @(
        'api-gateway.json',
        'order-service.json'
    )

    foreach ($replicas in $replicaCounts) {

        $temporary += @(
            "cpu$replicas.txt",
            "load$replicas.json",
            "log$replicas.txt",
            "err$replicas.txt"
        )
    }

    $temporary += @(
        Get-ChildItem -LiteralPath $resultsDir `
            -Filter 'warmup-*.txt' -File |
            Select-Object -ExpandProperty Name
    )

    Remove-ExperimentArtifacts -Names $temporary

    Write-Host '[OK] Arquivos auxiliares removidos.' `
        -ForegroundColor Green

} else {

    Write-Warning 'Amostras de recursos incompletas; arquivos auxiliares preservados.'
}

Write-Host '[OK] Experimento concluido.' `
    -ForegroundColor Green

Write-Host "Resultados: $resultsDir"