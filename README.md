# Ecommerce — Microsserviços com Kubernetes e Kafka

<div align="center">
  <img src="https://img.shields.io/badge/status-em%20desenvolvimento-EAB308?style=for-the-badge" alt="Status">
  <img src="https://img.shields.io/badge/Java-25-E76F00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java">
  <img src="https://img.shields.io/badge/Spring%20Boot-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot">
  <img src="https://img.shields.io/badge/Kubernetes-326CE5?style=for-the-badge&logo=kubernetes&logoColor=white" alt="Kubernetes">
  <img src="https://img.shields.io/badge/Apache%20Kafka-KRaft-231F20?style=for-the-badge&logo=apachekafka&logoColor=white" alt="Kafka">
  <img src="https://img.shields.io/badge/Docker-2496ED?style=for-the-badge&logo=docker&logoColor=white" alt="Docker">
</div>

## Sumário

- [Documentação](#documentação)
- [Portas e serviços](#portas-e-serviços)
    - [Infraestrutura de apoio](#infraestrutura-de-apoio)
    - [Microsserviços](#microsserviços)
- [Stack tecnológica](#stack-tecnológica)
- [Endpoints](#endpoints)
    - [APIs REST](#apis-rest)
    - [OpenAPI e Swagger](#openapi-e-swagger)
    - [Monitoramento](#monitoramento)
- [Inicialização do projeto](#inicialização-do-projeto)
    - [Pré-requisitos](#pré-requisitos)
    - [Ambiente local](#ambiente-local)
    - [Ambiente Kubernetes](#ambiente-kubernetes)

## Documentação

| Documento                                | Conteúdo                                                       |
| :--------------------------------------- | :------------------------------------------------------------- |
| [Arquitetura](docs/ARCHITECTURE.md)      | Arquitetura, microsserviços, estrutura de pacotes e ambientes  |
| [Apache Kafka](docs/KAFKA.md)            | Fluxo de eventos, tópicos e grupos de consumidores             |
| [Kubernetes](docs/KUBERNETES.md)         | Recursos, distribuição de Pods, balanceamento e escalabilidade |
| [Observabilidade](docs/OBSERVABILITY.md) | Monitoramento, métricas e verificações de saúde                |

## Portas e serviços

**Legenda:** ✅ Concluído · 🟡 Em desenvolvimento · ⚪ Pendente

### Infraestrutura de apoio

| Status | Componente            | Porta  | Papel                        |
| :----: | :-------------------- | :----: | :--------------------------- |
|   ✅   | Spring Cloud Gateway  | `8765` | Roteamento HTTP              |
|   ✅   | Apache Kafka (KRaft)  | `9092` | Mensageria                   |
|   🟡   | Docker                |   —    | Containerização              |
|   ⚪   | Kubernetes (Minikube) |   —    | Orquestração e balanceamento |
|   ⚪   | Prometheus            | `9090` | Coleta de métricas           |
|   ⚪   | Grafana               | `3000` | Visualização de métricas     |

### Microsserviços

| Status | Microsserviço     | Porta  | Papel                       |
| :----: | :---------------- | :----: | :-------------------------- |
|   🟡   | Inventory Service | `8200` | Gestão de estoque           |
|   🟡   | Order Service     | `8300` | Gestão de pedidos           |
|   🟡   | Payment Service   | `8400` | Processamento de pagamentos |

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

### Observabilidade

- Metrics Server
- Micrometer
- Prometheus
- Grafana

## Endpoints

### APIs REST

| Status | Método | Endpoint                  | Serviço   |
| :----: | :----: | :------------------------ | :-------- |
|   ✅   |  GET   | `/api/gateway/instance`   | Gateway   |
|   ✅   |  GET   | `/api/inventory/instance` | Inventory |
|   ✅   |  GET   | `/api/orders/instance`    | Order     |
|   ✅   |  GET   | `/api/payments/instance`  | Payment   |
|   ⚪   |  POST  | `/api/orders`             | Order     |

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

Consulte os endpoints e métricas disponíveis na [documentação de observabilidade](docs/OBSERVABILITY.md).

## Inicialização do projeto

### Pré-requisitos

| Ferramenta     | Ambiente           |
| :------------- | :----------------- |
| JDK 25         | Local / Kubernetes |
| Maven          | Local / Kubernetes |
| IntelliJ IDEA  | Local              |
| Docker         | Local / Kubernetes |
| Docker Compose | Local              |
| Minikube       | Kubernetes         |
| Kubectl        | Kubernetes         |

### Ambiente local

#### 1. Inicialize o Kafka

Na raiz do projeto:

```powershell
docker compose -f infrastructure/kafka/compose.yaml up -d
```

Verifique se o container `kafka-broker` está saudável:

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

Os tópicos existentes são preservados entre reinicializações devido à utilização de um volume persistente.

Consulte a [documentação do Kafka](docs/KAFKA.md) para informações sobre os tópicos, listeners e grupos de consumidores.

#### 3. Inicialize as aplicações

1. Abra o diretório `ecommerce` no IntelliJ IDEA.
2. Autorize a importação dos quatro projetos Maven.
3. Configure o JDK 25.
4. Selecione o perfil `dev` nas configurações Spring Boot.
5. Execute a configuração Compound `Ecommerce`.

Caso a configuração Compound não esteja disponível, acesse `Run → Edit Configurations → + → Compound` e adicione as configurações de execução das quatro aplicações.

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

Interrompa a execução das aplicações no IntelliJ e execute:

```powershell
docker compose -f infrastructure/kafka/compose.yaml down
```

Os tópicos e mensagens armazenados no volume Docker serão preservados.

### Ambiente Kubernetes

> Disponível após a implementação dos Dockerfiles e manifests.

<details>
<summary>Instruções de inicialização</summary>

#### 1. Inicialize o cluster

```powershell
minikube start --driver=docker
```

#### 2. Construa as imagens

Na raiz do projeto:

```powershell
$services = @(
    'api-gateway',
    'inventory-service',
    'order-service',
    'payment-service'
)

foreach ($service in $services) {
    Push-Location $service

    try {
        mvn clean package -DskipTests

        if ($LASTEXITCODE -ne 0) {
            throw "Falha no build de $service"
        }

        docker build -t "${service}:1.0" .

        if ($LASTEXITCODE -ne 0) {
            throw "Falha na imagem de $service"
        }

        minikube image load "${service}:1.0"

        if ($LASTEXITCODE -ne 0) {
            throw "Falha ao carregar $service"
        }
    } finally {
        Pop-Location
    }
}
```

#### 3. Inicialize o Kafka

```powershell
kubectl apply -f infrastructure/kafka/service.yaml
kubectl apply -f infrastructure/kafka/statefulset.yaml
```

Aguarde a inicialização do broker:

```powershell
kubectl rollout status statefulset/kafka-broker
```

Provisione os tópicos:

```powershell
kubectl apply -f infrastructure/kafka/topics.yaml
```

#### 4. Implante as aplicações

```powershell
kubectl apply -f api-gateway/k8s/
kubectl apply -f inventory-service/k8s/
kubectl apply -f order-service/k8s/
kubectl apply -f payment-service/k8s/
```

As aplicações utilizarão o perfil `k8s`.

#### 5. Disponibilize o API Gateway

Em outro terminal:

```powershell
minikube tunnel
```

Consulte o endereço externo:

```powershell
kubectl get service api-gateway
```

#### 6. Verifique os recursos

```powershell
kubectl get nodes
kubectl get pods -o wide
kubectl get deployments
kubectl get statefulsets
kubectl get services
```

</details>
