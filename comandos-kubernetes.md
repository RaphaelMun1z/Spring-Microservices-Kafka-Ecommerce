# Execução com Kubernetes (PowerShell)

Abrir o Docker Desktop e o terminal na raiz do projeto ecommerce. Executar os blocos na ordem apresentada e interromper em caso de erro.

## Primeira execução

```powershell
minikube start --driver=docker --nodes=2 --container-runtime=containerd
minikube addons enable metrics-server
minikube addons enable csi-hostpath-driver
```

### Construir as imagens

As tags devem corresponder aos Deployments (Gateway 1.3; demais serviços 1.2).

```powershell
docker build -t api-gateway:1.3 ./api-gateway
docker build -t order-service:1.2 ./order-service
docker build -t inventory-service:1.2 ./inventory-service
docker build -t payment-service:1.2 ./payment-service
```

```powershell
minikube image load api-gateway:1.3
minikube image load order-service:1.2
minikube image load inventory-service:1.2
minikube image load payment-service:1.2
```

### Kafka

```powershell
kubectl apply -f infrastructure/kafka/service.yaml
kubectl apply -f infrastructure/kafka/statefulset.yaml
kubectl rollout status statefulset/kafka-broker --timeout=300s
kubectl apply -f infrastructure/kafka/topics.yaml
kubectl wait --for=condition=complete job/kafka-init --timeout=300s
```

Prosseguir somente após o Kafka estar pronto e o Job concluir com sucesso.

### Aplicações (Services, Deployments, HPAs e RBAC)

```powershell
kubectl apply -f order-service/k8s/
kubectl apply -f inventory-service/k8s/
kubectl apply -f payment-service/k8s/
kubectl apply -f api-gateway/k8s/
```

```powershell
kubectl rollout status deployment/order-service --timeout=300s
kubectl rollout status deployment/inventory-service --timeout=300s
kubectl rollout status deployment/payment-service --timeout=300s
kubectl rollout status deployment/api-gateway --timeout=300s
```

### Observabilidade

```powershell
kubectl apply -f infrastructure/observability/prometheus/
$password = Read-Host "Senha do Grafana"
kubectl create secret generic grafana-admin --from-literal="password=$password" --dry-run=client -o yaml | kubectl apply -f -
Remove-Variable password
kubectl apply -f infrastructure/observability/grafana/
```

```powershell
kubectl rollout status deployment/prometheus --timeout=300s
kubectl rollout status deployment/grafana --timeout=300s
```

### Acesso externo (terminal separado)

```powershell
minikube tunnel
```

### Acesso à observabilidade (um terminal separado para cada comando)

```powershell
kubectl port-forward service/prometheus 9090:9090
```

```powershell
kubectl port-forward service/grafana 3000:3000
```

## A partir da segunda execução

Com o Docker Desktop aberto, desde que o cluster tenha sido preservado:

### Terminal 1 — Iniciar o cluster

```powershell
minikube start
kubectl get pods -o wide
```

Aguardar os Pods das aplicações ficarem prontos antes de iniciar os acessos.

### Terminal 2 — Acesso ao Gateway

```powershell
minikube tunnel
```

### Terminal 3 — Acesso ao Prometheus

```powershell
kubectl port-forward service/prometheus 9090:9090
```

### Terminal 4 — Acesso ao Grafana

```powershell
kubectl port-forward service/grafana 3000:3000
```

Manter os terminais 2, 3 e 4 em execução. Não é necessário reconstruir imagens ou reaplicar manifests se não houve alterações.

## Encerrar a execução

```powershell
minikube stop
```

Não utilizar `minikube delete` se desejar preservar o cluster e seus volumes.

| Situação                | Procedimento                                                                     |
| ----------------------- | -------------------------------------------------------------------------------- |
| Código Java alterado    | Reconstruir e carregar a imagem com nova tag, atualizar o manifesto e aplicá-lo. |
| Manifesto YAML alterado | Reaplicar o manifesto correspondente.                                            |
| Cluster excluído        | Repetir a primeira execução.                                                     |

