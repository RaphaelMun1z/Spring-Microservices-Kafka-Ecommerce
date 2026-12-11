<#
.SYNOPSIS
    Valida o algoritmo Round Robin entre três réplicas
    do Order Service.

.DESCRIPTION
    Desativa temporariamente os HPAs do Gateway e Order.

    Configura:
        - Uma réplica do API Gateway.
        - Três réplicas do Order Service.

    Executa 30 requisições sequenciais e verifica se
    seguem um ciclo de três Pods distintos:

        A -> B -> C -> A -> B -> C ...

    Restaura as configurações originais ao finalizar.
#>

. "$PSScriptRoot/common.ps1"

$resultsDir = Initialize-Experiment -Name 'round-robin'

Backup-Cluster

try {
    Prepare-Cluster

    Set-Replicas `
        -Component 'order-service' `
        -Replicas 3

    Wait-OrderDiscovery -Replicas 3 |
        Out-Host

    Write-Host ""
    Write-Host '=== TESTE DE ROUND ROBIN ===' `
        -ForegroundColor Cyan

    $process = Start-Process k6 -ArgumentList @(
        'run',
        '--quiet',
        '-e',
        "`"BASE_URL=$baseUrl`"",
        '-e',
        'MODE=cycle',
        "--summary-export=`"$resultsDir/cycle.json`"",
        "`"$testScript`""
    ) -PassThru -Wait -WindowStyle Hidden `
        -RedirectStandardOutput "$resultsDir/cycle.out" `
        -RedirectStandardError "$resultsDir/cycle.log"

    # Apresenta a sequência das requisições.
    Get-Content "$resultsDir/cycle.log" -Encoding UTF8 |
        Out-Host

    # Apresenta os resultados do k6.
    Get-Content "$resultsDir/cycle.out" -Encoding UTF8 |
        Out-Host

    if ($process.ExitCode -ne 0) {
        throw 'Round Robin reprovado. Consulte os logs.'
    }

    Write-Host '[OK] Round Robin aprovado: 30 requisicoes.' `
        -ForegroundColor Green
}
finally {
    Restore-Cluster
}