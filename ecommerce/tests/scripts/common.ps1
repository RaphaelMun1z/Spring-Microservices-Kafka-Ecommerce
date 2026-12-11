<#
.SYNOPSIS
    Funções compartilhadas pelos três experimentos.

.DESCRIPTION
    Centraliza configurações, backup e restauração dos HPAs,
    escala manual, descoberta de endpoints e execução do k6.

    Não executa testes sozinho.
#>

$ErrorActionPreference = 'Stop'

# Configurações gerais
$namespace = 'default'

$baseUrl = if ($env:BASE_URL) {
    $env:BASE_URL.TrimEnd('/')
} else {
    'http://127.0.0.1:8765'
}

$testsDir = Split-Path $PSScriptRoot -Parent
$testScript = Join-Path $testsDir 'k6/replicas-test.js'

$components = @('api-gateway', 'order-service')
$originalReplicas = @{}


# Executa comandos Kubernetes e verifica erros.
function Invoke-Kubectl {
    $result = & kubectl -n $namespace @args

    if ($LASTEXITCODE -ne 0) {
        throw "Falha: kubectl $args"
    }

    return $result
}


# Verifica os requisitos e cria a pasta de resultados.
function Initialize-Experiment {
    param([string]$Name)

    foreach ($command in @('kubectl', 'k6')) {
        Get-Command $command -ErrorAction Stop | Out-Null
    }

    if (-not (Test-Path $testScript)) {
        throw "Arquivo ausente: $testScript"
    }

    Write-Host "Contexto: $(Invoke-Kubectl config current-context)"

    Invoke-RestMethod `
        "$baseUrl/api/gateway/instance" `
        -TimeoutSec 10 | Out-Host

    $directory = Join-Path $testsDir (
        'results/' + $Name + '-' +
        (Get-Date -Format 'yyyyMMdd-HHmmss-fff')
    )

    New-Item -ItemType Directory `
        -Path $directory -Force | Out-Null

    Write-Host "Resultados: $directory"

    return $directory
}


# Salva a quantidade de réplicas e configurações dos HPAs.
function Backup-Cluster {
    foreach ($component in $components) {

        $originalReplicas[$component] = Invoke-Kubectl `
            get deployment $component `
            -o 'jsonpath={.spec.replicas}'

        $hpa = Invoke-Kubectl get hpa $component -o json |
            ConvertFrom-Json

        # Remove metadados gerados pelo Kubernetes.
        $fields = @(
            'uid',
            'resourceVersion',
            'generation',
            'creationTimestamp',
            'managedFields',
            'selfLink'
        )

        foreach ($field in $fields) {
            $hpa.metadata.PSObject.Properties.Remove($field)
        }

        $hpa.PSObject.Properties.Remove('status')

        $hpa |
            ConvertTo-Json -Depth 50 |
            Set-Content `
                (Join-Path $resultsDir "$component.json") `
                -Encoding utf8
    }
}


# Altera a quantidade de réplicas de um Deployment.
function Set-Replicas {
    param(
        [string]$Component,
        [int]$Replicas
    )

    Invoke-Kubectl scale "deployment/$Component" `
        "--replicas=$Replicas" | Out-Host

    Invoke-Kubectl rollout status "deployment/$Component" `
        --timeout=6m | Out-Host
}


# Desativa os HPAs relevantes e fixa um único Gateway.
function Prepare-Cluster {
    Invoke-Kubectl delete hpa api-gateway order-service |
        Out-Host

    Set-Replicas -Component 'api-gateway' -Replicas 1
}


# Restaura as configurações anteriores ao experimento.
function Restore-Cluster {
    $problems = @()

    foreach ($component in $components) {

        try {
            Invoke-Kubectl scale "deployment/$component" `
                "--replicas=$($originalReplicas[$component])" |
                Out-Host
        }
        catch {
            $problems += "Escala de ${component}: $_"
        }

        try {
            Invoke-Kubectl apply `
                -f (Join-Path $resultsDir "$component.json") |
                Out-Host
        }
        catch {
            $problems += "HPA de ${component}: $_"
        }
    }

    foreach ($component in $components) {
        try {
            Invoke-Kubectl rollout status `
                "deployment/$component" `
                --timeout=6m | Out-Host
        }
        catch {
            $problems += "Rollout de ${component}: $_"
        }
    }

    if ($problems.Count) {
        throw "Restauracao incompleta. Backups: $resultsDir. $($problems -join '; ')"
    }

    Invoke-Kubectl get hpa | Out-Host
}


# Consulta os Pods disponíveis do Order Service.
function Get-ReadyPods {

    $slices = Invoke-Kubectl get endpointslice `
        -l kubernetes.io/service-name=order-service `
        -o json | ConvertFrom-Json

    $slices.items.endpoints |
        Where-Object {
            $_.conditions.ready -eq $true -and
            $_.targetRef.name
        } |
        ForEach-Object {
            $_.targetRef.name
        } |
        Sort-Object -Unique
}


# Aguarda o Gateway reconhecer todas as réplicas esperadas.
function Wait-OrderDiscovery {
    param([int]$Replicas)

    $expected = @()

    for ($ii = 0; $ii -lt 60; $ii++) {

        $expected = @(Get-ReadyPods)

        if ($expected.Count -eq $Replicas) {
            break
        }

        Start-Sleep -Seconds 1
    }

    if ($expected.Count -ne $Replicas) {
        throw 'Quantidade incorreta de endpoints.'
    }

    $seen = @{}
    $stable = 0

    for ($ii = 0; $ii -lt 60; $ii++) {

        try {
            $pod = ([string](Invoke-RestMethod `
                "$baseUrl/api/orders/instance" `
                -TimeoutSec 3)).Trim()

            if ($pod -in $expected) {
                $seen[$pod] = $true
                $stable++
            } else {
                $seen.Clear()
                $stable = 0
            }
        }
        catch {
            $seen.Clear()
            $stable = 0
        }

        if (
            $seen.Count -eq $Replicas -and
            $stable -ge 2 * $Replicas
        ) {
            return $expected
        }

        Start-Sleep -Seconds 1
    }

    throw 'Gateway ainda nao reconheceu todos os destinos esperados.'
}


# Realiza o aquecimento antes da medição de desempenho.
function Invoke-Warmup {

    Write-Host '  Aquecimento (15 segundos)...'

    $warmupLog = Join-Path $resultsDir (
        'warmup-' +
        (Get-Date -Format 'HHmmssfff') +
        '.txt'
    )

    & k6 run --quiet `
        -e "BASE_URL=$baseUrl" `
        -e MODE=load `
        -e DURATION=15s `
        -e ALLOW_FAILURES=0 `
        $testScript |
        Out-File $warmupLog -Encoding utf8

    if ($LASTEXITCODE -ne 0) {
        throw "Falha no aquecimento. Consulte $warmupLog"
    }

    Write-Host '  [OK] Aquecimento concluido.' `
        -ForegroundColor Green
}


# Inicia o k6 em um processo separado.
function Start-LoadTest {
    param(
        [string]$Identifier,
        [string]$Duration,
        [switch]$AllowFailures
    )

    $allow = if ($AllowFailures) { '1' } else { '0' }

    $summary = Join-Path $resultsDir "summary$Identifier.json"
    $raw = Join-Path $resultsDir "load$Identifier.json"

    $process = Start-Process k6 -ArgumentList @(
        'run',
        '--quiet',
        '-e',
        "`"BASE_URL=$baseUrl`"",
        '-e',
        'MODE=load',
        '-e',
        "DURATION=$Duration",
        '-e',
        "ALLOW_FAILURES=$allow",
        "--summary-export=`"$summary`"",
        '--out',
        "`"json=$raw`"",
        "`"$testScript`""
    ) -PassThru -WindowStyle Hidden `
        -RedirectStandardOutput (
            Join-Path $resultsDir "log$Identifier.txt"
        ) `
        -RedirectStandardError (
            Join-Path $resultsDir "err$Identifier.txt"
        )

    # Mantém o handle aberto para consultar o ExitCode.
    $null = $process.Handle

    return $process
}


# Aguarda o encerramento do k6 e obtém o código de saída.
function Wait-LoadExit {
    param($Process)

    $Process.WaitForExit()
    $Process.Refresh()

    $code = $Process.ExitCode

    if ($null -eq $code) {
        throw 'Codigo de saida indisponivel. Logs preservados.'
    }

    return [int]$code
}


# Encerra um processo k6 ainda em execução.
function Stop-LoadTest {
    param($Process)

    if ($null -ne $Process -and -not $Process.HasExited) {

        Stop-Process -Id $Process.Id `
            -Force -ErrorAction SilentlyContinue

        $Process.WaitForExit()
    }
}


# Remove somente os arquivos auxiliares especificados.
function Remove-ExperimentArtifacts {
    param([string[]]$Names)

    foreach ($name in $Names) {

        $path = Join-Path $resultsDir $name

        if (Test-Path -LiteralPath $path -PathType Leaf) {
            Remove-Item -LiteralPath $path
        }
    }
}


# Extrai os registros das métricas dos arquivos JSON do k6.
function Get-MetricPoints {
    param(
        [string]$Path,
        [string]$Pattern
    )

    Get-Content $Path |
        Select-String ('"metric":"(' + $Pattern + ')"') |
        ForEach-Object {

            $row = $_.Line | ConvertFrom-Json

            if ($row.type -eq 'Point') {
                $row
            }
        }
}