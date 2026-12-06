# Ecommerce — Microsserviços com Kubernetes e Kafka

<div align="center">
  <img src="https://img.shields.io/badge/status-em%20desenvolvimento-EAB308?style=for-the-badge" alt="Status">
  <img src="https://img.shields.io/badge/Java-25-E76F00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java">
  <img src="https://img.shields.io/badge/Spring%20Boot-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot">
  <img src="https://img.shields.io/badge/Kubernetes-326CE5?style=for-the-badge&logo=kubernetes&logoColor=white" alt="Kubernetes">
  <img src="https://img.shields.io/badge/Apache%20Kafka-KRaft-231F20?style=for-the-badge&logo=apachekafka&logoColor=white" alt="Kafka">
  <img src="https://img.shields.io/badge/Docker-2496ED?style=for-the-badge&logo=docker&logoColor=white" alt="Docker">
</div>

Projeto acadêmico de comércio eletrônico desenvolvido para o estudo de arquiteturas de microsserviços, comunicação assíncrona, balanceamento de carga, escalabilidade horizontal e disponibilidade utilizando Spring Boot, Apache Kafka e Kubernetes.

## Sumário

- [Documentação](#documentação)
- [Portas e serviços](#portas-e-serviços)
    - [Infraestrutura de apoio](#infraestrutura-de-apoio)
    - [Microsserviços](#microsserviços)
    - [Recursos do Kubernetes](#recursos-do-kubernetes)
- [Stack tecnológica](#stack-tecnológica)
- [Endpoints](#endpoints)
    - [APIs REST](#apis-rest)
    - [OpenAPI e Swagger](#openapi-e-swagger)
    - [Monitoramento](#monitoramento)
- [Inicialização do projeto](#inicialização-do-projeto)
    - [Pré-requisitos](#pré-requisitos)
    - [Ambiente local](#ambiente-local)
    - [Ambiente Docker](#ambiente-docker)
    - [Ambiente Kubernetes](#ambiente-kubernetes)
- [Progresso do projeto](#progresso-do-projeto)

## Documentação

| Documento                                | Conteúdo                                                       |
| :--------------------------------------- | :------------------------------------------------------------- |
| [Arquitetura](docs/ARCHITECTURE.md)      | Arquitetura, microsserviços, estrutura de pacotes e ambientes  |
| [Apache Kafka](docs/KAFKA.md)            | Fluxo de eventos, tópicos, listeners e grupos de consumidores  |
| [Kubernetes](docs/KUBERNETES.md)         | Recursos, distribuição de Pods, balanceamento e escalabilidade |
| [Observabilidade](docs/OBSERVABILITY.md) | Monitoramento, métricas e verificações de saúde                |

## Portas e serviços

**Legenda:** ✅ Concluído · 🟡 Em desenvolvimento · ⚪ Pendente

### Infraestrutura de apoio

| Status | Componente            | Porta  | Papel                        |
| :----: | :-------------------- | :----: | :--------------------------- |
|   ✅   | Spring Cloud Gateway  | `8765` | Roteamento HTTP              |
|   ✅   | Apache Kafka (KRaft)  | `9092` | Mensageria                   |
|   ✅   | Docker                |   —    | Containerização              |
|   ✅   | Docker Compose        |   —    | Orquestração local           |
|   ✅   | Kubernetes (Minikube) |   —    | Orquestração e balanceamento |
|   ⚪   | Prometheus            | `9090` | Coleta de métricas           |
|   ⚪   | Grafana               | `3000` | Visualização de métricas     |

### Microsserviços

| Status | Microsserviço     | Porta  | Papel                       |
| :----: | :---------------- | :----: | :-------------------------- |
|   ✅   | Inventory Service | `8200` | Gestão de estoque           |
|   ✅   | Order Service     | `8300` | Gestão de pedidos           |
|   ✅   | Payment Service   | `8400` | Processamento de pagamentos |

As operações de negócio são simuladas, sem persistência em banco de dados ou integração com sistemas financeiros externos.

### Recursos do Kubernetes

| Componente        | Recurso     | Réplicas | Service      |
| :---------------- | :---------- | :------: | :----------- |
| API Gateway       | Deployment  |    3     | LoadBalancer |
| Inventory Service | Deployment  |    2     | ClusterIP    |
| Order Service     | Deployment  |    2     | ClusterIP    |
| Payment Service   | Deployment  |    2     | ClusterIP    |
| Kafka Broker      | StatefulSet |    1     | ClusterIP    |
| Kafka Headless    | Service     |    —     | Headless     |
| Kafka Init        | Job         |    —     | —            |

A configuração inicial contempla dez Pods permanentes, além do Pod temporário responsável pelo provisionamento dos tópicos Kafka.

## Stack tecnológica

### Backend

- Java 25
- Spring Boot
- Spring Web
- Spring Cloud Gateway (Server WebFlux)
- Spring for Apache Kafka
- Spring Boot Actuator
- Jakarta Validation
- OpenAPI / Springdoc
- Maven

### Infraestrutura

- Apache Kafka 4.1.1 (KRaft)
- Docker
- Docker Compose
- Kubernetes
- Minikube
- Kubectl
- CSI Hostpath Driver

### Observabilidade

- Spring Boot Actuator
- Metrics Server
- Micrometer
- Prometheus (planejado)
- Grafana (planejado)

## Endpoints

### APIs REST

| Status | Método | Endpoint                  | Serviço   |
| :----: | :----: | :------------------------ | :-------- |
|   ✅   |  GET   | `/api/gateway/instance`   | Gateway   |
|   ✅   |  GET   | `/api/inventory/instance` | Inventory |
|   ✅   |  GET   | `/api/orders/instance`    | Order     |
|   ✅   |  GET   | `/api/payments/instance`  | Payment   |
|   ✅   |  POST  | `/api/orders`             | Order     |
|   ✅   |  POST  | `/api/inventory/reserve`  | Inventory |
|   ✅   |  POST  | `/api/payments`           | Payment   |

### OpenAPI e Swagger

**Swagger UI:** [http://localhost:8765/swagger-ui.html](http://localhost:8765/swagger-ui.html)

| Status | API               | Especificação OpenAPI |
| :----: | :---------------- | :-------------------- |
|   ✅   | API Gateway       | `/v3/api-docs`        |
|   ✅   | Inventory Service | `/docs/inventory`     |
|   ✅   | Order Service     | `/docs/orders`        |
|   ✅   | Payment Service   | `/docs/payments`      |

As especificações OpenAPI são geradas individualmente pelas aplicações e centralizadas no API Gateway.

### Monitoramento

| Status | Endpoint                     | Finalidade                |
| :----: | :--------------------------- | :------------------------ |
|   ✅   | `/actuator/health`           | Estado geral da aplicação |
|   ✅   | `/actuator/health/liveness`  | Verificação de atividade  |
|   ✅   | `/actuator/health/readiness` | Disponibilidade           |
|   ✅   | `/actuator/info`             | Informações da aplicação  |
|   ✅   | `/actuator/metrics`          | Métricas da aplicação     |
|   ⚪   | `/actuator/prometheus`       | Exportação de métricas    |

Os endpoints Actuator estão disponíveis nas respectivas aplicações e não são necessariamente expostos pelo API Gateway.

Consulte a [documentação de observabilidade](docs/OBSERVABILITY.md).

## Inicialização do projeto

### Pré-requisitos

| Ferramenta           | Ambiente                    |
| :------------------- | :-------------------------- |
| JDK 25               | Local                       |
| Maven                | Local                       |
| IntelliJ IDEA        | Local (opcional)            |
| Docker               | Local / Docker / Kubernetes |
| Docker Compose 2.20+ | Local / Docker / Kubernetes |
| Minikube             | Kubernetes                  |
| Kubectl              | Kubernetes                  |

Todos os comandos devem ser executados no diretório `ecommerce/`, que contém o arquivo `compose.yaml` geral.

Os ambientes são alternativas de execução. Evite executá-los simultaneamente para não causar conflitos de portas e consumo excessivo de recursos.

### Ambiente local

<details>
<summary>Instruções de inicialização pelo IntelliJ IDEA</summary>

#### 1. Inicialize o Kafka

```powershell
docker compose -f infrastructure/kafka/compose.yaml up -d
```

Verifique se o container está saudável:

```powershell
docker ps
```

#### 2. Provisione os tópicos

```powershell
$topics = @(
    'order.created',
    'inventory.reserved',
    'payment.completed'
)

foreach ($topic in $topics) {
    docker exec kafka-broker /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-broker:29092 --create --if-not-exists --topic $topic --partitions 3 --replication-factor 1

    if ($LASTEXITCODE -ne 0) {
        throw "Falha ao criar o topico $topic"
    }
}
```

Consulte a [documentação do Kafka](docs/KAFKA.md) para informações sobre os tópicos, listeners e grupos de consumidores.

#### 3. Inicialize as aplicações

1. Abra o diretório `ecommerce` no IntelliJ IDEA.
2. Importe os quatro projetos Maven.
3. Configure o JDK 25.
4. Selecione o perfil `dev` nas configurações Spring Boot.
5. Execute a configuração Compound `Ecommerce`.

Caso a configuração Compound não esteja disponível, acesse `Run → Edit Configurations → + → Compound` e adicione as quatro aplicações.

| Recurso      | Endereço                              |
| :----------- | :------------------------------------ |
| API Gateway  | http://localhost:8765                 |
| Swagger UI   | http://localhost:8765/swagger-ui.html |
| Kafka Broker | localhost:9092                        |

#### 4. Valide a inicialização

```powershell
curl.exe http://localhost:8765/api/gateway/instance
curl.exe http://localhost:8765/api/inventory/instance
curl.exe http://localhost:8765/api/orders/instance
curl.exe http://localhost:8765/api/payments/instance
```

#### 5. Encerre a execução

Interrompa as aplicações no IntelliJ e execute:

```powershell
docker compose -f infrastructure/kafka/compose.yaml down
```

Os tópicos e mensagens armazenados no volume Docker serão preservados.

</details>

### Ambiente Docker

<details>
<summary>Instruções de inicialização pelo Docker Compose</summary>

#### 1. Encerre o ambiente local

Caso o Kafka isolado esteja em execução:

```powershell
docker compose -f infrastructure/kafka/compose.yaml down
```

Interrompa também as aplicações executadas pelo IntelliJ.

#### 2. Valide a configuração

```powershell
docker compose config --quiet
```

#### 3. Construa as imagens e inicialize os containers

```powershell
docker compose up -d --build
```

Os Dockerfiles utilizam Multi-stage Build. A compilação Maven ocorre dentro dos containers de build, dispensando a compilação manual das aplicações.

O serviço `kafka-init` provisiona automaticamente os tópicos antes da inicialização dos microsserviços.

As aplicações utilizarão o perfil `docker`.

#### 4. Verifique os containers

```powershell
docker compose ps -a
```

O Kafka deve apresentar o estado `healthy`, enquanto o serviço `kafka-init` deve apresentar `Exited (0)`.

#### 5. Acesse as aplicações

| Recurso      | Endereço                              |
| :----------- | :------------------------------------ |
| API Gateway  | http://localhost:8765                 |
| Swagger UI   | http://localhost:8765/swagger-ui.html |
| Kafka Broker | localhost:9092                        |

As portas HTTP dos microsserviços não são publicadas diretamente na máquina hospedeira.

#### 6. Acompanhe os logs

```powershell
docker compose logs -f
```

Para acompanhar apenas o fluxo de negócio:

```powershell
docker compose logs -f order-service inventory-service payment-service
```

#### 7. Encerre a execução

```powershell
docker compose down
```

Não utilize `down -v` caso deseje preservar os dados do Kafka.

Os volumes do ambiente Docker geral e do Kafka isolado podem ser diferentes devido aos nomes dos projetos Compose.

</details>

### Ambiente Kubernetes

<details>
<summary>Instruções de inicialização no Minikube</summary>

#### 1. Encerre o ambiente Docker

```powershell
docker compose down
docker compose -f infrastructure/kafka/compose.yaml down
```

Mantenha o Docker Desktop em execução.

O Kubernetes integrado ao Docker Desktop não é necessário para a utilização do Minikube.

#### 2. Inicialize o cluster

Para criar um novo cluster:

```powershell
minikube start --driver=docker --nodes=2 --cpus=2 --memory=4096
```

Caso o cluster já exista:

```powershell
minikube start
```

Verifique o contexto e os Nodes:

```powershell
kubectl config use-context minikube
kubectl get nodes -o wide
```

Caso o cluster existente possua apenas um Node, adicione outro:

```powershell
minikube node add
```

#### 3. Habilite os addons

```powershell
minikube addons enable csi-hostpath-driver
minikube addons enable metrics-server
```

Verifique a classe de armazenamento:

```powershell
kubectl get storageclass
```

A StorageClass `csi-hostpath-sc` será utilizada pelo Kafka.

#### 4. Construa e carregue as imagens

```powershell
docker compose build

if ($LASTEXITCODE -ne 0) {
    throw "Falha na construcao das imagens"
}
```

```powershell
$images = @(
    'api-gateway:1.0',
    'inventory-service:1.0',
    'order-service:1.0',
    'payment-service:1.0'
)

foreach ($image in $images) {
    minikube image load $image

    if ($LASTEXITCODE -ne 0) {
        throw "Falha ao carregar $image"
    }
}
```

```powershell
docker pull apache/kafka:4.1.1
minikube image load apache/kafka:4.1.1
```

Verifique as imagens:

```powershell
minikube image ls
```

#### 5. Inicialize o Kafka

```powershell
kubectl apply -f infrastructure/kafka/service.yaml
kubectl apply -f infrastructure/kafka/statefulset.yaml
```

Aguarde a inicialização do broker:

```powershell
kubectl rollout status statefulset/kafka-broker --timeout=360s
```

Provisione os tópicos:

```powershell
kubectl apply -f infrastructure/kafka/topics.yaml
kubectl wait --for=condition=complete job/kafka-init --timeout=600s
kubectl logs job/kafka-init
```

#### 6. Implante os microsserviços

```powershell
kubectl apply -f inventory-service/k8s/
kubectl apply -f order-service/k8s/
kubectl apply -f payment-service/k8s/
```

Aguarde a disponibilidade das réplicas:

```powershell
kubectl rollout status deployment/inventory-service --timeout=360s
kubectl rollout status deployment/order-service --timeout=360s
kubectl rollout status deployment/payment-service --timeout=360s
```

#### 7. Implante o API Gateway

```powershell
kubectl apply -f api-gateway/k8s/
kubectl rollout status deployment/api-gateway --timeout=360s
```

As aplicações utilizarão o perfil `k8s`.

#### 8. Disponibilize o acesso externo

Em outro terminal, execute:

```powershell
minikube tunnel
```

Mantenha o terminal aberto durante a execução.

Consulte o endereço externo:

```powershell
kubectl get service api-gateway
```

No ambiente Windows com Docker como driver, o endereço esperado é `127.0.0.1`.

| Recurso     | Endereço                              |
| :---------- | :------------------------------------ |
| API Gateway | http://localhost:8765                 |
| Swagger UI  | http://localhost:8765/swagger-ui.html |

Caso seja atribuído outro endereço externo, utilize-o no lugar de `localhost`.

#### 9. Verifique os recursos

```powershell
kubectl get nodes -o wide
kubectl get deployments
kubectl get replicasets
kubectl get statefulsets
kubectl get pods -o wide
kubectl get services
kubectl get endpointslices
kubectl get jobs
kubectl get pvc
kubectl get pv
```

Verifique o consumo de recursos:

```powershell
kubectl top nodes
kubectl top pods
```

#### 10. Valide os endpoints

```powershell
curl.exe http://localhost:8765/api/gateway/instance
curl.exe http://localhost:8765/api/inventory/instance
curl.exe http://localhost:8765/api/orders/instance
curl.exe http://localhost:8765/api/payments/instance
```

Realize um teste inicial de distribuição de carga:

```powershell
1..100 | ForEach-Object {
    curl.exe -fsS http://localhost:8765/api/gateway/instance
} | Group-Object | Select-Object Name, Count
```

#### 11. Acompanhe os logs

```powershell
kubectl logs -l app=api-gateway --prefix=true --tail=100
kubectl logs -l app=order-service --prefix=true --tail=100
kubectl logs -l app=inventory-service --prefix=true --tail=100
kubectl logs -l app=payment-service --prefix=true --tail=100
```

#### 12. Encerre a execução

Interrompa o `minikube tunnel` com `Ctrl+C`.

Em seguida:

```powershell
minikube stop
```

Os recursos do cluster serão preservados para a próxima inicialização.

</details>

## Progresso do projeto

| Status | Etapa | Descrição                             |
| :----: | :---- | :------------------------------------ |
|   ✅   | 1     | OpenAPI e Swagger                     |
|   ✅   | 2     | Infraestrutura Kafka                  |
|   ✅   | 3     | Regras de negócio                     |
|   ✅   | 4     | Comunicação assíncrona                |
|   ✅   | 5     | Containerização                       |
|   🟡   | 6     | Implantação e validação do Kubernetes |
|   ⚪   | 7     | Balanceamento e disponibilidade       |
|   ⚪   | 8     | Observabilidade                       |
|   ⚪   | 9     | Validação final                       |
