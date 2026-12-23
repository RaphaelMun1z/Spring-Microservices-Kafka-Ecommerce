<#
.SYNOPSIS
    Verifica persistência, isolamento, HTTP e Kafka em Compose local.
.DESCRIPTION
    Requer infraestrutura e as aplicações de negócio e o Gateway já em execução.
    Cria fixtures identificados por UUID, preservando os dados existentes.
    RestartPostgres executa um único reinício do PostgreSQL para verificar durabilidade.
    RestartKafka verifica recuperação da outbox e rejeição de pagamento encerrado.
    RestartApps verifica persistência após reinício dos serviços em containers.
    ReplayKafka reenvia um comando da fixture e verifica a DLT com um marcador exclusivo.
#>
param(
    [switch]$RestartPostgres,
    [switch]$RestartKafka,
    [switch]$RestartApps,
    [switch]$ReplayKafka,
    [string]$BaseUrl = 'http://127.0.0.1:8765'
)
$ErrorActionPreference = 'Stop'
if (-not ([uri]$BaseUrl).IsLoopback) { throw 'Execute somente contra o Gateway local.' }
$BaseUrl = $BaseUrl.TrimEnd('/')
$projectDir = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$product = 'smoke-' + [guid]::NewGuid().ToString()
$key = [guid]::NewGuid().ToString()

function Assert-Equal($expected, $actual, [string]$label) {
    if ($actual -ne $expected) {
        throw "$label (esperado: $expected; recebido: $actual)"
    }
}

function Invoke-Db([string]$service, [string]$sql) {
    if ($service -notin @('order', 'inventory', 'payment', 'customer', 'product')) { throw 'Banco desconhecido.' }
    $variable = $service.ToUpperInvariant() + '_DB_PASSWORD'
    $command = 'export PGPASSWORD; PGPASSWORD=$' + $variable +
        '; exec psql -h 127.0.0.1 -U ' + $service + '_app -d ' + $service +
        '_db -X -v ON_ERROR_STOP=1 -Atq'
    $result = $sql | & docker compose exec -T postgres sh -ec $command
    if ($LASTEXITCODE -ne 0) { throw "Falha SQL no banco $service." }
    return ($result -join [Environment]::NewLine).Trim()
}

function Invoke-Api([string]$Path, [string]$Method = 'GET', $Body = $null, $Headers = @{}) {
    $params = @{ Uri = "$BaseUrl$Path"; Method = $Method; Headers = $Headers; TimeoutSec = 15 }
    if ($null -ne $Body) {
        $params.ContentType = 'application/json'
        $params.Body = $Body | ConvertTo-Json -Depth 6 -Compress
    }
    Invoke-RestMethod @params
}

function Wait-Api([string]$Path, [string]$Status = '', [switch]$Published) {
    $deadline = [DateTime]::UtcNow.AddSeconds(90)
    do {
        try {
            $response = Invoke-Api $Path
            if (($Status -eq '' -or $response.status -eq $Status) -and
                (-not $Published -or $response.creationPublishedAt)) {
                return $response
            }
        } catch {
            if ([DateTime]::UtcNow -ge $deadline) { throw }
        }
        if ([DateTime]::UtcNow -ge $deadline) { throw "Tempo limite aguardando $Path ($Status)." }
        Start-Sleep -Seconds 2
    } while ($true)
}

function Get-TopicOffsets([string]$Topic) {
    $command = @('compose', 'exec', '-T', 'kafka-broker', '/opt/kafka/bin/kafka-get-offsets.sh',
        '--bootstrap-server', 'kafka-broker:29092', '--topic', $Topic, '--time', '-1')
    $lines = & docker @command
    if ($LASTEXITCODE -ne 0) { throw "Não foi possível consultar offsets de $Topic." }
    $offsets = @{}
    $pattern = '^' + [regex]::Escape($Topic) + ':(\d+):(\d+)$'
    foreach ($line in $lines) {
        if ($line -match $pattern) { $offsets[[int]$Matches[1]] = [long]$Matches[2] }
    }
    if ($offsets.Count -eq 0) { throw "Tópico $Topic sem offsets." }
    return $offsets
}

