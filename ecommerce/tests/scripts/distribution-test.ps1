# Observa a distribuição de conexões por Service ClusterIP.
. "$PSScriptRoot/common.ps1"

$resultsDir = Initialize-Experiment -Name 'distribution'
Backup-Cluster
try {
    Prepare-Cluster
    Set-Replicas -Component 'order-service' -Replicas 3
    $expected = @(Wait-OrderEndpoints -Replicas 3)
    $raw = Join-Path $resultsDir 'distribution.json'
    & k6 run --quiet -e "BASE_URL=$baseUrl" -e MODE=distribution --out "json=$raw" $testScript
    if ($LASTEXITCODE -ne 0) {
        throw 'Falha HTTP no experimento.'
    }
    $observed = @(Get-MetricPoints -Path $raw -Pattern 'pod_responses' |
        Group-Object { $_.data.tags.pod })
    $observed | Select-Object Name,Count | Export-Csv (Join-Path $resultsDir 'distribution.csv') -NoTypeInformation
    $observed | Select-Object Name,Count | Format-Table
    if (@($observed | Where-Object { $_.Name -notin $expected }).Count) {
        throw 'Resposta de Pod fora do conjunto de endpoints Ready inicial.'
    }
    if ($observed.Count -ne $expected.Count) {
        throw 'A amostra não observou todos os destinos. Investigue o pool de conexões e a carga.'
    }
}
finally {
    Restore-Cluster
}
