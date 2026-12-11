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
- [Estrutura do projeto](#estrutura-do-projeto)
- [Migração e rollback](#migração-e-rollback)
- [Experimentos](#experimentos)
    - [Execução k6](#execução-k6)
    - [Resultados após a migração](#resultados-após-a-migração)

## Documentação

| Documento                                | Conteúdo                                                       |
| :--------------------------------------- | :------------------------------------------------------------- |
| [Arquitetura](#arquitetura)      | Arquitetura, microsserviços, estrutura de pacotes e ambientes  |
| [Apache Kafka](#apache-kafka)            | Fluxo de eventos, tópicos, listeners e grupos de consumidores  |
| [Kubernetes](#kubernetes)         | Recursos, distribuição de Pods, balanceamento e escalabilidade |
| [Observabilidade](#observabilidade) | Monitoramento, métricas e verificações de saúde                |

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
|   ✅   | Prometheus            | `9090` | Coleta de métricas           |
|   ✅   | Grafana               | `3000` | Visualização de métricas     |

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
| Inventory Service | Deployment  |    2     | Headless    |
| Order Service     | Deployment  |    2     | Headless    |
| Payment Service   | Deployment  |    2     | Headless    |
| Kafka Broker      | StatefulSet |    1     | ClusterIP    |
| Kafka Headless    | Service     |    —     | Headless     |
| Kafka Init        | Job         |    —     | —            |

Com as escalas mínimas, as quatro aplicações e o broker somam dez Pods. Prometheus e Grafana acrescentam dois. O Job de provisionamento termina após criar os tópicos.

## Stack tecnológica

### Backend

- Java 25
- Spring Boot 4.2.0
- Spring Web
- Spring Cloud 2026.0.0, Gateway Server WebFlux, Kubernetes Fabric8 e LoadBalancer 5.1.0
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

### Instrumentação

- Spring Boot Actuator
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

Consulte a [documentação de observabilidade](#observabilidade).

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

Consulte a [documentação do Kafka](#apache-kafka) para informações sobre os tópicos, listeners e grupos de consumidores.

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
    'api-gateway:1.3',
    'inventory-service:1.2',
    'order-service:1.2',
    'payment-service:1.2'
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

## Arquitetura

```mermaid
flowchart TD
    C[Cliente] --> L[Service LoadBalancer]
    L --> G[Réplicas do Gateway]
    K[API Kubernetes / Endpoints] -->|Pods prontos| G
    G -->|Round Robin por serviço| O[Pods Order]
    G -->|Round Robin por serviço| I[Pods Inventory]
    G -->|Round Robin por serviço| P[Pods Payment]
    O -->|order.created via Kafka| I
    I -->|inventory.reserved via Kafka| P
    P -->|payment.completed via Kafka| O
```

Cada Gateway mantém um contador independente por serviço. Em uma lista estável, três destinos recebem A, B, C, A, B, C, com posição inicial variável. O perfil k8s usa o modo POD do starter Fabric8, informers de Services e Endpoints no namespace e endereços prontos. O Spring Cloud LoadBalancer usa RoundRobinLoadBalancer como implementação padrão por serviço. Cada requisição resolve a URI lb:// antes do envio HTTP ao endereço e à porta do Pod. A desativação do cache adicional do LoadBalancer evita somar seu TTL ao tempo de propagação dos eventos. Um Pod pode falhar entre a seleção e a entrega. Nenhum filtro Retry foi adicionado às rotas de escrita. As rotas de documentação compartilham o contador do respectivo serviço. Os perfis dev e docker conservam URLs HTTP fixas. Os Services headless preservam o DNS e o seletor, com clusterIP igual a None. O Service LoadBalancer externo distribui conexões entre Gateways; reutilizar uma conexão pode manter o mesmo Gateway.

### Exemplo de criação de pedido

```json
{
	"items": [
		{
			"productId": "PROD-001",
			"quantity": 2
		},
		{
			"productId": "PROD-002",
			"quantity": 1
		}
	],
	"paymentMethod": "PIX"
}
```

### Catálogo simulado

| Produto  | Preço unitário | Estoque inicial simulado |
| :------- | -------------: | -----------------------: |
| PROD-001 |      R$ 150,00 |                      100 |
| PROD-002 |      R$ 200,00 |                       50 |
| PROD-003 |      R$ 350,00 |                       30 |
| PROD-004 |       R$ 89,90 |                       80 |
| PROD-005 |       R$ 49,90 |                      200 |

O exemplo apresentado possui valor total de R$ 500,00.

## Estrutura do projeto

```text
README.md
ecommerce/
├── api-gateway/         # Maven, Dockerfile e manifests com RBAC
├── inventory-service/
├── order-service/
├── payment-service/
├── infrastructure/
│   ├── kafka/
│   └── observability/
├── tests/k6/
└── compose.yaml
```
Cada aplicação corresponde a um projeto Maven independente.

Não existe um `pom.xml` compartilhado na raiz do projeto.


## Microsserviços

### API Gateway

Responsável por centralizar o acesso HTTP às aplicações.

Principais responsabilidades:

- Roteamento de requisições.
- Centralização das especificações OpenAPI.
- Disponibilização do Swagger UI.
- Tratamento de erros de comunicação.
- Configuração de timeouts.
- Identificação da instância responsável pelo atendimento.

| Configuração | Valor                               |
| :----------- | :---------------------------------- |
| Porta        | `8765`                              |
| Tecnologia   | Spring Cloud Gateway Server WebFlux |
| Réplicas     | 3                                   |
| Service      | LoadBalancer                        |
| Comunicação  | HTTP                                |

### Inventory Service

Responsável pela simulação da gestão e reserva de estoque.

Principais responsabilidades:

- Validação dos produtos solicitados.
- Verificação da disponibilidade de estoque.
- Agrupamento das quantidades solicitadas.
- Processamento de reservas.
- Consumo de eventos de criação de pedidos.
- Publicação de eventos de reserva de estoque.

| Configuração     | Valor                     |
| :--------------- | :------------------------ |
| Porta            | `8200`                    |
| Réplicas         | 2                         |
| Service          | Headless                 |
| Consumer Group   | `inventory-service-group` |
| Evento consumido | `order.created`           |
| Evento publicado | `inventory.reserved`      |

As quantidades de estoque são simuladas em memória. As reservas não realizam decremento persistente de estoque.

### Order Service

Responsável pela criação de pedidos e pelo acompanhamento do fluxo de processamento.

Principais responsabilidades:

- Validação dos itens solicitados.
- Cálculo dos subtotais.
- Cálculo do valor total.
- Geração do identificador do pedido.
- Publicação de eventos de criação de pedidos.
- Consumo de eventos de confirmação de pagamento.
- Registro da conclusão do fluxo nos logs.

| Configuração     | Valor                 |
| :--------------- | :-------------------- |
| Porta            | `8300`                |
| Réplicas         | 2                     |
| Service          | Headless             |
| Consumer Group   | `order-service-group` |
| Evento consumido | `payment.completed`   |
| Evento publicado | `order.created`       |

O pedido é retornado inicialmente com o estado `CREATED`. A confirmação do pagamento é registrada nos logs, sem atualização persistente do pedido.

### Payment Service

Responsável pela simulação do processamento de pagamentos.

Principais responsabilidades:

- Validação dos dados de pagamento.
- Validação do valor da transação.
- Geração do identificador do pagamento.
- Processamento simulado.
- Consumo de eventos de reserva de estoque.
- Publicação de eventos de pagamento concluído.

| Configuração     | Valor                   |
| :--------------- | :---------------------- |
| Porta            | `8400`                  |
| Réplicas         | 2                       |
| Service          | Headless               |
| Consumer Group   | `payment-service-group` |
| Evento consumido | `inventory.reserved`    |
| Evento publicado | `payment.completed`     |

Os métodos de pagamento disponíveis são:

- PIX
- Cartão de crédito
- Cartão de débito
- Boleto bancário

Não existe integração com instituições financeiras ou processamento de transações reais.

## Organização de pacotes

Os microsserviços utilizam uma organização em camadas, separando as responsabilidades de cada componente.

```text
src/main/java/io/github/ecommerce/order_service/
├── config/
├── controllers/
│   └── contracts/
├── dtos/
│   ├── req/
│   └── res/
├── entities/
├── enums/
├── exceptions/
│   └── models/
├── messaging/
│   ├── consumers/
│   ├── events/
│   └── producers/
└── services/
```

| Pacote                  | Responsabilidade                      |
| :---------------------- | :------------------------------------ |
| `config`                | Configurações Spring, OpenAPI e Kafka |
| `controllers`           | Endpoints REST                        |
| `controllers/contracts` | Contratos de documentação OpenAPI     |
| `dtos/req`              | Objetos de requisição                 |
| `dtos/res`              | Objetos de resposta                   |
| `entities`              | Entidades e modelos de domínio        |
| `enums`                 | Enumerações                           |
| `exceptions`            | Exceções e tratamento de erros        |
| `exceptions/models`     | Estruturas de respostas de erro       |
| `messaging/consumers`   | Consumo de eventos Kafka              |
| `messaging/events`      | Contratos dos eventos                 |
| `messaging/producers`   | Publicação de eventos Kafka           |
| `services`              | Regras de negócio                     |

Pacotes como `repositories`, `security` e `proxy` podem ser utilizados conforme a evolução das aplicações.

### Convenções de nomenclatura

| Componente        | Exemplo             |
| :---------------- | :------------------ |
| DTO de requisição | `CreateOrderReqDTO` |
| DTO de resposta   | `OrderResDTO`       |
| Enumeração        | `OrderStatusEnum`   |
| Evento            | `OrderCreatedEvent` |
| Producer          | `OrderProducer`     |
| Consumer          | `OrderConsumer`     |
| Entidade          | `Order`             |
| Serviço           | `OrderService`      |

Os identificadores das entidades e eventos são representados por Strings, utilizando UUIDs quando gerados pelas aplicações.

## Apache Kafka


## Tópicos

| Tópico               | Producer  | Consumer  | Partições | Replication Factor |
| :------------------- | :-------- | :-------- | :-------: | :----------------: |
| `order.created`      | Order     | Inventory |     3     |         1          |
| `inventory.reserved` | Inventory | Payment   |     3     |         1          |
| `payment.completed`  | Payment   | Order     |     3     |         1          |

### order.created

Publicado pelo Order Service após a validação e criação de um pedido.

O evento contém os produtos solicitados, suas quantidades, o valor total e o método de pagamento.

O Inventory Service consome esse evento para realizar a reserva simulada de estoque.

### inventory.reserved

Publicado pelo Inventory Service após a validação da disponibilidade dos produtos.

O Payment Service consome esse evento para iniciar o processamento simulado do pagamento.

### payment.completed

Publicado pelo Payment Service após a conclusão do pagamento.

O Order Service consome esse evento para registrar a conclusão do fluxo nos logs.

## Contratos dos eventos

Os eventos são serializados no formato JSON.

Cada aplicação possui seus próprios contratos Java, mantendo compatibilidade entre os campos publicados e consumidos.

### OrderCreatedEvent

```java
public record OrderCreatedEvent(
        String eventId,
        String orderId,
        List<OrderItemEvent> items,
        BigDecimal totalAmount,
        String paymentMethod,
        Instant createdAt
) {
}
```

### OrderItemEvent

```java
public record OrderItemEvent(
        String productId,
        Integer quantity
) {
}
```

### InventoryReservedEvent

```java
public record InventoryReservedEvent(
        String eventId,
        String orderId,
        String reservationId,
        BigDecimal totalAmount,
        String paymentMethod,
        Instant reservedAt
) {
}
```

### PaymentCompletedEvent

```java
public record PaymentCompletedEvent(
        String eventId,
        String orderId,
        String paymentId,
        BigDecimal amount,
        String paymentMethod,
        Instant completedAt
) {
}
```

### Identificação dos eventos

| Campo           | Finalidade                          |
| :-------------- | :---------------------------------- |
| `eventId`       | Identificador único do evento       |
| `orderId`       | Identificador do pedido associado   |
| `reservationId` | Identificador da reserva de estoque |
| `paymentId`     | Identificador do pagamento          |

O campo `orderId` permite correlacionar os eventos associados a um mesmo pedido durante todo o fluxo.

## Producers e Consumers

### Producers

| Classe              | Aplicação         | Tópico               |
| :------------------ | :---------------- | :------------------- |
| `OrderProducer`     | Order Service     | `order.created`      |
| `InventoryProducer` | Inventory Service | `inventory.reserved` |
| `PaymentProducer`   | Payment Service   | `payment.completed`  |

Os producers utilizam `KafkaTemplate<String, Object>` para publicação dos eventos.

O identificador do pedido é utilizado como chave da mensagem.

A publicação retorna um `CompletableFuture`, permitindo acompanhar o resultado da operação.

### Consumers

| Classe              | Aplicação         | Tópico               |
| :------------------ | :---------------- | :------------------- |
| `OrderConsumer`     | Inventory Service | `order.created`      |
| `InventoryConsumer` | Payment Service   | `inventory.reserved` |
| `PaymentConsumer`   | Order Service     | `payment.completed`  |

Os consumers utilizam a anotação `@KafkaListener`.

Cada aplicação possui uma configuração específica de desserialização para o evento consumido.

### Serialização

| Componente                    | Configuração                |
| :---------------------------- | :-------------------------- |
| Chave do producer             | `StringSerializer`          |
| Valor do producer             | `JacksonJsonSerializer`     |
| Chave do consumer             | `StringDeserializer`        |
| Valor do consumer             | `JacksonJsonDeserializer`   |
| Tratamento de desserialização | `ErrorHandlingDeserializer` |

Os headers Java de identificação dos tipos JSON não são adicionados pelo producer. Os consumers utilizam os tipos de eventos definidos em suas respectivas configurações.

Isso permite que aplicações com pacotes Java diferentes compartilhem contratos JSON compatíveis.

## Consumer Groups

Cada microsserviço possui seu próprio grupo de consumidores.

| Consumer Group            | Tópico               | Consumidores no Kubernetes |
| :------------------------ | :------------------- | :------------------------: |
| `inventory-service-group` | `order.created`      |             2              |
| `payment-service-group`   | `inventory.reserved` |             2              |
| `order-service-group`     | `payment.completed`  |             2              |

As réplicas de uma mesma aplicação compartilham o identificador do grupo.

O Kafka distribui as partições entre os consumidores ativos do grupo.

```mermaid
flowchart TD
    subgraph Topic[order.created]
        P0[Partição 0]
        P1[Partição 1]
        P2[Partição 2]
    end

    subgraph Group[inventory-service-group]
        C1[Inventory Pod 1]
        C2[Inventory Pod 2]
    end

    P0 --> C1
    P1 --> C1
    P2 --> C2
```

A distribuição apresentada é ilustrativa. O Kafka realiza a atribuição de partições durante o processo de coordenação e rebalanceamento do grupo.

### Relação entre partições e consumidores

| Consumidores ativos | Partições | Comportamento                                         |
| :-----------------: | :-------: | :---------------------------------------------------- |
|          1          |     3     | Um consumidor processa as três partições              |
|          2          |     3     | As partições são distribuídas entre dois consumidores |
|          3          |     3     | Cada consumidor pode processar uma partição           |
|          4          |     3     | Pelo menos um consumidor permanece sem partição       |

A configuração atual utiliza uma instância de consumer por réplica.

O aumento da quantidade de consumidores além do número de partições não aumenta o paralelismo de consumo desse tópico dentro do mesmo grupo.

## Particionamento e ordenação

Os producers utilizam o identificador do pedido como chave:

```java
kafkaTemplate.send(TOPIC, event.orderId(), event);
```

Mensagens com a mesma chave tendem a ser direcionadas à mesma partição de um tópico, considerando o particionamento padrão e uma quantidade de partições estável.

O Kafka garante ordenação dos registros dentro de uma mesma partição, não entre partições ou tópicos diferentes.

## Configurações dos ambientes

### Endereços de conexão

| Perfil   | Bootstrap Servers    |
| :------- | :------------------- |
| `dev`    | `localhost:9092`     |
| `docker` | `kafka-broker:29092` |
| `k8s`    | `kafka-broker:9092`  |

### Listeners no Docker

| Listener   | Porta | Endereço anunciado   |
| :--------- | :---: | :------------------- |
| EXTERNAL   | 9092  | `localhost:9092`     |
| INTERNAL   | 29092 | `kafka-broker:29092` |
| CONTROLLER | 9093  | Utilizado pelo KRaft |

O listener externo permite que as aplicações executadas pelo IntelliJ se conectem ao Kafka.

O listener interno permite a comunicação entre containers na rede Docker.

### Listeners no Kubernetes

| Listener   | Porta | Endereço                                    |
| :--------- | :---: | :------------------------------------------ |
| INTERNAL   | 9092  | `kafka-broker-0.kafka-broker-headless:9092` |
| CONTROLLER | 9093  | `kafka-broker-0.kafka-broker-headless:9093` |

O endereço inicial utilizado pelas aplicações é:

```text
kafka-broker:9092
```

Após a conexão inicial, o Kafka informa aos clientes o endereço anunciado pelo broker.

```yaml
- name: KAFKA_ADVERTISED_LISTENERS
  value: "INTERNAL://kafka-broker-0.kafka-broker-headless:9092"
```

O Headless Service possui:

```yaml
clusterIP: None
publishNotReadyAddresses: true
```

Essa configuração permite a resolução DNS do broker antes que o Pod esteja marcado como pronto, evitando uma dependência circular entre o endereço anunciado e a Readiness Probe.

### Configurações de produção e consumo

| Propriedade          | Valor      |
| :------------------- | :--------- |
| `acks`               | `all`      |
| `auto-offset-reset`  | `earliest` |
| `enable-auto-commit` | `false`    |
| Listener concurrency | `1`        |
| Ack Mode             | `RECORD`   |
| JSON type headers    | `false`    |

Com `acks: all`, a publicação aguarda a confirmação das réplicas em sincronismo exigidas pelo broker.

Como o ambiente atual possui fator de replicação 1, essa configuração não representa redundância de dados entre brokers.

## Validação e gerenciamento

### Listar tópicos no Docker

```powershell
docker exec kafka-broker /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-broker:29092 --list
```

### Listar tópicos no Kubernetes

```powershell
kubectl exec kafka-broker-0 -- /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-broker:9092 --list
```

### Consultar partições

```powershell
kubectl exec kafka-broker-0 -- /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-broker:9092 --describe
```

### Consultar Consumer Groups

```powershell
kubectl exec kafka-broker-0 -- /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka-broker:9092 --list
```

### Consultar offsets e lag

```powershell
kubectl exec kafka-broker-0 -- /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka-broker:9092 --describe --all-groups
```

| Campo          | Significado                                          |
| :------------- | :--------------------------------------------------- |
| CURRENT-OFFSET | Último offset confirmado pelo grupo                  |
| LOG-END-OFFSET | Offset da próxima posição de escrita da partição     |
| LAG            | Diferença entre o final do log e o offset confirmado |
| CONSUMER-ID    | Identificador do consumidor                          |
| CLIENT-ID      | Identificador do cliente Kafka                       |

O lag representa a quantidade de registros ainda não confirmados pelo grupo, incluindo eventuais mensagens em processamento.

### Consultar consumidores ativos

```powershell
kubectl exec kafka-broker-0 -- /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka-broker:9092 --describe --group inventory-service-group --members --verbose
```

### Consultar quorum KRaft

```powershell
kubectl exec kafka-broker-0 -- /opt/kafka/bin/kafka-metadata-quorum.sh --bootstrap-server kafka-broker:9092 describe --status
```

### Consultar logs

```powershell
kubectl logs kafka-broker-0 --tail=100
kubectl logs job/kafka-init
```

### Acompanhar o fluxo de negócio

```powershell
kubectl logs -l app=order-service --prefix=true --tail=100
kubectl logs -l app=inventory-service --prefix=true --tail=100
kubectl logs -l app=payment-service --prefix=true --tail=100
```

O identificador `orderId` permite acompanhar o mesmo pedido entre os diferentes microsserviços.

## Garantias de processamento

Os consumers confirmam o offset após o processamento bem-sucedido do registro.

Nos serviços que publicam um evento subsequente, a confirmação da publicação é aguardada antes do término do processamento.

O fluxo não possui garantia de processamento exatamente uma vez de ponta a ponta. Falhas entre a publicação de um novo evento e a confirmação do offset podem provocar reprocessamento.

| Recurso                       | Status |
| :---------------------------- | :----: |
| Publicação com confirmação    |   ✅   |
| Serialização JSON             |   ✅   |
| Consumer Groups               |   ✅   |
| Particionamento por chave     |   ✅   |
| Confirmação de offsets        |   ✅   |
| Tratamento de desserialização |   ✅   |
| Armazenamento persistente     |   ✅   |
| Idempotência de negócio       |   ⚪   |
| Dead Letter Topic             |   ⚪   |
| Compensação de operações      |   ⚪   |
| Replicação entre brokers      |   ⚪   |

O ambiente atual utiliza um único broker e não oferece alta disponibilidade da infraestrutura Kafka.



## Kubernetes

Um Deployment mantém a quantidade desejada de Pods. As probes controlam a prontidão e as restrições de topologia distribuem réplicas entre Nodes. Cada Service interno mantém nome, porta e seletor e publica os destinos por EndpointSlice. Durante uma falha, o Gateway passa a distribuir chamadas entre os sobreviventes enquanto o Deployment cria um substituto.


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

Os Deployments das aplicações usam maxUnavailable igual a zero e maxSurge igual a um.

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

Os HPAs usam CPU média de 70%. O Gateway varia entre 3 e 6 réplicas e cada microsserviço entre 2 e 3. O Metrics Server alimenta o controlador de escala.

No caso dos consumidores Kafka, o número de partições limita o paralelismo de consumo dentro de cada grupo.

## Observabilidade

Prometheus coleta /actuator/prometheus a cada 15 segundos dos Pods prontos na porta http. Grafana consulta Prometheus. Os manifests e o provisionamento ficam em ecommerce/infrastructure/observability.


### Implantação do monitoramento

Aplique os manifests no namespace default. O Deployment do Grafana requer o Secret existente grafana-admin com a chave password. Os PVCs guardam as séries temporais e os dashboards.

```powershell
kubectl apply -f infrastructure/observability/prometheus
kubectl apply -f infrastructure/observability/grafana
kubectl rollout status deployment/prometheus
kubectl rollout status deployment/grafana
kubectl get --raw /api/v1/namespaces/default/services/http:grafana:3000/proxy/api/health
kubectl port-forward svc/prometheus 9090:9090
# Em outro terminal
kubectl port-forward svc/grafana 3000:3000
```

Em Prometheus, consulte `up{job="spring-boot"}` para identificar o estado de cada réplica. No Grafana, a fonte provisionada de UID prometheus aponta para http://prometheus:9090.

## Micrometer

O Micrometer fornece uma abstração para instrumentação de métricas das aplicações Java.

O Spring Boot Actuator integra métricas relacionadas à JVM, requisições HTTP, processos e outros componentes registrados.

### Métricas de interesse

| Métrica                | Finalidade                        |
| :--------------------- | :-------------------------------- |
| `jvm.memory.used`      | Memória utilizada pela JVM        |
| `jvm.memory.max`       | Limite de memória por área da JVM |
| `jvm.threads.live`     | Quantidade de threads ativas      |
| `jvm.gc.pause`         | Pausas do garbage collector       |
| `process.cpu.usage`    | Utilização de CPU do processo     |
| `system.cpu.usage`     | Utilização de CPU do sistema      |
| `process.uptime`       | Tempo de execução                 |
| `http.server.requests` | Requisições HTTP processadas      |

As métricas disponíveis podem variar conforme a aplicação e as instrumentações habilitadas.

### Consulta

```powershell
curl.exe http://localhost:8765/actuator/metrics
```

O registry publica as métricas em /actuator/prometheus.

## Metrics Server

O Metrics Server disponibiliza métricas de utilização de CPU e memória dos Nodes e Pods através da API de métricas de recursos do Kubernetes.

Essas informações são utilizadas pelo comando `kubectl top` e podem servir de base para o Horizontal Pod Autoscaler.

### Habilitação

```powershell
minikube addons enable metrics-server
```

### Verificação

```powershell
kubectl get deployment metrics-server -n kube-system
```

```powershell
kubectl get apiservice v1beta1.metrics.k8s.io
```

O Metrics Server deve estar disponível antes da consulta das métricas.

### Monitoramento dos Nodes

```powershell
kubectl top nodes
```

### Monitoramento dos Pods

```powershell
kubectl top pods
```

### Monitoramento de todos os namespaces

```powershell
kubectl top pods -A
```

### Monitoramento por aplicação

```powershell
kubectl top pods -l app=api-gateway
kubectl top pods -l app=inventory-service
kubectl top pods -l app=order-service
kubectl top pods -l app=payment-service
kubectl top pods -l app=kafka-broker
```

O Metrics Server não substitui uma plataforma de observabilidade completa, pois não é destinado ao armazenamento histórico das métricas ou à criação de dashboards.

## Logs das aplicações

As aplicações utilizam os recursos de logging do Spring Boot.

Os logs permitem acompanhar:

- Inicialização das aplicações.
- Publicação de eventos Kafka.
- Consumo de eventos Kafka.
- Partições e offsets das mensagens publicadas.
- Falhas de comunicação.
- Processamento de pedidos.
- Reservas de estoque.
- Processamento de pagamentos.
- Conclusão do fluxo de negócio.

### Ambiente Docker

Consultar os logs de todas as aplicações:

```powershell
docker compose logs -f
```

Consultar o fluxo de negócio:

```powershell
docker compose logs -f order-service inventory-service payment-service
```

Consultar o Kafka:

```powershell
docker compose logs -f kafka-broker
```

Consultar o provisionamento dos tópicos:

```powershell
docker compose logs kafka-init
```

### Ambiente Kubernetes

Consultar os logs do API Gateway:

```powershell
kubectl logs -l app=api-gateway --prefix=true --tail=100
```

Consultar os logs do Inventory Service:

```powershell
kubectl logs -l app=inventory-service --prefix=true --tail=100
```

Consultar os logs do Order Service:

```powershell
kubectl logs -l app=order-service --prefix=true --tail=100
```

Consultar os logs do Payment Service:

```powershell
kubectl logs -l app=payment-service --prefix=true --tail=100
```

### Acompanhar logs em tempo real

```powershell
kubectl logs -f -l app=order-service --prefix=true --tail=100
```

### Consultar logs de uma execução anterior

```powershell
kubectl logs NOME_DO_POD --previous
```

### Correlacionar eventos

Os eventos relacionados ao mesmo pedido compartilham o identificador `orderId`.

Para localizar um pedido específico:

```powershell
$orderId = "IDENTIFICADOR_DO_PEDIDO"

kubectl logs -l app=order-service --prefix=true --tail=1000 |
    Select-String $orderId

kubectl logs -l app=inventory-service --prefix=true --tail=1000 |
    Select-String $orderId

kubectl logs -l app=payment-service --prefix=true --tail=1000 |
    Select-String $orderId
```

A correlação permite acompanhar o processamento do mesmo pedido entre diferentes microsserviços e réplicas.

Atualmente, os logs são consultados diretamente nos containers, sem uma infraestrutura centralizada de armazenamento.

## Experimentos

### Histórico anterior à migração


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

### Evidências da implantação em 11/12/2026

| Verificação | Resultado observado |
| --- | --- |
| Build e inicialização | Quatro módulos Maven empacotados com Java 25.0.2. Quatro testes de contexto executados, zero falhas. Gateway em Spring Boot 4.2.0 e Spring Cloud 2026.0.0. |
| Local | Quatro JARs no perfil dev com Kafka em Docker. HTTP 200 nos quatro endpoints de instância, nas quatro especificações OpenAPI, Swagger e Actuator Prometheus. |
| Docker Compose | Nova imagem no perfil docker com Kafka e três microsserviços. Respostas dos três endpoints de instância; HTTP 200 nas três especificações agregadas, Swagger e métricas. |
| Kubernetes | Kubernetes v1.37.0 no Minikube, Nodes minikube e minikube-m02 prontos. Gateway 1.3 implantado por RollingUpdate. Os três Services internos mostram CLUSTER-IP None. O Gateway conserva o Service LoadBalancer. |
| HTTP e OpenAPI | Instâncias do Gateway, Inventory, Order e Payment acessíveis. Três especificações agregadas, documento do Gateway, Swagger UI e métricas responderam 200. Reserva de estoque e pagamento retornaram 201. |
| Eventos | O pedido 28f92e27-1ba6-4fd7-89a3-19bf2e41d563, de R$ 150,00, percorreu os três tópicos. Os logs de Order registraram a confirmação do pagamento ec917806-30cd-4afe-a5ca-d55c72f1777b e a conclusão do fluxo. |
| Observabilidade | Consulta à API do Prometheus retornou dez alvos ativos up na escala original. A API de saúde do Grafana 13.2.0 retornou database ok. A consulta up pela fonte Prometheus do próprio Grafana retornou success e valor 1 para todos os oito Pods Spring na escala experimental 1/3/2/2, além do Prometheus. |
| Entrada externa | Em 30 conexões independentes ao LoadBalancer via minikube tunnel, três Gateways atenderam 11, 11 e 8 chamadas à rota de instância. |

Durante a primeira implantação, o informer Fabric8 tentou listar Endpoints e recebeu 403 com um Role que permitia apenas EndpointSlices. O manifesto final permite leitura de Services e Endpoints e get de Pods para a consulta da própria instância. Na janela de recriação de Order, uma consulta OpenAPI recebeu 503. Após a republicação dos destinos, o mesmo endpoint respondeu 200. Essa janela deve ser considerada na migração. A verificação kubectl auth can-i autorizou list de Endpoints e get de Pods no namespace default e negou leitura de Secrets e list de Endpoints em kube-system.

A primeira campanha, via port-forward, confirmou um ciclo de 30 respostas e distribuições de 1200; 601/600; 401/400/400 nas três escalas. Durante sua janela de falha houve 639 GET concluídos, zero erros, média 19,37 ms e P95 72,77 ms. No total de 120 s o k6 perdeu quatro iterações agendadas e completou 2.397 requisições. Os testes funcionais ocorreram em paralelo nessa campanha. A comparação controlada abaixo usa a entrada externa, aquecimento idêntico e uma janela exclusiva para cada carga.

### Migração e rollback

Execute em ecommerce, no namespace da aplicação. Registre a revisão com `$revisaoAnterior = kubectl get deploy api-gateway -o jsonpath='{.metadata.annotations.deployment\.kubernetes\.io/revision}'`. Reserve uma janela para a breve ausência de endpoints durante a recriação de cada Service. Exporte os três Services e registre a revisão anterior do Gateway. Conserve a imagem anterior nos Nodes.

```powershell
docker build -t api-gateway:1.3 api-gateway
minikube image load api-gateway:1.3
kubectl apply -f api-gateway/k8s/discovery.yaml
kubectl apply -f api-gateway/k8s/deployment.yaml
kubectl rollout status deployment/api-gateway
kubectl get endpointslices -o wide
```

Valide um GET de instância de cada aplicação com os Services antigos. Para cada serviço, em sequência, exporte o objeto, remova apenas o Service, aplique o manifesto headless, aguarde endpoints prontos e valide a rota antes de continuar. Exemplo para Order, substituindo o nome para Inventory e Payment.

```powershell
$s = 'order-service'
$svc = kubectl get service $s -o json | ConvertFrom-Json
$backup = Join-Path $env:TEMP "$s-before-rr.json"
@{apiVersion='v1'; kind='Service'; metadata=@{name=$s; labels=$svc.metadata.labels; annotations=$svc.metadata.annotations}; spec=$svc.spec} |
    ConvertTo-Json -Depth 32 | Set-Content $backup -Encoding utf8
kubectl delete service $s
kubectl apply -f "$s/k8s/service.yaml"
kubectl get endpointslices -l "kubernetes.io/service-name=$s" -o wide
Invoke-RestMethod http://localhost:8765/api/orders/instance
```

O rollback restaura os três Services ClusterIP antes da revisão anterior do Gateway. Valide a rota de cada Service antes de avançar.

Com os backups originais disponíveis, restaure um Service por vez. Confirme que o backup traz o IP original antes da exclusão. Identifique a revisão que usava a imagem anterior no histórico do Deployment.

```powershell
$s = 'order-service'
$backup = Join-Path $env:TEMP "$s-before-rr.json"
(Get-Content $backup -Raw | ConvertFrom-Json).spec.clusterIP
kubectl delete svc $s
kubectl create -f $backup
kubectl get endpoints $s
kubectl rollout history deployment/api-gateway
# Depois de restaurar os três Services, use o número registrado antes da migração.
kubectl rollout undo deployment/api-gateway --to-revision=$revisaoAnterior
kubectl rollout status deployment/api-gateway
kubectl delete -f api-gateway/k8s/discovery.yaml
```

### Scripts k6 existentes

```powershell
k6 run tests/k6/smoke-test.js
k6 run tests/k6/load-test.js
k6 run tests/k6/stress-test.js
k6 run tests/k6/hpa-test.js
k6 run tests/k6/kafka-test.js
```

Os scripts smoke, load, stress, HPA e Kafka são os originais. O teste de HPA usa a escala automática. Execute-o em uma janela separada da comparação com réplicas fixas.

### Execução k6

Suspenda temporariamente os HPAs do Gateway e Order, registrando antes as escalas e especificações atuais. Fixe um Gateway e aguarde o rollout a cada mudança. Com três Pods Order prontos, execute o teste sequencial sem tráfego concorrente para Order. Para a comparação, execute a mesma carga de 20 chegadas/s por 60 s para cada escala. A saída JSON registra amostras com horário e o contador pod_responses com a tag pod.

```powershell
k6 run tests/k6/replicas-test.js
k6 run -e MODE=load --out json=amostras.json tests/k6/replicas-test.js
kubectl top pods -l app=order-service
```

Na falha, registre o horário de remoção de um Pod durante a carga e acompanhe os EndpointSlices, o tráfego dos sobreviventes e a primeira resposta do substituto. Ao terminar, restaure as escalas e reaplique os dois HPAs. Os resultados históricos dos scripts smoke e load estão em ecommerce/tests/k6/results.

Execute a campanha completa a partir de ecommerce com o contexto Minikube selecionado. O script salva e restaura escalas e HPAs, usa o endereço externo do Gateway (localhost:8765 via minikube tunnel ou BASE_URL) e grava as amostras no diretório temporário impresso na primeira linha.

```powershell
./tests/k6/replicas-experiment.ps1
```

Nos JSON históricos, smoke registrou 92 requisições, 3,02 req/s, média 80,83 ms e P95 79,21 ms. Load registrou 10.452 requisições, 57,83 req/s, média 39,34 ms e P95 77,87 ms. Ambos registraram 0% de erros HTTP. A carga e a duração diferem dos experimentos de réplicas.

Material acadêmico original e figuras históricas: [enunciado](docs/LoadBalancingKubernetes.pdf), [arquitetura](docs/arquitetura.png) e [Kafka](docs/kafka-cluster.png).

### Resultados após a migração

Campanha de 11/12/2026 no Minikube com dois Nodes. k6 no host Windows, entrada HTTP pelo Service LoadBalancer, um Gateway e escala fixa de Order. Cada cenário recebeu 15 s de aquecimento e 60 s de medição, com GET /api/orders/instance, 20 chegadas/s e 20 VUs disponíveis. As latências são as observadas pelo cliente.

| Pods Order | GET concluídos | Req/s | Média (ms) | P95 (ms) | Erros HTTP | Iterações perdidas | Respostas por Pod |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| 1 | 1.201 | 20,01 | 28,01 | 56,80 | 0% | 0 | lzkpz = 1.201 |
| 2 | 1.200 | 20,00 | 26,03 | 54,22 | 0% | 0 | lzkpz = 600, xt259 = 600 |
| 3 | 1.201 | 20,00 | 21,11 | 51,31 | 0% | 0 | lzkpz = 400, xt259 = 400, 2zzlp = 401 |

Na tabela, cada sufixo completa o nome order-service-78dd8c6cb4-. Na prova sequencial, sem cookies de sessão ou afinidade, a sequência 2zzlp → lzkpz → xt259 repetiu dez vezes. Um VU enviou 30 GETs, com 60/60 verificações aprovadas. O Pod lzkpz estava no Node minikube e os outros dois no minikube-m02.

| Pods | CPU por Pod aos 30 s (millicores) | Memória por Pod aos 30 s (MiB) |
| ---: | --- | --- |
| 1 | lzkpz 17 | lzkpz 253 |
| 2 | lzkpz 17, xt259 195 | lzkpz 257, xt259 219 |
| 3 | lzkpz 10, xt259 15, 2zzlp 221 | lzkpz 272, xt259 224, 2zzlp 211 |

As três escalas sustentaram a taxa oferecida, com diferença máxima de uma requisição entre réplicas disponíveis. A média e o P95 caíram nesta execução. A carga fixa limita o throughput observado a cerca de 20 req/s; uma única janela por escala não permite estimar a capacidade máxima ou atribuir toda a variação de latência ao número de Pods. As leituras de recursos são instantâneas e incluem o custo de JVMs recém-iniciadas.

#### Falha de uma réplica durante a carga

Em 120 s, o k6 completou 2.400 GETs a 20,00 req/s, com zero erros HTTP e zero iterações perdidas. A média foi 19,20 ms e o P95 foi 47,60 ms. A simulação usou a exclusão normal de um Pod durante a carga, respeitando o encerramento gracioso.

| Evento a partir do comando de exclusão | Observação |
| --- | --- |
| 0 s | Exclusão do Pod lzkpz. Uma resposta desse Pod terminou antes da primeira amostra que o mostrava fora da lista de prontos. |
| 0,31 s | Primeira observação do EndpointSlice com apenas xt259 e 2zzlp prontos. Nenhuma resposta posterior veio de lzkpz. |
| 20,73 s | Primeira resposta HTTP do substituto 49n4c criado pelo Deployment. |
| 21,59 s | Primeira amostra do EndpointSlice mostrando os três destinos novamente prontos. O intervalo entre consultas era de aproximadamente 2 s. |

Entre a exclusão e a observação dos três destinos prontos, foram concluídos 433 GETs, com zero erros, média de 17,84 ms e P95 de 47,23 ms. Os sobreviventes atenderam 213 e 212 chamadas, o substituto atendeu sete e o Pod em encerramento atendeu uma. Os sobreviventes continuaram respondendo enquanto o Deployment recompunha a escala. Ao fim, os quatro HPAs estavam ativos, com três Gateways e duas réplicas prontas de cada microsserviço.

A demonstração cobre HTTP sem sessão, três instâncias independentes, ciclo por Gateway e serviço, comparação das escalas e retirada e inclusão dinâmica de destinos em dois Nodes. Os arquivos brutos desta campanha foram gravados em `%TEMP%/rr-20261211012337`. O rollback está documentado para uso operacional; a implantação validada permaneceu ativa.
