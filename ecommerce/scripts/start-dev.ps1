<#
.SYNOPSIS
    Prepara e inicia o Compose local, reutilizando volumes e imagens.
.DESCRIPTION
    Por padrão inicia somente PostgreSQL e Kafka.
    Apps inicia os cinco serviços de negócio e Gateway. BuildServices solicita builds seletivos;
    imagens de aplicação ausentes também são construídas, uma por vez.
    Identity ativa o overlay Ory local. Bff ativa também as APIs protegidas e o BFF.
#>
param(
    [switch]$Apps,
    [ValidateSet('api-gateway', 'order-service', 'inventory-service', 'payment-service', 'customer-service', 'product-service', 'bff')]
    [string[]]$BuildServices = @(),
    [switch]$Identity,
    [switch]$Bff
)
$ErrorActionPreference = 'Stop'
if ($Bff) { $Apps = $true; $Identity = $true }
if ($BuildServices -contains 'bff' -and -not $Bff) { throw 'Use -Bff para construir o BFF.' }
if ($BuildServices.Count -gt 0 -and -not $Apps) {
    throw 'Use -Apps quando solicitar builds de aplicações.'
}

function Invoke-Docker([string[]]$Arguments) {
    & docker @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Docker retornou código $LASTEXITCODE. Verifique a mensagem anterior."
    }
}

function New-LocalSecret([int]$Bytes = 32) {
    $buffer = New-Object byte[] $Bytes
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($buffer) } finally { $generator.Dispose() }
    return [BitConverter]::ToString($buffer).Replace('-', '').ToLowerInvariant()
}

