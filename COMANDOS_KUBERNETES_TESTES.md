# Kubernetes — Order Service

## 1. Alterar a quantidade de réplicas

### Alterar o mínimo do HPA (1, 2 ou 3; padrão: 1)

```powershell
kubectl patch hpa order-service --type=merge --patch "spec: {minReplicas: 3}"
```

### Escalonamento manual

```powershell
kubectl scale deployment order-service --replicas=3
```

## 2. Excluir um Pod (simular falha)

```powershell
kubectl delete pod NOME_DO_POD --wait=false
```

## 3. Acompanhar o serviço

### Pods e seus Nodes

```powershell
kubectl get pods -l app=order-service -o wide -w
```

### HPA: CPU e quantidade de réplicas

```powershell
kubectl get hpa order-service -w
```

## 4. Acompanhar requisições HTTP (com Minikube Tunnel ativo)

```powershell
$url = "http://localhost:8765/api/orders/instance"
while ($true) {
    curl.exe -sS --max-time 3 $url
    Write-Host ""
    Start-Sleep -Milliseconds 500
}
```

## 5. Testar desempenho manualmente

### Fixar uma réplica do API Gateway

```powershell
kubectl patch hpa api-gateway --type=merge --patch "spec: {minReplicas: 1, maxReplicas: 1}"
```

### Fixar réplicas do Order Service (1, 2 ou 3; aguardar Pods prontos)

```powershell
kubectl patch hpa order-service --type=merge --patch "spec: {minReplicas: 1, maxReplicas: 1}"
```

### Executar 100 requisições sequenciais em cada cenário (Minikube Tunnel ativo)

```powershell
$url = "http://localhost:8765/api/orders/instance"
$cronometro = [System.Diagnostics.Stopwatch]::StartNew()
$latencias = @(1..100 | ForEach-Object {
    $tempo = curl.exe -fsS --max-time 3 -o NUL -w '%{time_total}' $url
    if ($LASTEXITCODE -eq 0) {
        [double]::Parse($tempo, [Globalization.CultureInfo]::InvariantCulture) * 1000
    }
})
$cronometro.Stop()

"Requisicoes bem-sucedidas: $($latencias.Count)"
"Falhas: $(100 - $latencias.Count)"
"Tempo total: $([math]::Round($cronometro.Elapsed.TotalSeconds, 2)) s"
if ($latencias.Count -gt 0) {
    "Latencia media HTTP: $([math]::Round(($latencias | Measure-Object -Average).Average, 2)) ms"
}
"Throughput: $([math]::Round($latencias.Count / $cronometro.Elapsed.TotalSeconds, 2)) req/s"
```

### Restaurar os limites originais dos HPAs

```powershell
kubectl patch hpa order-service --type=merge --patch "spec: {minReplicas: 1, maxReplicas: 2}"
kubectl patch hpa api-gateway --type=merge --patch "spec: {minReplicas: 1, maxReplicas: 2}"
```
