<#
.SYNOPSIS
    Cadastra uma categoria, produtos ativos e estoque de fixture via Gateway local.
.DESCRIPTION
    Execute com o perfil local de desenvolvimento. Cada execução cria IDs exclusivos.
    Os dados são cadastrados pelas APIs normais e ficam persistidos no Product e Inventory.
#>
param([string]$BaseUrl = 'http://127.0.0.1:8765')
$ErrorActionPreference = 'Stop'
if (-not ([uri]$BaseUrl).IsLoopback) { throw 'Execute somente contra o Gateway local.' }
$BaseUrl = $BaseUrl.TrimEnd('/')
$prefix = 'dev-' + [guid]::NewGuid().ToString('N')
$category = "$prefix-category"

$deadline = [DateTime]::UtcNow.AddSeconds(90)
do {
    try {
        Invoke-RestMethod -Uri "$BaseUrl/api/products?size=1" -TimeoutSec 10 | Out-Null
        Invoke-RestMethod -Uri "$BaseUrl/api/inventory/availability/$prefix" -TimeoutSec 10 | Out-Null
        break
    } catch {
        if ([DateTime]::UtcNow -ge $deadline) { throw }
        Start-Sleep -Seconds 2
    }
} while ($true)

function Send-Fixture([string]$Path, [string]$Method, $Body) {
    Invoke-RestMethod -Uri "$BaseUrl$Path" -Method $Method -ContentType 'application/json' -Body ($Body | ConvertTo-Json -Compress) -TimeoutSec 20
}

Send-Fixture "/api/categories/$category" PUT @{ name = "Categoria de desenvolvimento $prefix" } | Out-Null
$products = @(
    @{ id = "$prefix-caderno"; name = 'Caderno de teste'; unitPrice = [decimal]12.34; quantity = 5 },
    @{ id = "$prefix-caneta"; name = 'Caneta de teste'; unitPrice = [decimal]3.50; quantity = 20 }
)
foreach ($product in $products) {
    Send-Fixture "/api/products/$($product.id)" PUT @{ name = $product.name; description = 'Fixture local'; unitPrice = $product.unitPrice; active = $true } | Out-Null
    Send-Fixture "/api/products/$($product.id)/category" PUT @{ categoryId = $category } | Out-Null
    Send-Fixture "/api/inventory/stock/$($product.id)/adjustments" POST @{ adjustmentId = [guid]::NewGuid().ToString(); delta = $product.quantity } | Out-Null
}
$products | ForEach-Object { [pscustomobject]@{ CategoryId = $category; ProductId = $_.id; UnitPrice = $_.unitPrice; Quantity = $_.quantity } }
