# Apache Kafka

[Voltar ao README](../README.md)

> Status: planejado.

## Sumário

- [Infraestrutura](#infraestrutura)
- [Fluxo de eventos](#fluxo-de-eventos)
- [Tópicos](#tópicos)
- [Grupos de consumidores](#grupos-de-consumidores)
- [Distribuição de consumidores](#distribuição-de-consumidores)
- [Configurações](#configurações)

## Infraestrutura

| Propriedade           | Valor          |
| :-------------------- | :------------- |
| Nome do recurso       | `kafka-broker` |
| Modo de operação      | KRaft          |
| Brokers               | 1              |
| Controllers           | 1              |
| Porta dos clientes    | `9092`         |
| Porta do controller   | `9093`         |
| Formato das mensagens | JSON           |

```mermaid
flowchart TD
    O[Order Service] <--> B
    I[Inventory Service] <--> B
    P[Payment Service] <--> B

    subgraph K[Kafka - KRaft]
        B[Broker]
        C[Controller]
        B <--> C
    end
```

| Componente | Responsabilidade                                    |
| :--------- | :-------------------------------------------------- |
| Broker     | Armazenamento e disponibilização das mensagens      |
| Controller | Coordenação do cluster e gerenciamento de metadados |

Inicialmente, um único processo Kafka acumulará os dois papéis.

## Fluxo de eventos

```mermaid
sequenceDiagram
    participant C as Cliente
    participant G as API Gateway
    participant O as Order
    participant K as Kafka
    participant I as Inventory
    participant P as Payment

    C->>G: POST /api/orders
    G->>O: Criar pedido
    O->>K: order.created
    O-->>G: Pedido recebido
    G-->>C: HTTP 202 Accepted

    K->>I: order.created
    I->>K: inventory.reserved

    K->>P: inventory.reserved
    P->>K: payment.completed

    K->>O: payment.completed
```

O fluxo inicial representa apenas o cenário de sucesso, com operações simuladas.

## Tópicos

| Status | Tópico               | Produtor  | Consumidor |
| :----: | :------------------- | :-------- | :--------- |
|   ⚪   | `order.created`      | Order     | Inventory  |
|   ⚪   | `inventory.reserved` | Inventory | Payment    |
|   ⚪   | `payment.completed`  | Payment   | Order      |

### Configuração dos tópicos

| Propriedade          | Valor                   |
| :------------------- | :---------------------- |
| Partições por tópico | 3                       |
| Fator de replicação  | 1                       |
| Chave das mensagens  | Identificador do pedido |
| Serialização         | JSON                    |

O identificador do pedido é utilizado como chave para direcionar eventos relacionados à mesma partição de um tópico, considerando a estratégia de particionamento adotada.

## Grupos de consumidores

| Microsserviço | Consumer Group            | Tópico consumido     |
| :------------ | :------------------------ | :------------------- |
| Order         | `order-service-group`     | `payment.completed`  |
| Inventory     | `inventory-service-group` | `order.created`      |
| Payment       | `payment-service-group`   | `inventory.reserved` |

As réplicas de um mesmo microsserviço compartilham seu grupo de consumidores.

## Distribuição de consumidores

```mermaid
flowchart TD
    subgraph K[Kafka Topic]
        P0[Partição 0]
        P1[Partição 1]
        P2[Partição 2]
    end

    subgraph G[Consumer Group]
        C1[Consumidor 1]
        C2[Consumidor 2]
    end

    P0 --> C1
    P1 --> C1
    P2 --> C2
```

| Partições | Consumidores | Distribuição possível                  |
| :-------: | :----------: | :------------------------------------- |
|     3     |      1       | Um consumidor com três partições       |
|     3     |      2       | Um consumidor com duas e outro com uma |
|     3     |      3       | Uma partição por consumidor            |
|     3     |      4       | Um consumidor ocioso                   |

A distribuição considera consumidores do mesmo grupo inscritos no mesmo tópico.

## Configurações

### Clientes Spring Boot

| Propriedade         | Responsabilidade                                 |
| :------------------ | :----------------------------------------------- |
| `bootstrap-servers` | Endereços iniciais para descoberta dos brokers   |
| `group-id`          | Identificador do grupo de consumidores           |
| `auto-offset-reset` | Comportamento quando não existe um offset válido |

**Política de consumo:** `earliest`

O consumo inicia pela mensagem mais antiga ainda disponível quando não existe um offset válido registrado para o grupo.

### Broker Kafka

| Propriedade                        | Responsabilidade                               |
| :--------------------------------- | :--------------------------------------------- |
| `node.id`                          | Identificação do processo Kafka                |
| `process.roles`                    | Papéis de broker e controller                  |
| `listeners`                        | Interfaces e portas de recebimento de conexões |
| `advertised.listeners`             | Endereços divulgados aos clientes              |
| `controller.listener.names`        | Listeners utilizados pelos controllers         |
| `inter.broker.listener.name`       | Listener de comunicação entre brokers          |
| `offsets.topic.replication.factor` | Replicação do tópico interno de offsets        |
| `num.partitions`                   | Quantidade padrão de partições                 |
| `log.dirs`                         | Diretórios de armazenamento                    |

Os endereços utilizados em cada ambiente estão definidos na [documentação de arquitetura](ARCHITECTURE.md#ambientes).