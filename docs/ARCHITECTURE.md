# Arquitetura

[Voltar ao README](../README.md)

## Sumário

- [Visão geral](#visão-geral)
- [Comunicação](#comunicação)
- [Estrutura do projeto](#estrutura-do-projeto)
- [Organização dos microsserviços](#organização-dos-microsserviços)
- [Organização do API Gateway](#organização-do-api-gateway)
- [Ambientes](#ambientes)
- [Roteamento](#roteamento)
- [Decisões arquiteturais](#decisões-arquiteturais)

## Visão geral

```mermaid
flowchart TD
    C[Cliente] --> G[API Gateway]

    G --> O[Order Service]
    G --> I[Inventory Service]
    G --> P[Payment Service]

    O <--> K[Apache Kafka]
    I <--> K
    P <--> K
```

| Componente        | Responsabilidade                                     |
| :---------------- | :--------------------------------------------------- |
| API Gateway       | Centralização do acesso externo e roteamento HTTP    |
| Order Service     | Gerenciamento de pedidos                             |
| Inventory Service | Gerenciamento de estoque                             |
| Payment Service   | Processamento de pagamentos                          |
| Apache Kafka      | Integração assíncrona entre microsserviços           |
| Kubernetes        | Orquestração, descoberta de serviços e balanceamento |

## Comunicação

| Tipo          | Tecnologia           | Aplicação                                       |
| :------------ | :------------------- | :---------------------------------------------- |
| Síncrona      | HTTP / REST          | Requisições externas e consultas entre serviços |
| Assíncrona    | Apache Kafka         | Comunicação orientada a eventos                 |
| Roteamento    | Spring Cloud Gateway | Seleção do microsserviço de destino             |
| Descoberta    | Kubernetes DNS       | Resolução dos endereços internos                |
| Balanceamento | Kubernetes Services  | Distribuição de conexões entre réplicas         |

- [Fluxo de eventos](KAFKA.md#fluxo-de-eventos)
- [Balanceamento de carga](KUBERNETES.md#balanceamento-de-carga)

## Estrutura do projeto

```text
ecommerce/
├── api-gateway/
│   ├── src/
│   ├── k8s/
│   ├── Dockerfile
│   └── pom.xml
├── inventory-service/
│   ├── src/
│   ├── k8s/
│   ├── Dockerfile
│   └── pom.xml
├── order-service/
│   ├── src/
│   ├── k8s/
│   ├── Dockerfile
│   └── pom.xml
├── payment-service/
│   ├── src/
│   ├── k8s/
│   ├── Dockerfile
│   └── pom.xml
├── infrastructure/
│   ├── kafka/
│   └── observability/
├── docs/
└── README.md
```

Os quatro projetos Maven são independentes e organizados em um monorepositório.

Os diretórios de infraestrutura, Dockerfiles e manifests representam a estrutura planejada.

## Organização dos microsserviços

Padrão adotado pelos serviços Order, Inventory e Payment.

```text
config/
controllers/
└── contracts/
dtos/
├── req/
└── res/
entities/
exceptions/
└── models/
messaging/
├── consumers/
├── events/
└── producers/
proxy/
repositories/
security/
services/
```

| Pacote                  | Responsabilidade                          |
| :---------------------- | :---------------------------------------- |
| `config`                | Configurações da aplicação                |
| `controllers`           | Endpoints REST                            |
| `controllers/contracts` | Contratos e documentação OpenAPI          |
| `dtos/req`              | Objetos de entrada                        |
| `dtos/res`              | Objetos de resposta                       |
| `entities`              | Entidades de domínio e persistência       |
| `exceptions`            | Tratamento global de exceções             |
| `exceptions/models`     | Exceções personalizadas                   |
| `messaging/consumers`   | Consumo de eventos Kafka                  |
| `messaging/events`      | Contratos dos eventos                     |
| `messaging/producers`   | Publicação de eventos Kafka               |
| `proxy`                 | Comunicação síncrona entre microsserviços |
| `repositories`          | Acesso e persistência de dados            |
| `security`              | Autenticação e autorização                |
| `services`              | Regras de negócio                         |

### Relacionamento entre as camadas

```mermaid
flowchart TD
    HTTP[Requisição HTTP] --> C[Controllers]
    C --> S[Services]

    S --> R[Repositories]
    S --> P[Proxy]
    S --> MP[Producers]

    R --> DB[(Banco de dados)]
    P --> MS[Microsserviços]
    MP --> K[Apache Kafka]

    K --> MC[Consumers]
    MC --> S
```

A persistência e a segurança estão previstas para etapas futuras.

## Organização do API Gateway

```text
config/
controllers/
└── contracts/
exceptions/
└── models/
filters/
security/
```

| Pacote                  | Responsabilidade                            |
| :---------------------- | :------------------------------------------ |
| `config`                | Configurações do Gateway, roteamento e CORS |
| `controllers`           | Endpoints próprios do Gateway               |
| `controllers/contracts` | Contratos e documentação OpenAPI            |
| `exceptions`            | Tratamento de erros no ambiente reativo     |
| `exceptions/models`     | Exceções personalizadas                     |
| `filters`               | Interceptação de requisições e respostas    |
| `security`              | Autenticação e autorização                  |

O Gateway não possui entidades de negócio, repositórios ou componentes Kafka.

## Ambientes

### Arquivos de configuração

```text
src/main/resources/
├── application.yaml
├── application-dev.yaml
└── application-k8s.yaml
```

| Arquivo                | Responsabilidade             |
| :--------------------- | :--------------------------- |
| `application.yaml`     | Configurações compartilhadas |
| `application-dev.yaml` | Execução local               |
| `application-k8s.yaml` | Execução no Kubernetes       |

| Propriedade         | Valor                    |
| :------------------ | :----------------------- |
| Perfil padrão       | `dev`                    |
| Perfil Kubernetes   | `k8s`                    |
| Variável de seleção | `SPRING_PROFILES_ACTIVE` |

### Endereços

| Componente | Perfil `dev`     | Perfil `k8s`             |
| :--------- | :--------------- | :----------------------- |
| Gateway    | `localhost:8765` | `api-gateway:8765`       |
| Inventory  | `localhost:8200` | `inventory-service:8200` |
| Order      | `localhost:8300` | `order-service:8300`     |
| Payment    | `localhost:8400` | `payment-service:8400`   |
| Kafka      | `localhost:9092` | `kafka-broker:9092`      |

## Roteamento

| Identificador da rota | Path                | Propriedade de destino   |
| :-------------------- | :------------------ | :----------------------- |
| `order-service`       | `/api/orders/**`    | `services.order.url`     |
| `inventory-service`   | `/api/inventory/**` | `services.inventory.url` |
| `payment-service`     | `/api/payments/**`  | `services.payment.url`   |

As rotas são compartilhadas entre os ambientes. Os endereços de destino são definidos nos arquivos específicos de cada perfil.

## Decisões arquiteturais

| Decisão                          | Justificativa                                     |
| :------------------------------- | :------------------------------------------------ |
| Projetos Maven independentes     | Compilação e implantação individual               |
| Monorepositório                  | Organização centralizada do projeto               |
| Gateway WebFlux                  | Roteamento HTTP reativo                           |
| Kafka                            | Comunicação assíncrona e desacoplamento           |
| KRaft                            | Coordenação nativa do Kafka, sem ZooKeeper        |
| Kubernetes DNS                   | Descoberta de serviços sem Eureka                 |
| Kubernetes Services              | Balanceamento sem Spring Cloud LoadBalancer       |
| Perfis Spring Boot               | Separação das configurações por ambiente          |
| Java sem Lombok                  | Utilização de recursos nativos da linguagem       |
| Operações inicialmente simuladas | Validação da infraestrutura antes da persistência |