function Wait-DltMarker([string]$Topic, [hashtable]$Offsets, [string]$Marker) {
    $deadline = [DateTime]::UtcNow.AddSeconds(60)
    do {
        $latest = Get-TopicOffsets $Topic
        foreach ($partition in @($Offsets.Keys)) {
            $count = [Math]::Min(20, $latest[$partition] - $Offsets[$partition])
            if ($count -le 0) { continue }
            $command = @('compose', 'exec', '-T', 'kafka-broker', '/opt/kafka/bin/kafka-console-consumer.sh',
                '--bootstrap-server', 'kafka-broker:29092', '--topic', $Topic,
                '--partition', "$partition", '--offset', "$($Offsets[$partition])",
                '--max-messages', "$count", '--timeout-ms', '10000')
            $messages = & docker @command
            if ($LASTEXITCODE -ne 0) { throw "Falha ao ler as novas mensagens de $Topic." }
            if (@($messages | Where-Object { $_.Contains($Marker) }).Count -gt 0) { return }
            $Offsets[$partition] += $count
        }
        Start-Sleep -Seconds 2
    } while ([DateTime]::UtcNow -lt $deadline)
    throw 'Marcador de teste não encontrado na DLT.'
}

Push-Location $projectDir
try {
    & docker compose ps
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose indisponível.' }

    $null = Wait-Api '/actuator/health/readiness' 'UP'
    foreach ($route in @('/api/gateway/instance','/api/orders/instance','/api/inventory/instance','/api/payments/instance')) {
        $null = Wait-Api $route
    }

    $null = Wait-Api '/api/products'
    foreach ($service in @('order', 'inventory', 'payment', 'customer', 'product')) {
        $deadline = [DateTime]::UtcNow.AddSeconds(90)
        do {
            $ready = Invoke-Db $service "SELECT to_regclass('flyway_schema_history') IS NOT NULL;"
            if ($ready -eq 't') { break }
            if ([DateTime]::UtcNow -ge $deadline) { throw "Flyway $service indisponível." }
            Start-Sleep -Seconds 2
        } while ($true)
        Assert-Equal 't' (Invoke-Db $service 'SELECT EXISTS (SELECT 1 FROM flyway_schema_history WHERE success);') "Flyway $service"
        Assert-Equal '0' (Invoke-Db $service 'SELECT count(*) FROM flyway_schema_history WHERE NOT success;') "Falhas Flyway $service"
        $installed = (Invoke-Db $service 'SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL;') -split '\r?\n'
        $migrations = Get-ChildItem "$projectDir/$service-service/src/main/resources/db/migration" -Filter 'V*__*.sql'
        foreach ($migration in $migrations) {
            if ($migration.Name -match '^V([^_]+)__') {
                if ($installed -notcontains $Matches[1]) { throw "Migration $($migration.Name) ausente no banco $service." }
            }
        }
        foreach ($other in @('order', 'inventory', 'payment', 'customer', 'product')) {
            $expected = if ($service -eq $other) { 't' } else { 'f' }
            Assert-Equal $expected (Invoke-Db $service "SELECT has_database_privilege(current_user, '${other}_db', 'CONNECT');") "$service CONNECT $other"
        }
    }
    Assert-Equal 't' (Invoke-Db product "SELECT to_regclass('catalog_import') IS NULL;") 'Esquema Product independente'
    Assert-Equal 't' (Invoke-Db order "SELECT to_regclass('catalog_prices') IS NULL AND to_regclass('catalog_categories') IS NULL;") 'Order sem catálogo legado'
    $category = "category-$product"
    Invoke-Api "/api/categories/$category" PUT @{name='Categoria de teste'} | Out-Null
    Invoke-Api "/api/products/$product" PUT @{name=$product;unitPrice=12.34;active=$true} | Out-Null
    Assert-Equal '1' (Invoke-Db product "SELECT count(*) FROM catalog_prices WHERE product_id='$product' AND unit_price=12.34 AND active;") 'Produto persistido no próprio banco'
    Invoke-Api "/api/products/$product/category" PUT @{categoryId=$category} | Out-Null
    Assert-Equal $category (Invoke-Api "/api/products/$product").categoryId 'Categoria do produto'
    Assert-Equal 1 (Invoke-Api "/api/products?categoryId=$category").page.totalElements 'Filtro por categoria'
    Invoke-Api "/api/inventory/stock/$product/adjustments" POST @{
        adjustmentId=[guid]::NewGuid().ToString();delta=5
    } | Out-Null

    $request = @{ items = @(@{productId=$product; quantity=2}); paymentMethod='PIX'; customerId='smoke-test' }
    $headers = @{'Idempotency-Key'=$key}
    $order = Invoke-Api '/api/orders' POST $request $headers
    $id = $order.id
    $null = Wait-Api "/api/orders/$id" -Published
    Write-Host "Fixture: $product; pedido: $id"
    Assert-Equal ([decimal]24.68) ([decimal]$order.totalAmount) 'Snapshot de preço'
    Assert-Equal $id (Invoke-Api '/api/orders' POST $request $headers).id 'Idempotência HTTP'
    Assert-Equal $id (Invoke-Api "/api/orders/$id").id 'Consulta'
    $reservation = Wait-Api "/api/inventory/reservations/$id"
    $payment = Wait-Api "/api/payments/orders/$id"
    Assert-Equal 'RESERVED' $reservation.status 'Reserva via Kafka'
    Assert-Equal 'PENDING' $payment.status 'Pagamento via Kafka'
    $null = Wait-Api "/api/orders/$id" 'AWAITING_PAYMENT'
    Assert-Equal ([decimal]24.68) ([decimal]$payment.amount) 'Valor do pagamento'
    Assert-Equal '3' (Invoke-Db inventory "SELECT available_quantity FROM inventory WHERE product_id='$product';") 'Saldo após reserva'

    Assert-Equal 'CANCELLATION_REQUESTED' (Invoke-Api "/api/orders/$id/cancel" POST).status 'Solicitação de cancelamento'
    $null = Wait-Api "/api/orders/$id" 'CANCELLED'
    $null = Wait-Api "/api/payments/orders/$id" 'CANCELLED'
    $null = Wait-Api "/api/inventory/reservations/$id" 'RELEASED'
    Assert-Equal 'CANCELLED' (Invoke-Api "/api/orders/$id/cancel" POST).status 'Cancelamento idempotente'
    Assert-Equal '5' (Invoke-Db inventory "SELECT available_quantity FROM inventory WHERE product_id='$product';") 'Idempotência da liberação'

    if ($ReplayKafka) {
        $topic = 'ecommerce.inventory.commands.v1'
        $dlt = "$topic.DLT"
        $offsets = Get-TopicOffsets $dlt
        $reserve = Invoke-Db order "SELECT payload FROM saga_outbox WHERE order_id='$id' AND message_type='RESERVE';"
        $event = $reserve | ConvertFrom-Json
        $marker = [guid]::NewGuid().ToString()
        $invalid = @{probe=$marker} | ConvertTo-Json -Compress
        $before = Invoke-Db inventory "SELECT count(*) FROM saga_outbox WHERE order_id='$id';"
        $command = @('compose', 'exec', '-T', 'kafka-broker', '/opt/kafka/bin/kafka-console-producer.sh',
            '--bootstrap-server', 'kafka-broker:29092', '--topic', $topic,
            '--property', 'parse.key=true', '--property', 'key.separator=|')
        @("$id|$reserve", "$id|$invalid") | & docker @command
        if ($LASTEXITCODE -ne 0) { throw 'Falha ao republicar mensagem da fixture.' }
        # O marcador usa a mesma chave. Sua chegada à DLT comprova o avanço do consumidor.
        Wait-DltMarker $dlt $offsets $marker
        Assert-Equal '1' (Invoke-Db inventory "SELECT count(*) FROM saga_inbox WHERE event_id='$($event.eventId)';") 'Inbox após reentrega'
        Assert-Equal $before (Invoke-Db inventory "SELECT count(*) FROM saga_outbox WHERE order_id='$id';") 'Resposta não duplicada'
        Assert-Equal '5' (Invoke-Db inventory "SELECT available_quantity FROM inventory WHERE product_id='$product';") 'Saldo após reprocessamento'
        Assert-Equal 'CANCELLED' (Invoke-Api "/api/orders/$id").status 'Estado após reprocessamento'
    }

    $rejection = Invoke-Api '/api/orders' POST @{
        items = @(@{productId=$product; quantity=6}); paymentMethod='PIX'; customerId='smoke-test'
    } @{'Idempotency-Key'=[guid]::NewGuid().ToString()}
    $failedOrder = Wait-Api "/api/orders/$($rejection.id)" 'FAILED'
    Assert-Equal 'INVENTORY_REJECTED' $failedOrder.failureReason 'Rejeição por estoque'
    Assert-Equal '5' (Invoke-Db inventory "SELECT available_quantity FROM inventory WHERE product_id='$product';") 'Saldo após rejeição'

    if ($RestartKafka) {
        & docker compose stop kafka-broker
        if ($LASTEXITCODE -ne 0) { throw 'Falha ao pausar Kafka.' }
        try {
            $pending = Invoke-Api '/api/orders' POST $request @{'Idempotency-Key'=[guid]::NewGuid().ToString()}
            Assert-Equal 'CREATED' (Invoke-Api "/api/orders/$($pending.id)").status 'Persistência com Kafka indisponível'
            if ($pending.creationPublishedAt) { throw 'Publicação inesperada com Kafka pausado.' }
            $paymentRejected = Invoke-Api '/api/orders' POST $request @{'Idempotency-Key'=[guid]::NewGuid().ToString()}
            $paymentId = $paymentRejected.id
            $manualPayment = Invoke-Api '/api/payments' POST @{
                orderId=$paymentId; amount=$paymentRejected.totalAmount; method='PIX'
            }
            Assert-Equal 'PENDING' $manualPayment.status 'Pagamento avulso pendente'
            Assert-Equal 'CANCELLED' (Invoke-Api "/api/payments/orders/$paymentId/cancel" POST).status 'Pagamento avulso encerrado'
        } finally {
            & docker compose start kafka-broker
            if ($LASTEXITCODE -ne 0) { throw 'Falha ao retomar Kafka.' }
        }
        $null = Wait-Api "/api/orders/$($pending.id)" 'AWAITING_PAYMENT'
        Invoke-Api "/api/orders/$($pending.id)/cancel" POST | Out-Null
        $null = Wait-Api "/api/orders/$($pending.id)" 'CANCELLED'
        $failedPaymentOrder = Wait-Api "/api/orders/$paymentId" 'FAILED'
        Assert-Equal 'PAYMENT_REJECTED' $failedPaymentOrder.failureReason 'Rejeição de registro encerrado'
        $null = Wait-Api "/api/inventory/reservations/$paymentId" 'RELEASED'
        Assert-Equal 'CANCELLED' (Invoke-Api "/api/payments/orders/$paymentId").status 'Pagamento encerrado preservado'
        Assert-Equal '5' (Invoke-Db inventory "SELECT available_quantity FROM inventory WHERE product_id='$product';") 'Recuperação após indisponibilidade Kafka'
    }

    if ($RestartApps) {
        & docker compose --profile apps restart order-service inventory-service payment-service product-service customer-service api-gateway
        if ($LASTEXITCODE -ne 0) { throw 'Falha ao reiniciar aplicações.' }
        $null = Wait-Api "/api/orders/$id" 'CANCELLED'
        Assert-Equal $product (Wait-Api "/api/products/$product").id 'Produto após reinício'
        $null = Wait-Api "/api/inventory/reservations/$id" 'RELEASED'
        $null = Wait-Api "/api/payments/orders/$id" 'CANCELLED'
        Assert-Equal '5' (Invoke-Db inventory "SELECT available_quantity FROM inventory WHERE product_id='$product';") 'Saldo após reinício das aplicações'
    }

    if ($RestartPostgres) {
        & docker compose restart postgres
        if ($LASTEXITCODE -ne 0) { throw 'Falha ao reiniciar PostgreSQL.' }
        Assert-Equal 'CANCELLED' (Wait-Api "/api/orders/$id").status 'Pedido após reinício'
        Assert-Equal 'RELEASED' (Wait-Api "/api/inventory/reservations/$id").status 'Reserva após reinício'
        Assert-Equal 'CANCELLED' (Wait-Api "/api/payments/orders/$id").status 'Pagamento após reinício'
        Assert-Equal '5' (Invoke-Db inventory "SELECT available_quantity FROM inventory WHERE product_id='$product';") 'Saldo após reinício'
    }
    Write-Host 'Verificações básicas HTTP, PostgreSQL e Kafka aprovadas.'
    if ($ReplayKafka) { Write-Host 'Reentrega, inbox e DLT aprovadas.' }
    else { Write-Host 'Reentrega e DLT não avaliadas.' }
    if ($RestartKafka) { Write-Host 'Recuperação Kafka e rejeição de pagamento encerrado aprovadas.' }
    else { Write-Host 'Recuperação Kafka e rejeição de pagamento encerrado não avaliadas.' }
    if ($RestartApps) { Write-Host 'Durabilidade após reinício das aplicações aprovada.' }
    else { Write-Host 'Reinício das aplicações não avaliado.' }
    if ($RestartPostgres) { Write-Host 'Durabilidade após reinício PostgreSQL aprovada.' }
    else { Write-Host 'Reinício PostgreSQL não avaliado.' }
}
finally {
    Pop-Location
}
