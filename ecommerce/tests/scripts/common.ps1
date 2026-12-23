<#
.SYNOPSIS
    Funções compartilhadas pelos três experimentos.

.DESCRIPTION
    Centraliza configurações, backup e restauração dos HPAs,
    escala manual, endpoints disponíveis e execução do k6.

    Não executa testes sozinho.
#>

$ErrorActionPreference = 'Stop'

# Configurações gerais
$namespace = if ($env:K8S_NAMESPACE) { $env:K8S_NAMESPACE } else { 'default' }

$baseUrl = if ($env:BASE_URL) {
    $env:BASE_URL.TrimEnd('/')
} else {
    'http://127.0.0.1:8765'
}

$testsDir = Split-Path $PSScriptRoot -Parent
$testScript = Join-Path $testsDir 'k6/replicas-test.js'

$components = @('api-gateway', 'order-service')
$originalReplicas = @{}
$script:kubeContext = $null


# Executa comandos Kubernetes e verifica erros.
function Invoke-Kubectl {
    if (-not $script:kubeContext) { throw 'Confirme o contexto local antes do experimento.' }
    $result = & kubectl --context $script:kubeContext -n $namespace @args

    if ($LASTEXITCODE -ne 0) {
        throw "Falha: kubectl $args"
    }

    return $result
}


# Verifica os requisitos e cria a pasta de resultados.
function Initialize-Experiment {
    param([string]$Name)

    $script:kubeContext = $null
    foreach ($command in @('kubectl', 'k6')) {
        Get-Command $command -ErrorAction Stop | Out-Null
    }

    if (-not (Test-Path $testScript)) {
        throw "Arquivo ausente: $testScript"
    }

    $context = & kubectl config current-context
    if ($LASTEXITCODE -ne 0 -or -not $context) { throw "Não foi possível confirmar o contexto." }
    $context = $context.Trim()
    if ($context -notin @('minikube', 'ecommerce-local')) {
        throw "Experimentos de escala/falha restritos aos contextos minikube e ecommerce-local (atual: $context)."
    }
    $script:kubeContext = $context
    Write-Host "Contexto: $context"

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

        $hpaJson = Invoke-Kubectl get hpa $component --ignore-not-found -o json
        if (-not $hpaJson) {
            continue
        }
        $hpa = $hpaJson | ConvertFrom-Json
        if ($hpa.kind -ne 'HorizontalPodAutoscaler') {
            continue
        }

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

    if (Test-Path (Join-Path $resultsDir "$Component.json")) {
        $patch = '{"spec":{"minReplicas":' + $Replicas + ',"maxReplicas":' + $Replicas + '}}'
        $patchPath = Join-Path $resultsDir "$Component-patch.json"
        Set-Content -LiteralPath $patchPath -Value $patch -Encoding ascii
        Invoke-Kubectl patch hpa $Component --type=merge --patch-file $patchPath | Out-Host
    }

    Invoke-Kubectl scale "deployment/$Component" `
        "--replicas=$Replicas" | Out-Host

    Invoke-Kubectl rollout status "deployment/$Component" `
        --timeout=6m | Out-Host
}


# Fixa um único Gateway e ajusta temporariamente seu HPA, se existir.
function Prepare-Cluster {
    Set-Replicas -Component 'api-gateway' -Replicas 1
}


# Restaura as configurações anteriores ao experimento.
function Restore-Cluster {
    $problems = @()

    foreach ($component in $components) {

        try {
            $backup = Join-Path $resultsDir "$component.json"
            if (Test-Path $backup) {
                $hpa = Get-Content -Raw $backup | ConvertFrom-Json
                $patch = @{ spec = @{ minReplicas = $hpa.spec.minReplicas; maxReplicas = $hpa.spec.maxReplicas } } |
                    ConvertTo-Json -Depth 4 -Compress
                $patchPath = Join-Path $resultsDir "$component-restore.json"
                Set-Content -LiteralPath $patchPath -Value $patch -Encoding ascii
                Invoke-Kubectl patch hpa $component --type=merge --patch-file $patchPath | Out-Host
            }
        }
        catch {
            $problems += "HPA de ${component}: $_"
        }

        try {
            Invoke-Kubectl scale "deployment/$component" `
                "--replicas=$($originalReplicas[$component])" | Out-Host
        }
        catch {
            $problems += "Escala de ${component}: $_"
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
        -l kubernetes.io/service-name=order-service-http `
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


# Aguarda endpoints Ready e uma resposta do Gateway.
function Wait-OrderEndpoints {
    param([int]$Replicas)

    for ($ii = 0; $ii -lt 60; $ii++) {
        $expected = @(Get-ReadyPods)
        if ($expected.Count -eq $Replicas) {
            try {
                $pod = ([string](Invoke-RestMethod "$baseUrl/api/orders/instance" -TimeoutSec 3)).Trim()
                if ($pod -in $expected) {
                    return $expected
                }
            } catch {
                # Aguarda propagação da rota e dos endpoints.
            }
        }
        Start-Sleep -Seconds 1
    }
    throw 'Endpoints ou rota HTTP indisponíveis.'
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
