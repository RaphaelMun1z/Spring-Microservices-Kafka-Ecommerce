# Kubernetes

[Voltar ao README](../README.md)

> Status: planejado.

## Sumário

- [Recursos](#recursos)
- [Balanceamento de carga](#balanceamento-de-carga)
- [Distribuição dos Pods](#distribuição-dos-pods)
- [Escalabilidade](#escalabilidade)
- [Disponibilidade](#disponibilidade)
- [Arquivos de infraestrutura](#arquivos-de-infraestrutura)
- [Referência de comandos](#referência-de-comandos)

## Recursos

| Status | Nome                      | Recurso     | Service      | Réplicas |
| :----: | :------------------------ | :---------- | :----------- | :------: |
|   ⚪   | `api-gateway`             | Deployment  | LoadBalancer |    3     |
|   ⚪   | `inventory-service`       | Deployment  | ClusterIP    |    2     |
|   ⚪   | `order-service`           | Deployment  | ClusterIP    |    2     |
|   ⚪   | `payment-service`         | Deployment  | ClusterIP    |    2     |
|   ⚪   | `kafka-broker`            | StatefulSet | ClusterIP    |    1     |
|   ⚪   | `prometheus`              | Deployment  | ClusterIP    |    1     |
|   ⚪   | `grafana`                 | Deployment  | ClusterIP    |    1     |
|   ⚪   | `metrics-server`          | Deployment  | —            |    —     |
|   ⚪   | Horizontal Pod Autoscaler | HPA         | —            | Dinâmico |

### Responsabilidades

| Recurso       | Responsabilidade                                   |
| :------------ | :------------------------------------------------- |
| Deployment    | Gerenciamento das réplicas das aplicações          |
| StatefulSet   | Gerenciamento de aplicações com identidade estável |
| Pod           | Unidade de execução dos containers                 |
| Service       | Endereço estável e acesso aos endpoints            |
| EndpointSlice | Registro dos endpoints associados aos Services     |
| HPA           | Ajuste automático da quantidade de réplicas        |

## Balanceamento de carga

```mermaid
flowchart TD
    C[Cliente] --> LB[Gateway Service - LoadBalancer]

    LB --> G1[Gateway Pod 1]
    LB --> G2[Gateway Pod 2]
    LB --> G3[Gateway Pod 3]

    G1 --> R[Roteamento HTTP]
    G2 --> R
    G3 --> R

    R --> O[Order Service - ClusterIP]
    R --> I[Inventory Service - ClusterIP]
    R --> P[Payment Service - ClusterIP]

    O --> O1[Order Pod 1]
    O --> O2[Order Pod 2]

    I --> I1[Inventory Pod 1]
    I --> I2[Inventory Pod 2]

    P --> P1[Payment Pod 1]
    P --> P2[Payment Pod 2]
```

A caixa de roteamento representa uma responsabilidade interna de cada réplica do Gateway, não um componente independente.

| Nível   | Recurso              | Destino                               |
| :------ | :------------------- | :------------------------------------ |
| Externo | Service LoadBalancer | Réplicas do API Gateway               |
| Interno | Services ClusterIP   | Réplicas do microsserviço selecionado |

O Gateway seleciona o microsserviço por meio das rotas HTTP. A infraestrutura de rede do Kubernetes distribui as conexões entre os endpoints elegíveis do Service correspondente.

### Descoberta de serviços

```mermaid
flowchart LR
    G[API Gateway] --> D[DNS interno]
    D --> S[Order Service]
    S --> P1[Order Pod 1]
    S --> P2[Order Pod 2]
```

Representação lógica: o DNS resolve o endereço do Service, e a infraestrutura de rede encaminha as conexões aos Pods.

## Distribuição dos Pods

Exemplo de distribuição física em um cluster com três Nodes.

```mermaid
flowchart TB
    C[Cliente] --> LB[Gateway Service]

    subgraph Cluster[Cluster Kubernetes]
        subgraph N1[Node 1]
            G1[Gateway Pod 1]
            O1[Order Pod 1]
            P1[Payment Pod 1]
        end

        subgraph N2[Node 2]
            G2[Gateway Pod 2]
            O2[Order Pod 2]
            I1[Inventory Pod 1]
        end

        subgraph N3[Node 3]
            G3[Gateway Pod 3]
            I2[Inventory Pod 2]
            P2[Payment Pod 2]
        end
    end

    LB --> G1
    LB --> G2
    LB --> G3
```

A distribuição apresentada é ilustrativa. O Kubernetes Scheduler determina os Nodes de execução dos Pods conforme a disponibilidade de recursos e as restrições de agendamento.

## Escalabilidade

### Escalabilidade horizontal

| Aplicação   | Réplicas iniciais |
| :---------- | :---------------: |
| API Gateway |         3         |
| Inventory   |         2         |
| Order       |         2         |
| Payment     |         2         |

Os Deployments permitem ajustar a quantidade desejada de réplicas sem alterar os endereços dos Services.

### Horizontal Pod Autoscaler

Configuração inicial proposta para o Order Service:

| Propriedade              | Valor           |
| :----------------------- | :-------------- |
| Deployment               | `order-service` |
| Métrica                  | CPU             |
| Meta média de utilização | 70%             |
| Mínimo de réplicas       | 2               |
| Máximo de réplicas       | 5               |

O HPA depende das métricas disponibilizadas pelo Metrics Server e, para metas percentuais de CPU, dos recursos solicitados pelos containers.

## Disponibilidade

| Mecanismo                   | Responsabilidade                                         |
| :-------------------------- | :------------------------------------------------------- |
| Self-healing                | Restabelecimento da quantidade desejada de réplicas      |
| Liveness Probe              | Identificação de containers que precisam ser reiniciados |
| Readiness Probe             | Identificação das instâncias aptas a receber tráfego     |
| Startup Probe               | Proteção de aplicações durante a inicialização           |
| Topology Spread Constraints | Distribuição de Pods entre domínios de topologia         |

A disponibilidade depende da existência de recursos suficientes e da distribuição das réplicas entre os Nodes.

## Arquivos de infraestrutura

### Aplicações

```text
k8s/
├── deployment.yaml
├── service.yaml
└── hpa.yaml
```

| Arquivo           | Responsabilidade                      |
| :---------------- | :------------------------------------ |
| `deployment.yaml` | Imagem, réplicas, recursos e probes   |
| `service.yaml`    | Exposição, descoberta e balanceamento |
| `hpa.yaml`        | Escalabilidade horizontal automática  |

### Kafka

```text
infrastructure/kafka/
├── statefulset.yaml
├── service.yaml
└── topics.yaml
```

| Arquivo            | Responsabilidade                                           |
| :----------------- | :--------------------------------------------------------- |
| `statefulset.yaml` | Execução do broker                                         |
| `service.yaml`     | Comunicação com o broker                                   |
| `topics.yaml`      | Provisionamento dos tópicos por Job ou recurso equivalente |

### Principais propriedades

| Propriedade          | Responsabilidade                            |
| :------------------- | :------------------------------------------ |
| `replicas`           | Quantidade desejada de Pods                 |
| `selector`           | Seleção dos Pods por labels                 |
| `template`           | Modelo de criação dos Pods                  |
| `image`              | Imagem utilizada pelo container             |
| `imagePullPolicy`    | Política de obtenção da imagem              |
| `containerPort`      | Porta declarada do container                |
| `port`               | Porta disponibilizada pelo Service          |
| `targetPort`         | Porta de destino no Pod                     |
| `resources.requests` | Recursos solicitados para agendamento       |
| `resources.limits`   | Limites de utilização de recursos           |
| `livenessProbe`      | Verificação de funcionamento                |
| `readinessProbe`     | Verificação de disponibilidade para tráfego |
| `startupProbe`       | Verificação de inicialização                |

## Referência de comandos

### Inspeção de recursos

| Comando                      | Finalidade                   |
| :--------------------------- | :--------------------------- |
| `kubectl get nodes`          | Listar Nodes                 |
| `kubectl get deployments`    | Listar Deployments           |
| `kubectl get statefulsets`   | Listar StatefulSets          |
| `kubectl get pods -o wide`   | Consultar Pods, IPs e Nodes  |
| `kubectl get services`       | Consultar Services           |
| `kubectl get endpointslices` | Consultar endpoints          |
| `kubectl logs POD`           | Consultar logs               |
| `kubectl describe pod POD`   | Consultar detalhes de um Pod |

### Escalabilidade e recuperação

| Comando                                                                  | Finalidade                           |
| :----------------------------------------------------------------------- | :----------------------------------- |
| `kubectl scale deployment order-service --replicas=5`                    | Alterar a quantidade de réplicas     |
| `kubectl scale deployment order-service --replicas=2`                    | Restabelecer a quantidade inicial    |
| `kubectl delete pod POD`                                                 | Simular a perda de uma instância     |
| `kubectl get pods -w`                                                    | Monitorar alterações nos Pods        |
| `kubectl get endpointslices -l kubernetes.io/service-name=order-service` | Consultar endpoints do Order Service |

### HPA

| Comando                                 | Finalidade                         |
| :-------------------------------------- | :--------------------------------- |
| `minikube addons enable metrics-server` | Habilitar métricas de recursos     |
| `kubectl top pods`                      | Consultar consumo de CPU e memória |
| `kubectl get hpa`                       | Consultar estado do HPA            |
| `kubectl get hpa -w`                    | Monitorar o HPA                    |

### Teste de distribuição

```powershell
1..100 | ForEach-Object {
    curl.exe -fsS http://127.0.0.1:8765/api/orders/instance
} | Group-Object | Select-Object Count, Name
```

O comando agrupa as respostas pelo identificador da instância responsável pelo processamento.

O endereço deve corresponder ao IP externo atribuído ao Gateway. A distribuição pode ser influenciada pela reutilização de conexões HTTP.