## Testes e verificação

```powershell
kubectl get nodes
kubectl get deployments
kubectl get statefulsets
kubectl get jobs
kubectl get pods -o wide
kubectl get services
kubectl get endpointslices
kubectl get hpa
kubectl get pvc
```

```powershell
curl.exe http://localhost:8765/api/gateway/instance
curl.exe http://localhost:8765/api/orders/instance
curl.exe http://localhost:8765/api/inventory/instance
curl.exe http://localhost:8765/api/payments/instance
```

### Experimentos acadêmicos

Executar na raiz do projeto, com o cluster operacional, o `minikube tunnel` ativo e o k6 instalado. Confirmar que o contexto corresponde ao cluster Minikube.

```powershell
kubectl config current-context
k6 version
```

Se o k6 não estiver instalado:

```powershell
winget install k6 --source winget
```

#### Teste 1 — Round Robin

```powershell
.\tests\scripts\round-robin-test.ps1
```

Utiliza um Gateway e três réplicas do Order Service. Valida 30 requisições sequenciais em ciclos de três Pods distintos (10 respostas por Pod).

#### Teste 2 — Desempenho

```powershell
.\tests\scripts\performance-test.ps1
```

Compara uma, duas e três réplicas do Order Service, mantendo um Gateway. Realiza 15 segundos de aquecimento e 60 segundos de medição por cenário, com demanda de 20 req/s. Coleta throughput, latência média, P95, erros, distribuição por Pod e uma amostra de CPU e memória. Não mede a capacidade máxima do sistema.

#### Teste 3 — Tolerância a falhas

```powershell
.\tests\scripts\failure-test.ps1
```

Utiliza um Gateway e três réplicas do Order Service. Gera 20 req/s durante 120 segundos e solicita a exclusão normal de um Pod após 15 segundos. Verifica o atendimento pelos sobreviventes e pela réplica substituta, além dos erros, latência e tempo aproximado de recuperação.

**Não executar os experimentos simultaneamente.** Cada script salva os HPAs e a escala inicial do Gateway e do Order, desativa temporariamente esses HPAs e tenta restaurar o ambiente ao finalizar, inclusive em caso de erro. Não interromper o cluster durante a execução. Caso a restauração falhe, consultar os backups na pasta de resultados.

Os resultados ficam em `tests/results/`, em subpastas identificadas pelo experimento e horário. O `common.ps1` é compartilhado pelos scripts e não deve ser executado individualmente.

### Monitoramento durante os testes

Executar em terminais separados, quando necessário (`Ctrl+C` para encerrar o acompanhamento):

```powershell
kubectl get pods -o wide -w
```

```powershell
kubectl get endpointslices -l kubernetes.io/service-name=order-service -w
```

```powershell
kubectl top pods
kubectl top nodes
```

Após cada experimento:

```powershell
kubectl get deployments
kubectl get hpa
kubectl get pods -o wide
```

## Prometheus e Grafana

Manter os respectivos comandos `port-forward` em execução.

| Recurso     | Endereço                              | Finalidade                                    |
| ----------- | ------------------------------------- | --------------------------------------------- |
| API Gateway | http://localhost:8765                 | Entrada das requisições.                      |
| Swagger     | http://localhost:8765/swagger-ui.html | Documentação da API.                          |
| Prometheus  | http://localhost:9090                 | Coleta, armazenamento e consulta de métricas. |
| Grafana     | http://localhost:3000                 | Visualização e análise das métricas.          |

### Prometheus

Acessar http://localhost:9090/targets e verificar os alvos disponíveis (`UP`). Na interface de consultas, executar as expressões PromQL abaixo.

### Grafana

Acessar o dashboard Ecommerce - Observabilidade. Para criar um painel, adicionar uma visualização, selecionar a fonte Prometheus, inserir a consulta no modo Code e escolher a visualização e unidade correspondentes.

Fonte de dados interna: `http://prometheus:9090`.