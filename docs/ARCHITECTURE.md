# Arquitetura

[Voltar ao README](../README.md)

## Sumário

- [Visão geral](#visão-geral)
- [Arquitetura do sistema](#arquitetura-do-sistema)
- [Microsserviços](#microsserviços)
- [Comunicação entre aplicações](#comunicação-entre-aplicações)
- [Fluxo de negócio](#fluxo-de-negócio)
- [Estrutura do projeto](#estrutura-do-projeto)
- [Organização de pacotes](#organização-de-pacotes)
- [Ambientes de execução](#ambientes-de-execução)
- [Containerização](#containerização)
- [Decisões arquiteturais](#decisões-arquiteturais)

## Visão geral

O Ecommerce utiliza uma arquitetura de microsserviços, na qual cada aplicação possui uma responsabilidade específica e pode ser desenvolvida, implantada e escalada independentemente.

O Spring Cloud Gateway centraliza o acesso HTTP, enquanto o Apache Kafka permite a comunicação assíncrona entre os microsserviços.

O Kubernetes é responsável pela orquestração dos containers, descoberta de serviços, distribuição de conexões, gerenciamento de réplicas e recuperação de Pods.

## Arquitetura do sistema

```mermaid
flowchart TD
    C[Cliente] --> LB[Service LoadBalancer]

    LB --> G1[Gateway Pod 1]
    LB --> G2[Gateway Pod 2]
    LB --> G3[Gateway Pod 3]

    G1 --> R[Roteamento HTTP]
    G2 --> R
    G3 --> R

    R --> IS[Inventory ClusterIP]
    R --> OS[Order ClusterIP]
    R --> PS[Payment ClusterIP]

    IS --> I1[Inventory Pod 1]
    IS --> I2[Inventory Pod 2]

    OS --> O1[Order Pod 1]
    OS --> O2[Order Pod 2]

    PS --> P1[Payment Pod 1]
    PS --> P2[Payment Pod 2]

    I1 <--> K[Apache Kafka - KRaft]
    I2 <--> K
    O1 <--> K
    O2 <--> K
    P1 <--> K
    P2 <--> K

    K --> V[Volume persistente]
```

O roteamento HTTP é realizado individualmente por cada réplica do API Gateway. A representação centralizada no diagrama possui finalidade exclusivamente ilustrativa.

Os Services do Kubernetes disponibilizam endereços estáveis e distribuem conexões entre os Pods disponíveis, independentemente do Node em que estejam executando.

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
| Service          | ClusterIP                 |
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
| Service          | ClusterIP             |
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
| Service          | ClusterIP               |
| Consumer Group   | `payment-service-group` |
| Evento consumido | `inventory.reserved`    |
| Evento publicado | `payment.completed`     |

Os métodos de pagamento disponíveis são:

- PIX
- Cartão de crédito
- Cartão de débito
- Boleto bancário

Não existe integração com instituições financeiras ou processamento de transações reais.

## Comunicação entre aplicações

### Comunicação síncrona

A comunicação síncrona ocorre por meio de requisições HTTP encaminhadas pelo API Gateway.

```mermaid
sequenceDiagram
    participant C as Cliente
    participant G as API Gateway
    participant S as Kubernetes Service
    participant P as Microsserviço

    C->>G: Requisição HTTP
    G->>S: Encaminhamento da requisição
    S->>P: Distribuição da conexão
    P-->>G: Resposta HTTP
    G-->>C: Resposta HTTP
```

| Rota                | Destino           |
| :------------------ | :---------------- |
| `/api/inventory/**` | Inventory Service |
| `/api/orders/**`    | Order Service     |
| `/api/payments/**`  | Payment Service   |

No Kubernetes, os destinos são identificados pelos nomes DNS dos Services.

Não são utilizados Eureka ou Spring Cloud LoadBalancer.

### Comunicação assíncrona

A comunicação entre as etapas do fluxo de negócio ocorre por eventos publicados no Apache Kafka.

```mermaid
flowchart LR
    O[Order Service] --> T1[order.created]
    T1 --> I[Inventory Service]
    I --> T2[inventory.reserved]
    T2 --> P[Payment Service]
    P --> T3[payment.completed]
    T3 --> O
```

Cada microsserviço possui um grupo de consumidores compartilhado entre suas réplicas.

O Kafka distribui as partições dos tópicos entre os consumidores de um mesmo grupo.

Consulte a [documentação do Kafka](KAFKA.md).

## Fluxo de negócio

```mermaid
sequenceDiagram
    participant C as Cliente
    participant G as API Gateway
    participant O as Order Service
    participant K as Kafka
    participant I as Inventory Service
    participant P as Payment Service

    C->>G: POST /api/orders
    G->>O: Criar pedido
    O->>O: Validar itens e calcular valor
    O->>K: order.created
    K-->>O: Confirmação da publicação
    O-->>G: 201 Created
    G-->>C: Pedido criado

    K->>I: order.created
    I->>I: Validar disponibilidade
    I->>K: inventory.reserved

    K->>P: inventory.reserved
    P->>P: Processar pagamento
    P->>K: payment.completed

    K->>O: payment.completed
    O->>O: Registrar conclusão nos logs
```

A resposta HTTP de criação do pedido não depende da conclusão das etapas posteriores de estoque e pagamento.

O fluxo assíncrono representa o cenário de processamento bem-sucedido. Eventos de compensação, cancelamento, recuperação de falhas de negócio e implementação de Saga não fazem parte do escopo atual.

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
ecommerce/
├── api-gateway/
│   ├── src/
│   ├── k8s/
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   ├── .dockerignore
│   ├── Dockerfile
│   └── pom.xml
├── inventory-service/
│   ├── src/
│   ├── k8s/
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   ├── .dockerignore
│   ├── Dockerfile
│   └── pom.xml
├── order-service/
│   ├── src/
│   ├── k8s/
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   ├── .dockerignore
│   ├── Dockerfile
│   └── pom.xml
├── payment-service/
│   ├── src/
│   ├── k8s/
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   ├── .dockerignore
│   ├── Dockerfile
│   └── pom.xml
├── infrastructure/
│   └── kafka/
│       ├── compose.yaml
│       ├── service.yaml
│       ├── statefulset.yaml
│       └── topics.yaml
├── docs/
│   ├── ARCHITECTURE.md
│   ├── KAFKA.md
│   ├── KUBERNETES.md
│   └── OBSERVABILITY.md
├── compose.yaml
└── README.md
```

Cada aplicação corresponde a um projeto Maven independente.

Não existe um `pom.xml` compartilhado na raiz do projeto.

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

## Ambientes de execução

As aplicações possuem configurações específicas para cada ambiente.

```text
src/main/resources/
├── application.yaml
├── application-dev.yaml
├── application-docker.yaml
└── application-k8s.yaml
```

| Perfil   | Ambiente       | Finalidade               |
| :------- | :------------- | :----------------------- |
| `dev`    | IntelliJ IDEA  | Desenvolvimento local    |
| `docker` | Docker Compose | Execução em containers   |
| `k8s`    | Kubernetes     | Orquestração distribuída |

### Endereços por ambiente

| Recurso   | dev              | docker                   | k8s                      |
| :-------- | :--------------- | :----------------------- | :----------------------- |
| Kafka     | `localhost:9092` | `kafka-broker:29092`     | `kafka-broker:9092`      |
| Inventory | `localhost:8200` | `inventory-service:8200` | `inventory-service:8200` |
| Order     | `localhost:8300` | `order-service:8300`     | `order-service:8300`     |
| Payment   | `localhost:8400` | `payment-service:8400`   | `payment-service:8400`   |

O perfil padrão é `dev`.

Nos ambientes Docker e Kubernetes, o perfil é definido pela variável de ambiente `SPRING_PROFILES_ACTIVE`.

## Containerização

Cada aplicação possui um Dockerfile independente, utilizando Multi-stage Build.

```mermaid
flowchart LR
    A[Código-fonte e pom.xml] --> B[Imagem Maven com JDK 25]
    B --> C[Compilação Maven]
    C --> D[app.jar]
    D --> E[Imagem Eclipse Temurin JRE 25]
    E --> F[Container da aplicação]
```

A primeira etapa realiza a compilação do projeto. A segunda contém apenas o ambiente de execução Java e o artefato compilado.

As aplicações executam utilizando um usuário sem privilégios de root.

| Imagem              | Tag     |
| :------------------ | :------ |
| `api-gateway`       | `1.0`   |
| `inventory-service` | `1.0`   |
| `order-service`     | `1.0`   |
| `payment-service`   | `1.0`   |
| `apache/kafka`      | `4.1.1` |

As mesmas imagens são utilizadas nos ambientes Docker Compose e Kubernetes.

### Docker Compose

O arquivo `compose.yaml` geral centraliza a execução das quatro aplicações e da infraestrutura Kafka.

```mermaid
flowchart TD
    A[Kafka Broker] --> B[Kafka Init]
    B --> I[Inventory Service]
    B --> O[Order Service]
    B --> P[Payment Service]
    I --> G[API Gateway]
    O --> G
    P --> G
```

O serviço `kafka-init` provisiona os tópicos automaticamente.

A conclusão do provisionamento é uma condição para a inicialização dos microsserviços.

O API Gateway depende da inicialização dos containers dos microsserviços, mas não necessariamente da conclusão de suas verificações de saúde.

## Decisões arquiteturais

| Decisão                      | Motivação                                                  |
| :--------------------------- | :--------------------------------------------------------- |
| Microsserviços independentes | Separação de responsabilidades e escalabilidade individual |
| API Gateway                  | Centralização do acesso HTTP                               |
| Apache Kafka                 | Comunicação assíncrona e desacoplamento                    |
| KRaft                        | Coordenação do Kafka sem ZooKeeper                         |
| Docker                       | Padronização dos ambientes de execução                     |
| Multi-stage Build            | Separação entre compilação e execução                      |
| Kubernetes Services          | Descoberta de serviços e balanceamento nativo              |
| Deployments                  | Gerenciamento de réplicas das aplicações                   |
| StatefulSet                  | Identidade estável e armazenamento persistente do Kafka    |
| Spring Boot Actuator         | Verificação de saúde e exposição de métricas               |
| Aplicações stateless         | Facilitar a distribuição e substituição de réplicas        |

O escopo inicial não utiliza Lombok, Spring Data JPA, bancos de dados, Eureka, Spring Cloud LoadBalancer, ZooKeeper ou autenticação.

A infraestrutura foi dimensionada para estudos em ambiente local. O Kafka possui apenas um broker, e as aplicações não implementam persistência de negócio ou garantias de processamento exatamente uma vez.

[Voltar ao README](../README.md)
