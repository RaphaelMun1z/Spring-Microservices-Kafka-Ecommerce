param([switch]$Protected)
$ErrorActionPreference = 'Stop'

function Invoke-Docker([string[]]$Arguments) {
    & docker @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Docker retornou código $LASTEXITCODE" }
}

function LocalSecret {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    [BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant()
}

Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    if (-not (Test-Path -LiteralPath '.env')) { throw 'Execute start-dev.ps1 antes da observabilidade.' }
    $compose = @('compose','-p','ecommerce','-f','compose.yaml','--profile','observability')
    $config = (Invoke-Docker ($compose + @('config','--format','json')) | Out-String) | ConvertFrom-Json
    if (-not $config.services.grafana.environment.GF_SECURITY_ADMIN_PASSWORD) {
        $volumes = @(Invoke-Docker @('volume','ls','--filter','label=com.docker.compose.project=ecommerce','--filter','label=com.docker.compose.volume=grafana-data','--format','{{.Name}}'))
        if ($volumes.Count -or @(Invoke-Docker @('volume','ls','--format','{{.Name}}')) -contains 'ecommerce_grafana-data') {
            throw 'Grafana possui volume existente. Recupere sua credencial antes de iniciar.'
        }
        [IO.File]::AppendAllText((Join-Path (Get-Location) '.env'), "`nGRAFANA_ADMIN_PASSWORD=$(LocalSecret)`n", [Text.UTF8Encoding]::new($false))
    }
    if ($Protected) {
        $identity = @('compose','-p','ecommerce','-f','compose.yaml','-f','compose.identity.yaml','--profile','apps','--profile','identity','--profile','bff')
        $identityConfig = (Invoke-Docker ($identity + @('config','--format','json')) | Out-String) | ConvertFrom-Json
        $audience = $identityConfig.services.bff.environment.OIDC_AUDIENCE
        if (-not $audience) { throw 'Audience OIDC não configurada.' }
        $cli = $identity + @('exec','-T','hydra','hydra')
        $pageToken = ''; $client = $null
        do {
            $argsList = $cli + @('list','oauth2-clients','-e','http://127.0.0.1:4445','--format','json')
            if ($pageToken) { $argsList += @('--page-token',$pageToken) }
            $page = (Invoke-Docker $argsList | Out-String) | ConvertFrom-Json
            $client = $page.items | Where-Object client_id -eq 'ecommerce-prometheus' | Select-Object -First 1
            $pageToken = $page.next_page_token
        } while (-not $client -and -not $page.is_last_page -and $pageToken)
        if ((Test-Path -LiteralPath '.env.prometheus') -and -not (Test-Path -LiteralPath '.env.prometheus' -PathType Leaf)) {
            throw 'O segredo de coleta precisa ser um arquivo local.'
        }
        if ($client) {
            if (-not (Test-Path -LiteralPath '.env.prometheus')) { throw 'Recupere o segredo do cliente de coleta existente.' }
            if ($client.scope -ne 'ops.read' -or @($client.grant_types).Count -ne 1 -or
                $client.grant_types[0] -ne 'client_credentials' -or
                @($client.audience).Count -ne 1 -or $client.audience[0] -ne $audience -or
                $client.token_endpoint_auth_method -ne 'client_secret_basic' -or
                $client.access_token_strategy -ne 'jwt') { throw 'Cliente de coleta possui configuração ou permissões divergentes.' }
        } else {
            if (-not (Test-Path -LiteralPath '.env.prometheus')) {
                $stream = [IO.File]::Open((Join-Path (Get-Location) '.env.prometheus'), [IO.FileMode]::CreateNew)
                $writer = [IO.StreamWriter]::new($stream, [Text.UTF8Encoding]::new($false))
                try { $writer.Write((LocalSecret)) } finally { $writer.Dispose() }
            }
            $secret = (Get-Content -LiteralPath '.env.prometheus' -Raw).Trim()
            $command = 'IFS= read -r secret; secret=$(printf "%s" "$secret" | tr -d ''\r''); exec hydra create oauth2-client -e http://127.0.0.1:4445 --id ecommerce-prometheus --secret "$secret" --grant-type client_credentials --scope ops.read --audience "$1" --token-endpoint-auth-method client_secret_basic --access-token-strategy jwt --quiet'
            $arguments = $identity + @('exec','-T','hydra','sh','-ec',$command,'sh',$audience)
            $secret | & docker @arguments | Out-Null
            if ($LASTEXITCODE -ne 0) { throw 'Falha ao registrar cliente de coleta.' }
        }
        # A configuração de coleta usa a mesma audience efetiva das APIs.
        # O segredo continua exclusivamente no arquivo montado pelo Compose.
        $template = Get-Content -LiteralPath 'infrastructure/observability/prometheus/protected-config.yaml' -Raw
        $audienceJson = ConvertTo-Json -InputObject $audience -Compress
        $audienceLine = [regex]'(?m)^([ \t]*audience:)[^\r\n]*'
        if ($audienceLine.Matches($template).Count -ne 1) { throw 'Configuração de audience do Prometheus inesperada.' }
        $prometheusConfig = $audienceLine.Replace($template, { param($match) $match.Groups[1].Value + ' ' + $audienceJson })
        [IO.File]::WriteAllText((Join-Path (Get-Location) '.env.prometheus-config.yaml'), $prometheusConfig, [Text.UTF8Encoding]::new($false))
        $compose += @('-f','compose.observability-secure.yaml')
    }
    Invoke-Docker ($compose + @('config','--quiet'))
    # As configurações montadas podem mudar sem alterar o hash do Compose.
    Invoke-Docker ($compose + @('up','-d','--force-recreate','--no-deps','prometheus'))
    Invoke-Docker ($compose + @('up','-d','grafana','tempo'))
} finally { Pop-Location }
