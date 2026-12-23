<#
.SYNOPSIS
    Executa o aceite integrado Ory/BFF do Compose local e grava as evidencias.
.DESCRIPTION
    Reconstroi as imagens em sequencia, executa os smokes reais e restaura a
    lista de clientes e o timeout originais. Requer Docker Desktop e Python 3.
    O resultado PASS exige sucesso de todos os cenarios e da restauracao.
    PendingOnly reutiliza imagens existentes e executa checkout, refresh e
    expiracao, quando os demais cenarios ja tiverem evidencia valida.
#>
param([switch]$PendingOnly)
$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$results = Join-Path $root 'tests/results'
New-Item -ItemType Directory -Path $results -Force | Out-Null
$log = Join-Path $results ("ory-bff-integrated-$(Get-Date -Format 'yyyyMMdd-HHmmss')-$([guid]::NewGuid().ToString('N').Substring(0, 8)).log")
$compose = @('compose', '--project-name', 'ecommerce', '-f', 'compose.yaml', '-f', 'compose.identity.yaml',
    '--profile', 'apps', '--profile', 'identity', '--profile', 'bff')
$failures = [Collections.Generic.List[string]]::new()
$savedEnvironment = @{}
foreach ($name in @('CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS', 'BFF_SESSION_TIMEOUT', 'PYTHONUTF8', 'PYTHONIOENCODING', 'PYTHONOPTIMIZE')) {
    $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
$savedConsoleEncoding = [Console]::OutputEncoding
$configurationChanged = $false

function Write-Evidence([string]$Message) {
    Write-Host $Message
    Add-Content -LiteralPath $log -Value $Message -Encoding UTF8 -ErrorAction Stop
}

function Invoke-EvidenceCommand([string]$Name, [string]$Executable, [string[]]$Arguments) {
    Write-Evidence "`nSTART $Name $(Get-Date -Format o)"
    # Windows PowerShell pode representar stderr nativo como ErrorRecord.
    # Registre todas as linhas e use o exit code efetivo do processo.
    $ErrorActionPreference = 'Continue'
    & $Executable @Arguments 2>&1 | ForEach-Object { Write-Evidence ([string]$_) }
    $code = $LASTEXITCODE
    Write-Evidence "EXIT $Name $code"
    if ($code -ne 0) { throw "$Name retornou codigo $code." }
}

function Invoke-Smoke([string]$Name, [string[]]$Arguments) {
    try {
        Invoke-EvidenceCommand $Name 'python' (@('-u') + $Arguments)
    } catch {
        $failures.Add($Name)
        Write-Evidence "FAIL $Name - $($_.Exception.Message)"
    }
}

function Wait-BackendReadiness {
    foreach ($url in @('http://127.0.0.1:8765/actuator/health/readiness', 'http://127.0.0.1:8500/actuator/health/readiness')) {
        $deadline = [DateTime]::UtcNow.AddSeconds(120)
        do {
            try {
                $response = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 5
                if ($response.StatusCode -eq 200) {
                    Write-Evidence "HTTP 200 $url"
                    break
                }
            } catch {
                if ([DateTime]::UtcNow -ge $deadline) { throw "Readiness indisponivel: $url" }
            }
            if ([DateTime]::UtcNow -ge $deadline) { throw "Readiness indisponivel: $url" }
            Start-Sleep -Seconds 2
        } while ($true)
    }
}

Push-Location $root
try {
    [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
    $env:PYTHONUTF8 = '1'
    $env:PYTHONIOENCODING = 'utf-8'
    $env:PYTHONOPTIMIZE = '0'
    Write-Evidence "Ory/BFF integrated acceptance $(Get-Date -Format o)"
    if ($PendingOnly) { Write-Evidence 'MODE=pending-only (checkout, refresh, cliente adicional, expiry)' }
    else { Write-Evidence 'MODE=full' }
    Write-Evidence "Evidence: $log"
    Get-Command docker, python, powershell.exe -ErrorAction Stop | Out-Null
    Invoke-EvidenceCommand 'docker-engine' 'docker' @('version', '--format', '{{.Server.Version}}')
    Invoke-EvidenceCommand 'python-version' 'python' @('--version')

    # Preserve tambem clientes definidos pelo .env quando nao houver override no shell.
    $previousClients = $env:CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS
    if (Test-Path -LiteralPath '.env') {
        Write-Evidence 'Consultando a lista efetiva de clientes no Compose.'
        $configJson = & docker @compose config --format json
        if ($LASTEXITCODE -ne 0) { throw 'Falha ao consultar o Compose local.' }
        $config = ($configJson | Out-String) | ConvertFrom-Json
        $previousClients = $config.services.bff.environment.CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS
    }
    $fixture = "bff-buyer-validation-$([guid]::NewGuid().ToString('N'))"
    $env:CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS = (@($previousClients, $fixture) | Where-Object { $_ }) -join ','
    $env:BFF_SESSION_TIMEOUT = '30m'
    $configurationChanged = $true
    Write-Evidence "Fixture OAuth: $fixture"

    # Execute em outro processo para capturar stdout/stderr nativos sem alterar
    # a politica de erros do bootstrap e propagar seu codigo de saida.
    $bootstrap = if ($PendingOnly) { '& ./scripts/start-dev.ps1 -Bff' }
        else { "& ./scripts/start-dev.ps1 -Bff -BuildServices @('api-gateway', 'order-service', 'inventory-service', 'payment-service', 'customer-service', 'product-service', 'bff')" }
    Invoke-EvidenceCommand 'bootstrap-protected' 'powershell.exe' @('-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-Command', $bootstrap)

    Invoke-Smoke 'checkout-refresh-logout' @('tests/scripts/bff-smoke.py', '--refresh', '--additional-buyer-client', $fixture, '--ready-timeout', '120')
    if (-not $PendingOnly) {
        Invoke-Smoke 'provider-revocation' @('tests/scripts/bff-smoke.py', '--provider-revocation', '--ready-timeout', '120')
        Invoke-Smoke 'recovery-mfa' @('tests/scripts/identity-smoke.py', '--ready-timeout', '120')
    }

    $env:BFF_SESSION_TIMEOUT = '1m'
    Invoke-EvidenceCommand 'configure-session-expiry' 'docker' ($compose + @('up', '-d', '--no-build', '--no-deps', 'bff'))
    Invoke-Smoke 'session-expiry' @('tests/scripts/bff-smoke.py', '--session-expiry', '--ready-timeout', '120')
} catch {
    $failures.Add('setup-or-execution')
    Write-Evidence "FAIL setup-or-execution - $($_.Exception.Message)"
} finally {
    foreach ($name in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
    }
    if ($configurationChanged) {
        try {
            Invoke-EvidenceCommand 'restore-protected-configuration' 'powershell.exe' @('-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-Command', '& ./scripts/start-dev.ps1 -Bff')
            Wait-BackendReadiness
            Invoke-EvidenceCommand 'final-compose-status' 'docker' ($compose + @('ps', '-a'))
        } catch {
            $failures.Add('restore-protected-configuration')
            Write-Evidence "FAIL restore-protected-configuration - $($_.Exception.Message)"
        }
    }
    [Console]::OutputEncoding = $savedConsoleEncoding
    Pop-Location
}

if ($failures.Count -gt 0) {
    Write-Evidence "RESULT=FAIL ($($failures -join ', '))"
    Write-Evidence "Evidence: $log"
    exit 1
}
if ($PendingOnly) { Write-Evidence 'RESULT=PASS (pending-only)' }
else { Write-Evidence 'RESULT=PASS' }
Write-Evidence "Evidence: $log"
exit 0
