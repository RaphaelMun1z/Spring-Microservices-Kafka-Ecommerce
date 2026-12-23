<#
.SYNOPSIS
    Valida uma instalação local Ecommerce existente com uma réplica por aplicação.
.DESCRIPTION
    Confere recursos, endpoints e recuperação de um Pod de aplicação no Minikube.
    Requer que o perfil base, protegido ou local-observability já tenha sido aplicado.
#>
param(
    [ValidatePattern('^[a-z0-9]([-a-z0-9]*[a-z0-9])?$')]
    [string]$Namespace = 'default',
    [switch]$Protected,
    [switch]$Observability,
    [ValidateSet('minikube', 'ecommerce-local')]
    [string]$Context = 'minikube'
)
$ErrorActionPreference = 'Stop'
$root = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$results = Join-Path $root 'tests/results'
New-Item -ItemType Directory -Path $results -Force | Out-Null
$log = Join-Path $results ("kubernetes-smoke-$(Get-Date -Format 'yyyyMMdd-HHmmss').log")
$forward = $null

function Kube([string[]]$Arguments) {
    $result = & kubectl --context $Context -n $Namespace @Arguments
    if ($LASTEXITCODE -ne 0) { throw "kubectl falhou: $($Arguments -join ' ')" }
    $result
}

function KubeJson([string[]]$Arguments) {
    (Kube ($Arguments + @('-o', 'json')) | Out-String) | ConvertFrom-Json
}

function Evidence([string]$Message) {
    Write-Host $Message
    Add-Content -LiteralPath $log -Value $Message -Encoding UTF8
}

function ReadyEndpoint([string]$Service) {
    $slices = KubeJson @('get', 'endpointslice', '-l', "kubernetes.io/service-name=$Service")
    @($slices.items.endpoints | Where-Object { $_.conditions.ready -eq $true -and $_.targetRef.kind -eq 'Pod' } |
        ForEach-Object { $_.targetRef.name } | Sort-Object -Unique)
}

function VerifyConfigMaps($PodSpec) {
    foreach ($volume in $PodSpec.volumes | Where-Object configMap) {
        $name = $volume.configMap.name
        $configMap = KubeJson @('get', 'configmap', $name)
        if (-not $configMap.data -and -not $configMap.binaryData) { throw "ConfigMap vazio: $name" }
        foreach ($item in $volume.configMap.items) {
            if (-not ($configMap.data -and $configMap.data.PSObject.Properties[$item.key]) -and
                -not ($configMap.binaryData -and $configMap.binaryData.PSObject.Properties[$item.key])) {
                throw "Chave $($item.key) ausente no ConfigMap $name."
            }
        }
        Evidence "ConfigMap montado: $name"
    }
}

function VerifySecretKeys([string]$Name, [string[]]$RequiredKeys) {
    # O template retorna somente os nomes das chaves com valores preenchidos.
    $keys = (Kube @('get', 'secret', $Name, '-o', 'go-template={{range $key,$value := .data}}{{if $value}}{{$key}} {{end}}{{end}}') | Out-String).Trim() -split '\s+'
    foreach ($key in $RequiredKeys) {
        if ($key -notin $keys) { throw "Chave ausente ou vazia: $Name/$key" }
    }
    Evidence "Secret ${Name}: chaves obrigatorias preenchidas"
}

function Http([string]$Path, [int]$Expected = 200) {
    $status = 0
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:18765$Path" -TimeoutSec 5
        $status = [int]$response.StatusCode
    } catch {
        if (-not $_.Exception.Response) { throw }
        $status = [int]$_.Exception.Response.StatusCode
    }
    if ($status -ne $Expected) { throw "HTTP $status em $Path, esperado $Expected." }
    Evidence "HTTP $status $Path"
}