function Initialize-EnvIfMissing {
    if (Test-Path -LiteralPath '.env') { return }

    # A ausência do arquivo não comprova que o banco é novo.
    $volumeNames = @(Invoke-Docker @('volume', 'ls', '--format', '{{.Name}}'))
    $projectVolumes = @(Invoke-Docker @('volume', 'ls', '--filter',
        'label=com.docker.compose.project=ecommerce', '--filter',
        'label=com.docker.compose.volume=postgres-data', '--format', '{{.Name}}'))
    $postgresContainers = @(Invoke-Docker @('ps', '-a', '--filter',
        'label=com.docker.compose.project=ecommerce', '--filter',
        'label=com.docker.compose.service=postgres', '--format', '{{.ID}}'))
    if ($volumeNames -contains 'ecommerce_postgres-data' -or
        $projectVolumes.Count -gt 0 -or $postgresContainers.Count -gt 0) {
        throw 'Existe PostgreSQL do Ecommerce e o .env está ausente. Recupere as credenciais existentes antes de iniciar.'
    }

    $lines = @(
        '# Credenciais geradas exclusivamente para o primeiro ambiente local.',
        "POSTGRES_PASSWORD=$(New-LocalSecret)",
        "ORDER_DB_PASSWORD=$(New-LocalSecret)",
        "INVENTORY_DB_PASSWORD=$(New-LocalSecret)",
        "PAYMENT_DB_PASSWORD=$(New-LocalSecret)",
        "CUSTOMER_DB_PASSWORD=$(New-LocalSecret)",
        "PRODUCT_DB_PASSWORD=$(New-LocalSecret)"
    )
    if ($Identity) {
        $kratosPassword = New-LocalSecret
        $hydraPassword = New-LocalSecret
        $lines += @(
            "KRATOS_DB_PASSWORD=$kratosPassword",
            "HYDRA_DB_PASSWORD=$hydraPassword",
            "KRATOS_DSN=postgres://kratos_app:${kratosPassword}@postgres:5432/kratos_db?sslmode=disable",
            "HYDRA_DSN=postgres://hydra_app:${hydraPassword}@postgres:5432/hydra_db?sslmode=disable",
            "KRATOS_COOKIE_SECRET=$(New-LocalSecret)",
            "KRATOS_CIPHER_SECRET=$(New-LocalSecret 16)",
            "HYDRA_SYSTEM_SECRET=$(New-LocalSecret)"
        )
    }
    $stream = [IO.File]::Open((Join-Path (Get-Location) '.env'),
        [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    $writer = [IO.StreamWriter]::new($stream, [Text.UTF8Encoding]::new($false))
    try { foreach ($line in $lines) { $writer.WriteLine($line) } } finally { $writer.Dispose() }
    Write-Host 'Arquivo .env local criado para um banco novo.'
}

function Initialize-ServicePassword([string]$Service) {
    $key = "${Service}_DB_PASSWORD".ToUpperInvariant()
    $db = $Service + "_db"
    $role = $Service + "_app"
    if ([Environment]::GetEnvironmentVariable($key) -or (Select-String -LiteralPath '.env' -Pattern ("^" + $key + "=.+$") -Quiet)) { return }
    # Existing data may already have credentials; never rotate them as part of bootstrap.
    $container = @(Invoke-Docker @('ps', '-a', '--filter', 'label=com.docker.compose.project=ecommerce',
        '--filter', 'label=com.docker.compose.service=postgres', '--format', '{{.ID}}'))
    if ($container.Count -gt 1) { throw 'Mais de um container PostgreSQL do Ecommerce encontrado.' }
    if ($container.Count -eq 0) {
        $volumes = @(Invoke-Docker @('volume', 'ls', '--format', '{{.Name}}'))
        $projectVolumes = @(Invoke-Docker @('volume', 'ls', '--filter', 'label=com.docker.compose.project=ecommerce',
            '--filter', 'label=com.docker.compose.volume=postgres-data', '--format', '{{.Name}}'))
        if ($volumes -contains 'ecommerce_postgres-data' -or $projectVolumes.Count) {
            throw 'Existe volume PostgreSQL sem container. Recupere ou verifique as credenciais do serviço existentes antes de iniciar.'
        }
    } else {
        $running = Invoke-Docker @('inspect', '--format', '{{.State.Running}}', $container[0])
        if ("$running" -ne 'true') { Invoke-Docker @('start', $container[0]) | Out-Null }
        $deadline = [DateTime]::UtcNow.AddSeconds(60)
        do {
            $check = & docker exec $container[0] psql -U postgres -d postgres -Atqc "select exists(select 1 from pg_roles where rolname = '$role') or exists(select 1 from pg_database where datname = '$db')" 2>$null
            if ($LASTEXITCODE -eq 0) { break }
            if ([DateTime]::UtcNow -ge $deadline) { throw 'PostgreSQL existente indisponivel para verificar a role do serviço.' }
            Start-Sleep -Seconds 2
        } while ($true)
        if ("$check" -ne 'f') { throw "Recupere a credencial $key existente antes de iniciar." }
    }
    $secret = New-LocalSecret
    [IO.File]::AppendAllText((Join-Path (Get-Location) '.env'), [Environment]::NewLine + "$key=$secret" + [Environment]::NewLine, [Text.UTF8Encoding]::new($false))
}

function Wait-InitializationJobs([string[]]$Names, [int]$TimeoutSeconds = 180) {
    foreach ($name in $Names) {
        $container = @(Invoke-Docker ($compose + @('ps', '-a', '-q', $name)))
        if ($container.Count -ne 1) { throw "Container de inicialização $name não identificado." }
        $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
        do {
            # O estado do container é consultado diretamente, inclusive se o evento
            # de conclusão do job ocorreu antes de o Compose começar a aguardá-lo.
            $state = Invoke-Docker @('inspect', '--format', '{{.State.Status}}|{{.State.ExitCode}}', $container[0])
            if ("$state" -eq 'exited|0') {
                Write-Host "Inicialização $name concluída com código 0."
                break
            }
            if ("$state" -match '^(exited|dead)\|(.+)$') {
                throw "Inicialização $name falhou: $state. Consulte os logs do serviço."
            }
            if ([DateTime]::UtcNow -ge $deadline) {
                throw "Inicialização $name não terminou em ${TimeoutSeconds}s (estado $state). Consulte os logs do serviço."
            }
            Start-Sleep -Seconds 2
        } while ($true)
    }
}

function Initialize-BffClient {
    $config = (Invoke-Docker ($compose + @('config', '--format', 'json')) | Out-String) | ConvertFrom-Json
    $settings = $config.services.bff.environment
    $id = $settings.BFF_CLIENT_ID
    $secret = $settings.BFF_CLIENT_SECRET
    $audience = $settings.OIDC_AUDIENCE
    $callback = $settings.BFF_PUBLIC_URL + '/login/oauth2/code/ecommerce'
    $cli = $compose + @('exec', '-T', 'hydra', 'hydra')
    $deadline = [DateTime]::UtcNow.AddSeconds(60)
    do {
        try {
            $null = Invoke-RestMethod 'http://127.0.0.1:4444/health/ready' -TimeoutSec 3
            break
        } catch {
            if ([DateTime]::UtcNow -ge $deadline) { throw 'Hydra não ficou pronto.' }
            Start-Sleep -Seconds 2
        }
    } while ($true)

    $pageToken = ''
    $existing = $null
    do {
        $arguments = $cli + @('list', 'oauth2-clients', '-e', 'http://127.0.0.1:4445', '--format', 'json')
        if ($pageToken) { $arguments += @('--page-token', $pageToken) }
        $page = (Invoke-Docker $arguments | Out-String) | ConvertFrom-Json
        $existing = $page.items | Where-Object client_id -eq $id | Select-Object -First 1
        $pageToken = $page.next_page_token
    } while (-not $existing -and -not $page.is_last_page -and $pageToken)

    $previousScopes = @('openid', 'offline_access', 'orders.read', 'orders.write')
    $scopes = $previousScopes + @('customers.read', 'customers.write')
    if ($existing) {
        if (-not $secret) { throw 'Cliente BFF existente sem segredo local. Recupere o BFF_CLIENT_SECRET correspondente.' }
        $scopeDifference = @(Compare-Object $scopes ($existing.scope -split ' '))
        $previousDifference = @(Compare-Object $previousScopes ($existing.scope -split ' '))
        if (($scopeDifference.Count -and $previousDifference.Count) -or
            @($existing.audience).Count -ne 1 -or $existing.audience[0] -ne $audience -or
            @($existing.redirect_uris).Count -ne 1 -or $existing.redirect_uris[0] -ne $callback -or
            @($existing.grant_types).Count -ne 2 -or 'authorization_code' -notin $existing.grant_types -or
            'refresh_token' -notin $existing.grant_types -or
            $existing.token_endpoint_auth_method -ne 'client_secret_basic' -or $existing.access_token_strategy -ne 'jwt') {
            throw 'Cliente BFF existente tem configuração diferente. Revise sem substituir automaticamente.'
        }
        if ($scopeDifference.Count) {
            # JSON Patch changes only scopes, preserving the existing secret and other settings.
            # Hydra v26.2.0 accepts replace, but rejects the JSON Patch test operation.
            $patch = ConvertTo-Json -InputObject @(@{op='replace'; path='/scope'; value=($scopes -join ' ')}) -Compress
            $url = 'http://hydra:4445/admin/clients/' + [uri]::EscapeDataString($id)
            $patch | & docker run --rm -i --network ecommerce_default curlimages/curl@sha256:935d9100e9ba842cdb060de42472c7ca90cfe9a7c96e4dacb55e79e560b3ff40 --fail --silent --show-error -X PATCH -H 'Content-Type: application/json-patch+json' --data-binary '@-' $url | Out-Null
            if ($LASTEXITCODE -ne 0) { throw 'Falha ao adicionar escopos de cliente no Hydra.' }
            $updated = (Invoke-Docker ($cli + @('get','oauth2-client',$id,'-e','http://127.0.0.1:4445','--format','json')) | Out-String) | ConvertFrom-Json
            if (@(Compare-Object $scopes ($updated.scope -split ' ')).Count) { throw 'Escopos divergentes apos atualizacao Hydra.' }
        }
        return
    }
    if (-not $secret) {
        $secret = New-LocalSecret
        [IO.File]::AppendAllText((Join-Path (Get-Location) '.env'), "`nBFF_CLIENT_SECRET=$secret`n", [Text.UTF8Encoding]::new($false))
        $env:BFF_CLIENT_SECRET = $secret
    }
    # A CLI Hydra exige --id para preservar o identificador solicitado; o segredo entra por stdin.
    $command = 'IFS= read -r secret; secret=$(printf "%s" "$secret" | tr -d ''\r''); exec hydra create oauth2-client -e http://127.0.0.1:4445 --id "$1" --secret "$secret" --grant-type authorization_code,refresh_token --response-type code --scope "$2" --audience "$3" --redirect-uri "$4" --token-endpoint-auth-method client_secret_basic --access-token-strategy jwt --quiet'
    $arguments = $compose + @('exec','-T','hydra','sh','-ec',$command,'sh',$id,($scopes -join ','),$audience,$callback)
    $secret | & docker @arguments | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao registrar cliente confidencial do BFF.' }
    $registered = (Invoke-Docker ($cli + @('get','oauth2-client',$id,'-e','http://127.0.0.1:4445','--format','json')) | Out-String) | ConvertFrom-Json
    if ($registered.client_id -ne $id) { throw 'Identificador do cliente BFF divergente após registro.' }
    Write-Host 'Cliente confidencial local do BFF registrado.'
}

$savedEnvironment = @{}
if ($Bff) {
    foreach ($name in @('ECOMMERCE_SPRING_PROFILES','OIDC_ISSUER_URI','OIDC_JWKS_URI','OIDC_AUDIENCE','BFF_CLIENT_SECRET')) {
        $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    }
}
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $server = Invoke-Docker @('version', '--format', '{{.Server.Version}}')
    Write-Host "Docker Server $server"
    Initialize-EnvIfMissing
    Initialize-ServicePassword customer
    Initialize-ServicePassword product

    $compose = @('compose', '--project-name', 'ecommerce', '-f', 'compose.yaml')
    if ($Apps) { $compose += @('--profile', 'apps') }
    if ($Identity) { $compose += @('-f', 'compose.identity.yaml', '--profile', 'identity') }
    if ($Bff) {
        $compose += @('--profile', 'bff')
        $env:ECOMMERCE_SPRING_PROFILES = 'docker'
        $env:OIDC_ISSUER_URI = 'http://127.0.0.1:4444/'
        $env:OIDC_JWKS_URI = 'http://hydra:4444/.well-known/jwks.json'
        $identityConfig = (Invoke-Docker ($compose + @('config', '--format', 'json')) | Out-String) | ConvertFrom-Json
        $env:OIDC_AUDIENCE = $identityConfig.services.bff.environment.OIDC_AUDIENCE
    }
    Invoke-Docker ($compose + @('config', '--quiet'))
    Invoke-Docker ($compose + @('up', '-d', '--wait', '--wait-timeout', '180', 'postgres', 'kafka-broker'))
    Invoke-Docker ($compose + @('up', '-d', '--no-deps', 'postgres-init', 'kafka-init'))
    Wait-InitializationJobs @('postgres-init', 'kafka-init')

    if ($Apps) {
        $services = @('order-service', 'inventory-service', 'payment-service', 'customer-service', 'product-service', 'api-gateway')
        $config = (Invoke-Docker ($compose + @('config', '--format', 'json')) | Out-String) | ConvertFrom-Json
        $existing = @(Invoke-Docker @('image', 'ls', '--format', '{{.Repository}}:{{.Tag}}'))
        foreach ($service in $services) {
            if ($BuildServices -contains $service -or $existing -notcontains $config.services.$service.image) {
                Invoke-Docker ($compose + @('build', $service))
            }
        }
        Invoke-Docker ($compose + @('up', '-d', '--no-build', '--no-deps') + $services)
    }

    if ($Identity) {
        # Inicie cada job explicitamente. O up dos serviços não deve reiniciar
        # migrations já concluídas nem aguardar indefinidamente seus eventos.
        foreach ($job in @('ory-db-init', 'kratos-migrate', 'hydra-migrate')) {
            Invoke-Docker ($compose + @('up', '-d', '--no-deps', $job))
            Wait-InitializationJobs @($job)
        }
        Invoke-Docker ($compose + @('up', '-d', '--no-deps', 'mailpit', 'kratos', 'hydra'))
    }
    if ($Bff) {
        Initialize-BffClient
        $existing = @(Invoke-Docker @('image', 'ls', '--format', '{{.Repository}}:{{.Tag}}'))
        if ($BuildServices -contains 'bff' -or $config.services.bff.image -notin $existing) {
            Invoke-Docker ($compose + @('build', 'bff'))
        }
        Invoke-Docker ($compose + @('up', '-d', '--no-build', '--no-deps', 'bff'))
    }
    Invoke-Docker ($compose + @('ps', '-a'))
}
finally {
    Pop-Location
    foreach ($name in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
    }
}
