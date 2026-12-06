# Kubernetes

[Voltar ao README](../README.md)

## Sumário

- [Visão geral](#visão-geral)
- [Cluster Minikube](#cluster-minikube)
- [Arquitetura](#arquitetura)
- [Recursos do Kubernetes](#recursos-do-kubernetes)
- [Distribuição de Pods](#distribuição-de-pods)
- [Descoberta de serviços](#descoberta-de-serviços)
- [Balanceamento de carga](#balanceamento-de-carga)
- [Verificações de saúde](#verificações-de-saúde)
- [Gerenciamento de recursos](#gerenciamento-de-recursos)
- [Armazenamento persistente](#armazenamento-persistente)
- [Disponibilidade e recuperação](#disponibilidade-e-recuperação)
- [Escalabilidade horizontal](#escalabilidade-horizontal)
- [Validação](#validação)
- [Comandos de gerenciamento](#comandos-de-gerenciamento)

## Visão geral

O Kubernetes é utilizado como plataforma de orquestração dos containers do Ecommerce.

Suas principais responsabilidades são:

- Gerenciamento do ciclo de vida dos Pods.
- Distribuição das aplicações entre os Nodes.
- Descoberta de serviços por DNS.
- Balanceamento de conexões.
- Gerenciamento de réplicas.
- Recuperação automática de Pods.
- Gerenciamento de recursos computacionais.
- Provisionamento de armazenamento persistente.

O projeto utiliza o Minikube para disponibilizar um cluster Kubernetes em ambiente local.

## Cluster Minikube

O Minikube executa um cluster Kubernetes real, destinado principalmente a desenvolvimento, estudos e testes.

O ambiente utiliza o Docker como driver, sem depender do Kubernetes integrado ao Docker Desktop.

| Configuração                              | Valor               |
| :---------------------------------------- | :------------------ |
| Driver                                    | Docker              |
| Nodes                                     | 2                   |
| Control Plane                             | 1                   |
| Worker Node                               | 1                   |
| CPUs por Node na configuração proposta    | 2                   |
| Memória por Node na configuração proposta | 4096 MiB            |
| Armazenamento                             | CSI Hostpath Driver |
| Métricas de recursos                      | Metrics Server      |

A configuração efetiva de CPU e memória pode variar caso seja reutilizado um cluster existente.

```mermaid
flowchart TD
    subgraph Host[Máquina hospedeira - Windows]
        subgraph Docker[Docker Desktop]
            subgraph Cluster[Minikube]
                N1[Node minikube - Control Plane]
                N2[Node minikube-m02 - Worker]
            end
        end
    end
```

Os Nodes são ambientes distintos para o Kubernetes, mas compartilham os recursos da mesma máquina física.

### Verificação do cluster

```powershell
minikube status
kubectl config current-context
kubectl get nodes -o wide
```

### Adição de Nodes

```powershell
minikube node add
```

### Addons utilizados

| Addon                 | Finalidade                              |
| :-------------------- | :-------------------------------------- |
| `csi-hostpath-driver` | Provisionamento de volumes persistentes |
| `metrics-server`      | Métricas de CPU e memória               |
| `dashboard`           | Interface visual opcional               |

## Arquitetura

```mermaid
flowchart TD
    C[Cliente] --> T[Minikube Tunnel]
    T --> LB[API Gateway LoadBalancer]

    LB --> G1[Gateway Pod 1]
    LB --> G2[Gateway Pod 2]
    LB --> G3[Gateway Pod 3]

    G1 --> R[Roteamento HTTP]
    G2 --> R
    G3 --> R

    R --> I[Inventory ClusterIP]
    R --> O[Order ClusterIP]
    R --> P[Payment ClusterIP]

    I --> I1[Inventory Pod 1]
    I --> I2[Inventory Pod 2]

    O --> O1[Order Pod 1]
    O --> O2[Order Pod 2]

    P --> P1[Payment Pod 1]
    P --> P2[Payment Pod 2]

    I1 <--> KS[Kafka ClusterIP]
    I2 <--> KS
    O1 <--> KS
    O2 <--> KS
    P1 <--> KS
    P2 <--> KS

    KS --> K[Kafka Broker Pod]
    K --> V[Persistent Volume]
```

A comunicação com o Kafka utiliza o Service ClusterIP para a conexão inicial e o endereço DNS anunciado pelo broker nas conexões subsequentes.

## Recursos do Kubernetes

### Deployments

Os Deployments gerenciam as aplicações stateless do projeto.

| Deployment          | Réplicas | Imagem                  | Porta |
| :------------------ | :------: | :---------------------- | :---: |
| `api-gateway`       |    3     | `api-gateway:1.0`       | 8765  |
| `inventory-service` |    2     | `inventory-service:1.0` | 8200  |
| `order-service`     |    2     | `order-service:1.0`     | 8300  |
| `payment-service`   |    2     | `payment-service:1.0`   | 8400  |

Cada Deployment gerencia ReplicaSets, responsáveis por manter a quantidade desejada de Pods.

```mermaid
flowchart TD
    D[Deployment]
    D --> R[ReplicaSet]
    R --> P1[Pod 1]
    R --> P2[Pod 2]
```

As aplicações utilizam a configuração:

```yaml
imagePullPolicy: IfNotPresent
```

Essa política permite utilizar imagens carregadas previamente no Minikube.

### StatefulSet

O Kafka é gerenciado por um StatefulSet devido à necessidade de identidade estável e armazenamento persistente.

| Configuração     | Valor                   |
| :--------------- | :---------------------- |
| Nome             | `kafka-broker`          |
| Réplicas         | 1                       |
| Pod              | `kafka-broker-0`        |
| Imagem           | `apache/kafka:4.1.1`    |
| Headless Service | `kafka-broker-headless` |

O StatefulSet permite recriar o Pod preservando sua identidade e associação ao volume persistente.

### Services

| Service                 | Tipo         |    Porta    |
| :---------------------- | :----------- | :---------: |
| `api-gateway`           | LoadBalancer |    8765     |
| `inventory-service`     | ClusterIP    |    8200     |
| `order-service`         | ClusterIP    |    8300     |
| `payment-service`       | ClusterIP    |    8400     |
| `kafka-broker`          | ClusterIP    |    9092     |
| `kafka-broker-headless` | Headless     | 9092 / 9093 |

#### ClusterIP

Disponibiliza um endereço virtual interno ao cluster.

Os microsserviços utilizam esse tipo de Service para permitir comunicação interna e distribuir conexões entre suas réplicas.

#### LoadBalancer

Disponibiliza um ponto de acesso externo ao cluster.

O API Gateway utiliza esse tipo de Service para centralizar o acesso às aplicações.

No Minikube, o acesso externo é disponibilizado pelo comando:

```powershell
minikube tunnel
```

#### Headless Service

Utiliza a propriedade:

```yaml
clusterIP: None
```

Diferentemente de um Service ClusterIP convencional, não fornece um endereço IP virtual para balanceamento.

No projeto, permite a resolução DNS estável do Pod Kafka gerenciado pelo StatefulSet.

### Job

O Job `kafka-init` é responsável pelo provisionamento dos três tópicos Kafka.

| Configuração    | Valor        |
| :-------------- | :----------- |
| Nome            | `kafka-init` |
| Restart Policy  | `Never`      |
| Backoff Limit   | 3            |
| Active Deadline | 600 segundos |

Após concluir sua execução, o Job apresenta o estado `Complete`.

### Estrutura dos manifests

```text
ecommerce/
├── api-gateway/
│   └── k8s/
│       ├── deployment.yaml
│       └── service.yaml
├── inventory-service/
│   └── k8s/
│       ├── deployment.yaml
│       └── service.yaml
├── order-service/
│   └── k8s/
│       ├── deployment.yaml
│       └── service.yaml
├── payment-service/
│   └── k8s/
│       ├── deployment.yaml
│       └── service.yaml
└── infrastructure/
    └── kafka/
        ├── service.yaml
        ├── statefulset.yaml
        └── topics.yaml
```

## Distribuição de Pods

A distribuição dos Pods é realizada pelo kube-scheduler, considerando os recursos disponíveis, restrições de agendamento e preferências configuradas.

Os Deployments utilizam `topologySpreadConstraints` para favorecer a distribuição das réplicas entre diferentes Nodes.

Exemplo do Order Service:

```yaml
topologySpreadConstraints:
    - maxSkew: 1
      topologyKey: kubernetes.io/hostname
      whenUnsatisfiable: ScheduleAnyway
      labelSelector:
          matchLabels:
              app: order-service
```

| Propriedade         | Finalidade                                                |
| :------------------ | :-------------------------------------------------------- |
| `maxSkew`           | Diferença desejada entre as quantidades de Pods           |
| `topologyKey`       | Domínio utilizado para distribuição                       |
| `whenUnsatisfiable` | Comportamento quando a distribuição não pode ser atendida |
| `labelSelector`     | Seleção dos Pods considerados                             |

A configuração `ScheduleAnyway` prioriza o equilíbrio, mas permite que o Pod seja agendado mesmo quando não for possível respeitar a distribuição desejada.

### Distribuição pretendida

```mermaid
flowchart TD
    subgraph Cluster[Kubernetes Cluster]
        subgraph N1[Node minikube]
            G1[Gateway Pod 1]
            G2[Gateway Pod 2]
            I1[Inventory Pod 1]
            O1[Order Pod 1]
            P1[Payment Pod 1]
            K[Kafka Broker]
        end

        subgraph N2[Node minikube-m02]
            G3[Gateway Pod 3]
            I2[Inventory Pod 2]
            O2[Order Pod 2]
            P2[Payment Pod 2]
        end
    end
```

A distribuição apresentada é ilustrativa. O posicionamento real é determinado pelo scheduler.

Para consultar a distribuição:

```powershell
kubectl get pods -o wide
```

## Descoberta de serviços

O Kubernetes disponibiliza resolução DNS interna por meio do CoreDNS.

As aplicações utilizam os nomes dos Services em vez dos endereços IP individuais dos Pods.

### Endereços internos

| Aplicação | Endereço                        |
| :-------- | :------------------------------ |
| Inventory | `http://inventory-service:8200` |
| Order     | `http://order-service:8300`     |
| Payment   | `http://payment-service:8400`   |
| Kafka     | `kafka-broker:9092`             |

### Labels e Selectors

Exemplo de identificação de um Pod:

```yaml
labels:
    app: order-service
```

O Service utiliza o selector correspondente:

```yaml
selector:
    app: order-service
```

Dessa forma, o Kubernetes identifica os Pods associados ao Service.

Os EndpointSlices representam os endpoints de rede associados aos Services, incluindo informações de disponibilidade.

```powershell
kubectl get endpointslices
kubectl get endpointslices -l kubernetes.io/service-name=order-service -o wide
```

Os Pods não precisam manter endereços IP fixos.

## Balanceamento de carga

O projeto possui dois níveis de balanceamento HTTP.

### Balanceamento externo

```mermaid
flowchart TD
    C[Cliente] --> T[Minikube Tunnel]
    T --> L[LoadBalancer]
    L --> P1[Gateway Pod 1]
    L --> P2[Gateway Pod 2]
    L --> P3[Gateway Pod 3]
```

O Service LoadBalancer permite distribuir conexões entre as réplicas disponíveis do API Gateway.

O Service utiliza:

```yaml
externalTrafficPolicy: Cluster
```

Essa configuração permite encaminhar conexões para endpoints localizados em diferentes Nodes.

### Balanceamento interno

```mermaid
flowchart TD
    G[API Gateway] --> S[Order ClusterIP]
    S --> P1[Order Pod 1]
    S --> P2[Order Pod 2]
```

O API Gateway realiza o roteamento para o nome DNS do Service.

O Kubernetes realiza a distribuição das conexões entre os Pods disponíveis.

Não é necessário configurar um balanceador de carga dentro do Spring Boot.

### Balanceamento Kafka

O Kafka utiliza Consumer Groups para distribuir partições entre consumidores.

| Comunicação        | Responsável           |
| :----------------- | :-------------------- |
| HTTP externo       | Service LoadBalancer  |
| HTTP interno       | Service ClusterIP     |
| Consumo de eventos | Kafka Consumer Groups |

O Kubernetes distribui conexões de rede, enquanto o Kafka distribui partições entre consumidores.

A distribuição HTTP não é necessariamente uniforme por requisição, especialmente quando existem conexões persistentes ou reutilização de conexões pelo API Gateway.

## Verificações de saúde

As aplicações utilizam Startup, Readiness e Liveness Probes.

### Startup Probe

Verifica se a aplicação conseguiu inicializar.

Enquanto não houver sucesso, as verificações de readiness e liveness não são executadas.

### Readiness Probe

Verifica se a aplicação está pronta para receber requisições.

Quando a verificação falha, o Pod é marcado como não pronto e deixa de receber tráfego normal dos Services associados.

### Liveness Probe

Verifica se a aplicação continua funcionando.

Falhas consecutivas podem provocar a reinicialização do container.

### Configuração das aplicações Spring Boot

| Probe     | Endpoint                     | Período | Timeout | Failure Threshold |
| :-------- | :--------------------------- | :-----: | :-----: | :---------------: |
| Startup   | `/actuator/health/liveness`  |   10s   |   3s    |        30         |
| Readiness | `/actuator/health/readiness` |   10s   |   3s    |         3         |
| Liveness  | `/actuator/health/liveness`  |   15s   |   3s    |         3         |

```mermaid
flowchart TD
    A[Container iniciado] --> B{Startup Probe}
    B -->|Sucesso| C{Readiness Probe}
    B -->|Limite de falhas| R[Reiniciar container]
    C -->|Sucesso| D[Pod disponível]
    C -->|Falha| E[Pod indisponível para tráfego]
    B -->|Sucesso| F{Liveness Probe}
    F -->|Limite de falhas| R
    F -->|Sucesso| F
```

Os endpoints de saúde são disponibilizados pelo Spring Boot Actuator.

A disponibilidade das aplicações Spring Boot não garante, por si só, que o Kafka esteja operacional. A comunicação assíncrona deve ser validada separadamente.

### Configuração do Kafka

| Probe     | Tipo     | Período | Timeout | Failure Threshold |
| :-------- | :------- | :-----: | :-----: | :---------------: |
| Startup   | TCP 9092 |   10s   |   1s    |        30         |
| Readiness | Exec     |   30s   |   30s   |         3         |
| Liveness  | TCP 9092 |   15s   |   1s    |         3         |

A Readiness Probe realiza uma operação administrativa no Kafka:

```yaml
readinessProbe:
    exec:
        command:
            - /opt/kafka/bin/kafka-topics.sh
            - --bootstrap-server
            - localhost:9092
            - --list
    periodSeconds: 30
    timeoutSeconds: 30
    failureThreshold: 3
```

O Kafka anuncia seu endereço DNS individual através do Headless Service para evitar depender da disponibilidade do Service ClusterIP durante a verificação de saúde.


### Resultados dos testes de balanceamento

Foram realizadas 700 requisições HTTP sequenciais, divididas em sete testes de 100 requisições, com o objetivo de avaliar a distribuição de conexões entre as réplicas das aplicações.

#### Balanceamento externo

| Réplica do API Gateway | Requisições | Percentual |
| :-------------------- | ----------: | ---------: |
| api-gateway-577845bf94-g29rv | 40 | 40% |
| api-gateway-577845bf94-5s6jj | 34 | 34% |
| api-gateway-577845bf94-snnj6 | 26 | 26% |
| **Total** | **100** | **100%** |

#### Balanceamento através do API Gateway

| Microsserviço | Réplica 1 | Réplica 2 | Total |
| :------------ | --------: | --------: | ----: |
| Inventory | 31 | 69 | 100 |
| Order | 75 | 25 | 100 |
| Payment | 41 | 59 | 100 |

#### Balanceamento direto via ClusterIP

| Microsserviço | Réplica 1 | Réplica 2 | Total |
| :------------ | --------: | --------: | ----: |
| Inventory | 45 | 55 | 100 |
| Order | 44 | 56 | 100 |
| Payment | 56 | 44 | 100 |

#### Análise dos resultados

Todas as réplicas receberam requisições durante os testes, demonstrando o funcionamento do balanceamento externo e interno do Kubernetes.

O balanceamento direto pelos Services ClusterIP apresentou uma distribuição mais uniforme, com desvio médio de 5,7 pontos percentuais em relação à distribuição teórica de 50% por réplica.

Nos testes realizados através do API Gateway, o desvio médio foi de 17,7 pontos percentuais. Essa diferença pode estar relacionada à reutilização de conexões HTTP pelo Spring Cloud Gateway.

O Kubernetes realiza a distribuição de conexões entre os endpoints disponíveis, não garantindo uma distribuição uniforme de requisições HTTP individuais.

Os testes validaram a distribuição de carga entre as réplicas, mas não avaliaram a capacidade máxima de processamento, latência ou desempenho sob carga concorrente.

## Gerenciamento de recursos

Os recursos computacionais são configurados individualmente para cada container.

### Requests

Representam a quantidade de recursos solicitada pelo container.

O scheduler utiliza esses valores durante o agendamento dos Pods.

### Limits

Representam os limites de recursos configurados para o container.

O excesso de CPU pode resultar em throttling. O excesso de memória pode resultar no encerramento do container por falta de memória.

### Recursos por réplica

| Componente  | CPU Request | CPU Limit | Memory Request | Memory Limit |
| :---------- | :---------: | :-------: | :------------: | :----------: |
| API Gateway |    100m     |   500m    |     256Mi      |    512Mi     |
| Inventory   |    100m     |   500m    |     256Mi      |    512Mi     |
| Order       |    100m     |   500m    |     256Mi      |    512Mi     |
| Payment     |    100m     |   500m    |     256Mi      |    512Mi     |
| Kafka       |    250m     |   1000m   |     768Mi      |    1536Mi    |

A unidade `1000m` corresponde a uma unidade de CPU.

### Recursos totais

| Componente  | Réplicas | CPU Request | CPU Limit | Memory Request | Memory Limit |
| :---------- | :------: | ----------: | --------: | -------------: | -----------: |
| API Gateway |    3     |        300m |     1500m |          768Mi |       1536Mi |
| Inventory   |    2     |        200m |     1000m |          512Mi |       1024Mi |
| Order       |    2     |        200m |     1000m |          512Mi |       1024Mi |
| Payment     |    2     |        200m |     1000m |          512Mi |       1024Mi |
| Kafka       |    1     |        250m |     1000m |          768Mi |       1536Mi |
| **Total**   |  **10**  |   **1150m** | **5500m** |     **3072Mi** |   **6144Mi** |

Esses valores não incluem os componentes internos do Kubernetes ou os containers temporários de inicialização.

### Configuração da JVM

| Aplicação   | Heap inicial | Heap máximo |
| :---------- | :----------: | :---------: |
| API Gateway |   128 MiB    |   256 MiB   |
| Inventory   |   128 MiB    |   256 MiB   |
| Order       |   128 MiB    |   256 MiB   |
| Payment     |   128 MiB    |   256 MiB   |
| Kafka       |   256 MiB    |   512 MiB   |

Os limites dos containers são superiores ao heap máximo porque a JVM também utiliza memória fora do heap.

## Armazenamento persistente

O Kafka utiliza um volume persistente provisionado pelo CSI Hostpath Driver.

```mermaid
flowchart TD
    S[StatefulSet] --> P[Pod kafka-broker-0]
    S --> C[PersistentVolumeClaim]
    C --> V[PersistentVolume]
    V --> H[Armazenamento local]
    P --> C
```

| Configuração          | Valor                       |
| :-------------------- | :-------------------------- |
| StorageClass          | `csi-hostpath-sc`           |
| PVC                   | `kafka-data-kafka-broker-0` |
| Capacidade solicitada | 5Gi                         |
| Access Mode           | ReadWriteOnce               |
| Mount Path            | `/var/lib/kafka/data`       |

Os microsserviços não utilizam volumes persistentes, pois as operações de negócio são simuladas e não armazenam estado persistente.

### Consultar os volumes

```powershell
kubectl get storageclass
kubectl get pvc
kubectl get pv
```

## Disponibilidade e recuperação

### Self-healing

Os Deployments mantêm a quantidade desejada de réplicas.

Caso um Pod seja removido ou falhe definitivamente, o Kubernetes pode criar uma nova réplica para restaurar o estado desejado.

As Liveness Probes permitem reiniciar containers que não estão funcionando corretamente.

### Falha de Node

Quando um Node fica indisponível, os Pods afetados podem ser substituídos e agendados em outros Nodes, considerando:

- Tempo de detecção da falha.
- Tolerâncias configuradas.
- Recursos disponíveis.
- Restrições de agendamento.
- Disponibilidade do Control Plane.
- Dependências de armazenamento.

O ambiente possui apenas um Control Plane e um broker Kafka. Portanto, não oferece alta disponibilidade completa do cluster ou da infraestrutura de mensageria.

### Atualização das aplicações

Os Deployments utilizam, por padrão, a estratégia RollingUpdate.

Essa estratégia permite substituir réplicas progressivamente durante uma atualização da aplicação.

A revisão explícita dos parâmetros de atualização será realizada na etapa de disponibilidade e recursos.

## Escalabilidade horizontal

### Escalabilidade manual

O Kubernetes permite modificar a quantidade de réplicas de um Deployment.

Exemplo:

```powershell
kubectl scale deployment/order-service --replicas=3
kubectl rollout status deployment/order-service
```

Para restaurar a configuração inicial:

```powershell
kubectl scale deployment/order-service --replicas=2
```

### Escalabilidade automática

O Horizontal Pod Autoscaler será configurado na etapa de balanceamento e disponibilidade.

O HPA permite ajustar a quantidade de réplicas de um Deployment com base nas métricas disponíveis.

| Recurso                               |   Status   |
| :------------------------------------ | :--------: |
| Deployments com múltiplas réplicas    |     ✅     |
| Requests e Limits                     |     ✅     |
| Distribuição preferencial entre Nodes |     ✅     |
| Escalabilidade manual                 | Disponível |
| Horizontal Pod Autoscaler             |     ⚪     |
| Testes de indisponibilidade           |     ⚪     |
| Testes de carga                       |     ⚪     |

O escalonamento automático ainda não está configurado.

No caso dos consumidores Kafka, o número de partições limita o paralelismo de consumo dentro de cada grupo.

## Validação

### Verificar Deployments

```powershell
kubectl get deployments
```

Estado esperado:

| Deployment        | Réplicas disponíveis |
| :---------------- | :------------------: |
| api-gateway       |         3/3          |
| inventory-service |         2/2          |
| order-service     |         2/2          |
| payment-service   |         2/2          |

### Verificar StatefulSet

```powershell
kubectl get statefulsets
```

O StatefulSet `kafka-broker` deve apresentar uma réplica disponível.

### Verificar Pods

```powershell
kubectl get pods -o wide
```

Todos os Pods permanentes devem apresentar `1/1 Running`.

O Pod temporário do Job `kafka-init` deve apresentar `Completed`, caso ainda esteja presente.

### Verificar Services

```powershell
kubectl get services
```

O API Gateway deve possuir um endereço externo após a inicialização do `minikube tunnel`.

### Testar endpoints

```powershell
curl.exe -i http://localhost:8765/api/gateway/instance
curl.exe -i http://localhost:8765/api/inventory/instance
curl.exe -i http://localhost:8765/api/orders/instance
curl.exe -i http://localhost:8765/api/payments/instance
```

### Testar distribuição de conexões

```powershell
$endpoints = @(
    'gateway',
    'inventory',
    'orders',
    'payments'
)

foreach ($endpoint in $endpoints) {
    Write-Host "`nEndpoint: $endpoint"

    1..100 | ForEach-Object {
        curl.exe -fsS "http://localhost:8765/api/$endpoint/instance"
    } | Group-Object | Select-Object Name, Count
}
```

Os identificadores retornados correspondem aos hostnames dos Pods responsáveis pelo atendimento.

Os resultados reais dos testes serão documentados durante a etapa de balanceamento e disponibilidade.

## Comandos de gerenciamento

### Minikube

| Comando                      | Finalidade                  |
| :--------------------------- | :-------------------------- |
| `minikube start`             | Inicializar o cluster       |
| `minikube stop`              | Interromper o cluster       |
| `minikube status`            | Consultar o estado          |
| `minikube node list`         | Listar Nodes                |
| `minikube node add`          | Adicionar um Node           |
| `minikube image ls`          | Listar imagens              |
| `minikube image load IMAGEM` | Carregar imagem             |
| `minikube tunnel`            | Disponibilizar LoadBalancer |
| `minikube dashboard`         | Abrir interface visual      |
| `minikube addons list`       | Listar addons               |

### Kubectl

| Comando                                         | Finalidade                           |
| :---------------------------------------------- | :----------------------------------- |
| `kubectl get nodes`                             | Listar Nodes                         |
| `kubectl get pods -o wide`                      | Listar Pods e sua distribuição       |
| `kubectl get deployments`                       | Listar Deployments                   |
| `kubectl get replicasets`                       | Listar ReplicaSets                   |
| `kubectl get statefulsets`                      | Listar StatefulSets                  |
| `kubectl get services`                          | Listar Services                      |
| `kubectl get endpointslices`                    | Consultar endpoints                  |
| `kubectl get jobs`                              | Listar Jobs                          |
| `kubectl get pvc`                               | Listar PersistentVolumeClaims        |
| `kubectl get pv`                                | Listar PersistentVolumes             |
| `kubectl top nodes`                             | Consultar utilização dos Nodes       |
| `kubectl top pods`                              | Consultar utilização dos Pods        |
| `kubectl describe pod POD`                      | Consultar detalhes do Pod            |
| `kubectl logs POD`                              | Consultar logs                       |
| `kubectl logs POD --previous`                   | Consultar logs do container anterior |
| `kubectl rollout status deployment/DEPLOYMENT`  | Acompanhar implantação               |
| `kubectl rollout restart deployment/DEPLOYMENT` | Reiniciar Deployment                 |
| `kubectl get events`                            | Consultar eventos do cluster         |

### Atualização de imagens locais

Após modificar o código de uma aplicação, é necessário reconstruir a imagem e disponibilizá-la novamente no Minikube.

Preferencialmente, utilize uma nova tag para evitar a reutilização de imagens antigas.

Exemplo:

```powershell
docker build -t order-service:1.1 ./order-service
minikube image load order-service:1.1
```

Atualize a imagem no manifesto do Deployment:

```yaml
image: order-service:1.1
```

Aplique a configuração:

```powershell
kubectl apply -f order-service/k8s/deployment.yaml
kubectl rollout status deployment/order-service
```

As instruções completas de inicialização estão disponíveis no [README](../README.md).

[Voltar ao README](../README.md)
