# Apache Kafka

[Voltar ao README](../README.md)

## Sumário

- [Visão geral](#visão-geral)
- [Infraestrutura](#infraestrutura)
- [Tópicos](#tópicos)
- [Fluxo de eventos](#fluxo-de-eventos)
- [Contratos dos eventos](#contratos-dos-eventos)
- [Producers e Consumers](#producers-e-consumers)
- [Consumer Groups](#consumer-groups)
- [Particionamento e ordenação](#particionamento-e-ordenação)
- [Configurações dos ambientes](#configurações-dos-ambientes)
- [Provisionamento dos tópicos](#provisionamento-dos-tópicos)
- [Armazenamento persistente](#armazenamento-persistente)
- [Validação e gerenciamento](#validação-e-gerenciamento)
- [Garantias de processamento](#garantias-de-processamento)

## Visão geral

O Apache Kafka é utilizado como infraestrutura de mensageria responsável pela comunicação assíncrona entre os microsserviços.

A comunicação orientada a eventos permite que as aplicações realizem suas operações sem depender de chamadas HTTP diretas entre as etapas do fluxo de negócio.

## Infraestrutura

| Configuração                  | Valor                |
| :---------------------------- | :------------------- |
| Versão                        | Apache Kafka 4.1.1   |
| Imagem                        | `apache/kafka:4.1.1` |
| Modo de operação              | KRaft                |
| Brokers                       | 1                    |
| Controllers                   | 1                    |
| Process Roles                 | `broker,controller`  |
| Node ID                       | 1                    |
| Partições por tópico          | 3                    |
| Replication Factor            | 1                    |
| Criação automática de tópicos | Desabilitada         |
| Protocolo                     | PLAINTEXT            |

O Kafka utiliza o modo combinado do KRaft, no qual o mesmo processo executa os papéis de broker e controller.

### Broker

Responsável pelo armazenamento das mensagens, atendimento dos produtores e disponibilização dos eventos aos consumidores.

### Controller

Responsável pelo gerenciamento dos metadados do cluster, liderança das partições e coordenação dos brokers.

O KRaft elimina a necessidade de uma infraestrutura ZooKeeper.

### Docker Compose

No ambiente Docker, o Kafka é executado a partir do arquivo:

```text
infrastructure/kafka/compose.yaml
```

O ambiente Docker Compose geral reutiliza esse arquivo por meio da propriedade `include`.

### Kubernetes

No Kubernetes, o Kafka é implantado utilizando:

```text
infrastructure/kafka/
├── service.yaml
├── statefulset.yaml
└── topics.yaml
```

| Recurso           | Nome                        | Responsabilidade            |
| :---------------- | :-------------------------- | :-------------------------- |
| StatefulSet       | `kafka-broker`              | Gerenciamento do broker     |
| ClusterIP Service | `kafka-broker`              | Acesso interno ao Kafka     |
| Headless Service  | `kafka-broker-headless`     | Identidade DNS do broker    |
| Pod               | `kafka-broker-0`            | Execução do Kafka           |
| PVC               | `kafka-data-kafka-broker-0` | Armazenamento persistente   |
| Job               | `kafka-init`                | Provisionamento dos tópicos |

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

## Fluxo de eventos

```mermaid
flowchart TD
    A[Order Service] --> B[order.created]
    B --> C[Inventory Service]
    C --> D[inventory.reserved]
    D --> E[Payment Service]
    E --> F[payment.completed]
    F --> G[Order Service]
    G --> H[Conclusão registrada nos logs]
```

O fluxo representa o cenário de sucesso das operações de pedido, estoque e pagamento.

A criação do pedido retorna uma resposta HTTP após a confirmação da publicação inicial no Kafka. As demais etapas são executadas de forma assíncrona.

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

## Provisionamento dos tópicos

### Ambiente local

Os tópicos são criados manualmente antes da inicialização das aplicações.

```powershell
$topics = @(
    'order.created',
    'inventory.reserved',
    'payment.completed'
)

foreach ($topic in $topics) {
    docker exec kafka-broker /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-broker:29092 --create --if-not-exists --topic $topic --partitions 3 --replication-factor 1
}
```

### Ambiente Docker

O serviço `kafka-init`, definido no `compose.yaml` geral, realiza automaticamente o provisionamento.

```mermaid
flowchart TD
    A[Kafka iniciado] --> B[Healthcheck aprovado]
    B --> C[kafka-init]
    C --> D[Criação dos tópicos]
    D --> E[Inicialização dos microsserviços]
```

O container temporário é encerrado com código `0` após concluir sua execução.

### Ambiente Kubernetes

O provisionamento é realizado pelo Job `kafka-init`.

```powershell
kubectl apply -f infrastructure/kafka/topics.yaml
kubectl wait --for=condition=complete job/kafka-init --timeout=600s
kubectl logs job/kafka-init
```

O Job verifica a disponibilidade do Kafka antes de criar os tópicos.

Caso seja necessário executar novamente o provisionamento:

```powershell
kubectl delete job kafka-init --ignore-not-found
kubectl apply -f infrastructure/kafka/topics.yaml
kubectl wait --for=condition=complete job/kafka-init --timeout=600s
```

A opção `--if-not-exists` evita erros durante a tentativa de criar tópicos existentes, mas não altera suas configurações.

## Armazenamento persistente

### Docker

O Kafka utiliza um volume denominado `kafka-data`, montado no diretório:

```text
/var/lib/kafka/data
```

Os dados são preservados quando os containers são removidos sem a opção `-v`.

Os projetos Compose podem utilizar volumes diferentes, dependendo de seus nomes.

### Kubernetes

| Configuração          | Valor                       |
| :-------------------- | :-------------------------- |
| StatefulSet           | `kafka-broker`              |
| PVC                   | `kafka-data-kafka-broker-0` |
| StorageClass          | `csi-hostpath-sc`           |
| Capacidade solicitada | 5Gi                         |
| Access Mode           | ReadWriteOnce               |
| Mount Path            | `/var/lib/kafka/data`       |

O volume persistente é solicitado automaticamente por meio de `volumeClaimTemplates`.

A recriação do Pod Kafka reutiliza o PVC existente.

O armazenamento do CSI Hostpath Driver é local e destinado a ambientes de desenvolvimento e estudos. Não oferece replicação distribuída dos dados entre os Nodes.

Os dados do ambiente Docker não são migrados automaticamente para o Kubernetes.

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

[Voltar ao README](../README.md)