try {
    if ($Protected -and $Observability) { throw 'O overlay local-observability utiliza o perfil local.' }
    $currentContext = & kubectl config current-context
    if ($LASTEXITCODE -ne 0 -or "$currentContext" -ne $Context) { throw 'Contexto Minikube local não confirmado.' }
    Evidence "Contexto: $Context / namespace: $Namespace"
    $nodes = KubeJson @('get', 'nodes')
    if (@($nodes.items).Count -ne 1 -or -not ($nodes.items[0].status.conditions |
            Where-Object { $_.type -eq 'Ready' -and $_.status -eq 'True' })) { throw 'Esperado um Node Ready.' }

    $apps = @{'api-gateway'='api-gateway'; 'order-service'='order-service-http';
        'inventory-service'='inventory-service-http'; 'payment-service'='payment-service-http';
        'customer-service'='customer-service-http'; 'product-service'='product-service-http'}
    if ($Protected) { $apps['bff'] = 'bff' }
    if ($Observability) {
        $apps['prometheus'] = 'prometheus'
        $apps['grafana'] = 'grafana'
        $apps['tempo'] = 'tempo'
    }
    $hpas = KubeJson @('get', 'hpa')
    if (@($hpas.items | Where-Object { $_.spec.scaleTargetRef.name -in $apps.Keys }).Count) {
        throw 'Desative os HPAs do Ecommerce antes de validar a configuração de uma réplica.'
    }

    foreach ($app in ($apps.Keys | Sort-Object)) {
        $deployment = KubeJson @('get', 'deployment', $app)
        if ($deployment.spec.replicas -ne 1 -or $deployment.spec.selector.matchLabels.app -ne $app) {
            throw "Deployment inesperado ou fora do perfil local: $app"
        }
        $container = $deployment.spec.template.spec.containers[0]
        $imageName = if ($app -eq 'bff') { 'ecommerce-bff' } else { $app }
        if ($container.name -ne $app -or $container.image -notmatch "(^|/)$imageName[:@]" -or
            -not $container.startupProbe -or -not $container.readinessProbe -or -not $container.livenessProbe) {
            throw "Imagem ou probes inesperadas: $app"
        }
        if ($app -eq 'api-gateway') {
            $profile = ($container.env | Where-Object name -eq 'SPRING_PROFILES_ACTIVE').value
            $expected = if ($Protected) { 'k8s' } else { 'k8s,local' }
            if ($profile -ne $expected) { throw "Perfil Gateway inesperado: $profile" }
        }
        VerifyConfigMaps $deployment.spec.template.spec
        Evidence (Kube @('rollout', 'status', "deployment/$app", '--timeout=5m') | Out-String).Trim()
        $service = KubeJson @('get', 'service', $apps[$app])
        if ($service.spec.type -ne 'ClusterIP' -or $service.spec.selector.app -ne $app -or
            @(ReadyEndpoint $apps[$app]).Count -ne 1) { throw "Service/EndpointSlice inválido: $app" }
        Evidence "${app}: uma replica Ready, Service e EndpointSlice conferidos"
    }
    foreach ($stateful in @('postgres', 'kafka-broker')) {
        $resource = KubeJson @('get', 'statefulset', $stateful)
        if ($resource.spec.replicas -ne 1 -or $resource.spec.selector.matchLabels.app -ne $stateful) {
            throw "StatefulSet inesperado: $stateful"
        }
        $container = $resource.spec.template.spec.containers[0]
        if (-not $container.startupProbe -or -not $container.readinessProbe -or -not $container.livenessProbe) {
            throw "Probes ausentes: $stateful"
        }
        VerifyConfigMaps $resource.spec.template.spec
        Evidence (Kube @('rollout', 'status', "statefulset/$stateful", '--timeout=5m') | Out-String).Trim()
    }
    $claims = @('postgres-data-postgres-0', 'kafka-data-kafka-broker-0')
    if ($Observability) { $claims += @('prometheus-data', 'grafana-data', 'tempo-data') }
    foreach ($claim in $claims) {
        if ((KubeJson @('get', 'pvc', $claim)).status.phase -ne 'Bound') { throw "PVC indisponível: $claim" }
        Evidence "PVC Bound: $claim"
    }
    foreach ($job in @('postgres-init-v3', 'kafka-init-saga-v1')) {
        Evidence (Kube @('wait', '--for=condition=complete', "job/$job", '--timeout=5m') | Out-String).Trim()
    }
    $secrets = @{
        'postgres-bootstrap' = @('POSTGRES_PASSWORD', 'ORDER_DB_PASSWORD', 'INVENTORY_DB_PASSWORD',
            'PAYMENT_DB_PASSWORD', 'CUSTOMER_DB_PASSWORD', 'PRODUCT_DB_PASSWORD')
        'order-db' = @('password'); 'inventory-db' = @('password'); 'payment-db' = @('password')
        'customer-db' = @('password'); 'product-db' = @('password')
    }
    if ($Observability) { $secrets['grafana-admin'] = @('password') }
    if ($Protected) {
        $secrets['bff-client'] = @('client-secret')
        $oidc = (KubeJson @('get', 'configmap', 'oidc-config')).data
        $bffConfig = (KubeJson @('get', 'configmap', 'bff-config')).data
        foreach ($key in @('OIDC_ISSUER_URI', 'OIDC_JWKS_URI', 'OIDC_AUDIENCE')) {
            if (-not $oidc.$key) { throw "Chave OIDC ausente: $key" }
        }
        foreach ($key in @('BFF_PUBLIC_URL', 'EXTERNAL_UI_ORIGIN', 'HYDRA_PUBLIC_URL', 'HYDRA_ADMIN_URL', 'KRATOS_PUBLIC_URL', 'KRATOS_ADMIN_URL', 'BFF_CLIENT_ID')) {
            if (-not $bffConfig.$key) { throw "Chave BFF ausente: $key" }
        }
        Evidence 'ConfigMaps OIDC/BFF: chaves obrigatorias conferidas; teste real de Ory exige o ingresso configurado.'
    }
    foreach ($name in ($secrets.Keys | Sort-Object)) {
        VerifySecretKeys $name $secrets[$name]
    }
    $databases = @(Kube @('exec', 'postgres-0', '--', 'psql', '-U', 'postgres', '-d', 'postgres', '-Atqc', 'select datname from pg_database order by datname'))
    foreach ($database in @('order_db', 'inventory_db', 'payment_db', 'customer_db', 'product_db')) {
        if ($database -notin $databases) { throw "Banco ausente: $database" }
    }
    Evidence 'PostgreSQL: cinco bancos conferidos'
    $topics = @(Kube @('exec', 'kafka-broker-0', '--', '/opt/kafka/bin/kafka-topics.sh', '--bootstrap-server', 'kafka-broker:9092', '--list'))
    foreach ($topic in @('ecommerce.inventory.commands.v1', 'ecommerce.payment.commands.v1', 'ecommerce.order.events.v1')) {
        if ($topic -notin $topics -or "$topic.DLT" -notin $topics) { throw "Topico Saga/DLT ausente: $topic" }
    }
    Evidence 'Kafka: topicos Saga e DLT conferidos'

    $stdout = "$log.port-forward.out"
    $stderr = "$log.port-forward.err"
    $forward = Start-Process -FilePath 'kubectl.exe' -ArgumentList @('--context', $Context, '-n', $Namespace,
        'port-forward', 'service/api-gateway', '18765:8765', '--address', '127.0.0.1') -PassThru -WindowStyle Hidden `
        -RedirectStandardOutput $stdout -RedirectStandardError $stderr
    $deadline = [DateTime]::UtcNow.AddSeconds(30)
    do {
        $forward.Refresh()
        if ($forward.HasExited) { throw 'Port-forward falhou; consulte as evidencias de stdout/stderr.' }
        if (Test-Path $stdout) {
            if (Select-String -LiteralPath $stdout -Pattern 'Forwarding from 127.0.0.1:18765' -Quiet) { break }
        }
        if ([DateTime]::UtcNow -ge $deadline) { throw 'Port-forward indisponivel.' }
        Start-Sleep -Seconds 1
    } while ($true)
    Http '/actuator/health/readiness'
    Http '/actuator/health/liveness'
    Http '/api/products?size=1'
    Http '/api/customers/me' 401
    if ($Protected) { Http '/api/orders' 401 } else {
        foreach ($route in @('gateway', 'orders', 'inventory', 'payments')) { Http "/api/$route/instance" }
    }

    # A remoção é limitada ao Pod do Product selecionado pelo Service Ecommerce.
    $victimName = @(ReadyEndpoint 'product-service-http')[0]
    $victim = KubeJson @('get', 'pod', $victimName)
    $owner = $victim.metadata.ownerReferences | Where-Object { $_.kind -eq 'ReplicaSet' -and $_.controller } | Select-Object -First 1
    if (-not $owner) { throw 'Pod não gerenciado por ReplicaSet.' }
    $replicaSet = KubeJson @('get', 'replicaset', $owner.name)
    if (-not ($replicaSet.metadata.ownerReferences | Where-Object { $_.kind -eq 'Deployment' -and $_.name -eq 'product-service' -and $_.controller })) {
        throw 'Pod fora do Deployment product-service.'
    }
    $started = [DateTime]::UtcNow
    Kube @('delete', 'pod', $victimName, '--wait=false') | ForEach-Object { Evidence $_ }
    do {
        $ready = @(ReadyEndpoint 'product-service-http')
        if ($ready.Count -eq 1 -and $ready[0] -ne $victimName) {
            $replacement = KubeJson @('get', 'pod', $ready[0])
            if ($replacement.metadata.uid -ne $victim.metadata.uid) { break }
        }
        if ([DateTime]::UtcNow -gt $started.AddMinutes(5)) { throw 'Pod substituto não ficou Ready.' }
        Start-Sleep -Seconds 3
    } while ($true)
    Http '/actuator/health/readiness'
    Http '/actuator/health/liveness'
    Http '/api/products?size=1'
    Evidence "Recuperacao: $victimName -> $($ready[0]), $([Math]::Round(([DateTime]::UtcNow - $started).TotalSeconds, 1))s"
    Evidence 'RESULT=PASS (infraestrutura, endpoints, recuperacao do Pod)'
} catch {
    Evidence "RESULT=FAIL $($_.Exception.Message)"
    throw
} finally {
    if ($forward -and -not $forward.HasExited) { Stop-Process -Id $forward.Id }
    Write-Host "Evidencias: $log"
}
