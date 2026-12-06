# Observabilidade

[Voltar ao README](../README.md)

## Sumário

- [Visão geral](#visão-geral)
- [Status da implementação](#status-da-implementação)
- [Spring Boot Actuator](#spring-boot-actuator)
- [Verificações de saúde](#verificações-de-saúde)
- [Metrics Server](#metrics-server)
- [Logs das aplicações](#logs-das-aplicações)
- [Monitoramento do Kafka](#monitoramento-do-kafka)
- [Micrometer](#micrometer)
- [Prometheus](#prometheus)
- [Grafana](#grafana)
- [Arquitetura de monitoramento](#arquitetura-de-monitoramento)
- [Indicadores de monitoramento](#indicadores-de-monitoramento)
- [Próximas implementações](#próximas-implementações)

## Visão geral

A observabilidade permite acompanhar o funcionamento das aplicações e da infraestrutura distribuída, facilitando a identificação de falhas, análise de desempenho e avaliação do comportamento dos microsserviços.

O projeto utiliza atualmente Spring Boot Actuator, verificações de saúde do Kubernetes, logs das aplicações e ferramentas administrativas do Kafka.

A integração com Prometheus e Grafana será realizada em uma etapa posterior.

## Status da implementação

**Legenda:** ✅ Concluído · 🟡 Em desenvolvimento · ⚪ Pendente

| Status | Recurso                        | Finalidade                           |
| :----: | :----------------------------- | :----------------------------------- |
|   ✅   | Spring Boot Actuator           | Saúde e métricas das aplicações      |
|   ✅   | Startup Probes                 | Verificação de inicialização         |
|   ✅   | Readiness Probes               | Disponibilidade dos Pods             |
|   ✅   | Liveness Probes                | Detecção de falhas                   |
|   ✅   | Requests e Limits              | Gerenciamento de recursos            |
|   ✅   | Logs das aplicações            | Acompanhamento das operações         |
|   ✅   | Logs Kafka                     | Monitoramento da mensageria          |
|   ✅   | Consumer Groups e Lag          | Acompanhamento do consumo            |
|   ✅   | Micrometer                     | Métricas básicas das aplicações      |
|   🟡   | Metrics Server                 | Métricas de CPU e memória do cluster |
|   ⚪   | Micrometer Prometheus Registry | Exportação de métricas               |
|   ⚪   | Prometheus                     | Coleta e armazenamento de métricas   |
|   ⚪   | Grafana                        | Visualização de métricas             |
|   ⚪   | Dashboards                     | Análise de desempenho                |
|   ⚪   | Horizontal Pod Autoscaler      | Escalabilidade automática            |

## Spring Boot Actuator

O Spring Boot Actuator disponibiliza endpoints administrativos para acompanhamento do funcionamento das aplicações.

Está presente nos quatro projetos Spring Boot:

- API Gateway
- Inventory Service
- Order Service
- Payment Service

### Configuração

```yaml
management:
    endpoints:
        web:
            exposure:
                include: health,info,metrics

    endpoint:
        health:
            probes:
                enabled: true
```

### Endpoints disponíveis

| Endpoint                         | Finalidade                         |
| :------------------------------- | :--------------------------------- |
| `/actuator/health`               | Estado geral da aplicação          |
| `/actuator/health/liveness`      | Estado de atividade                |
| `/actuator/health/readiness`     | Estado de disponibilidade          |
| `/actuator/info`                 | Informações da aplicação           |
| `/actuator/metrics`              | Métricas registradas               |
| `/actuator/metrics/{metricName}` | Consulta de uma métrica específica |

### Consulta no ambiente local

```powershell
curl.exe http://localhost:8765/actuator/health
curl.exe http://localhost:8200/actuator/health
curl.exe http://localhost:8300/actuator/health
curl.exe http://localhost:8400/actuator/health
```

### Consulta de métricas

```powershell
curl.exe http://localhost:8300/actuator/metrics
```

Exemplo de consulta de uma métrica específica:

```powershell
curl.exe http://localhost:8300/actuator/metrics/jvm.memory.used
```

A disponibilidade de cada métrica depende das instrumentações registradas na aplicação.

### Consulta no Kubernetes

Como os microsserviços utilizam Services ClusterIP, seus endpoints administrativos não são publicados diretamente na máquina hospedeira.

Para consultar temporariamente as métricas do Order Service:

```powershell
kubectl port-forward service/order-service 8300:8300
```

Em outro terminal:

```powershell
curl.exe http://localhost:8300/actuator/health
curl.exe http://localhost:8300/actuator/metrics
```

O comando `port-forward` estabelece acesso temporário a uma instância selecionada pelo Kubernetes.

Para analisar uma réplica específica, utilize:

```powershell
kubectl port-forward pod/NOME_DO_POD 8300:8300
```

## Verificações de saúde

O Kubernetes utiliza os endpoints de saúde para acompanhar o estado dos containers.

```mermaid
flowchart LR
    K[Kubelet] --> S[Startup Probe]
    K --> R[Readiness Probe]
    K --> L[Liveness Probe]

    S --> A[Spring Boot Actuator]
    R --> A
    L --> A
```

| Probe     | Endpoint                     | Finalidade                |
| :-------- | :--------------------------- | :------------------------ |
| Startup   | `/actuator/health/liveness`  | Verificar inicialização   |
| Readiness | `/actuator/health/readiness` | Verificar disponibilidade |
| Liveness  | `/actuator/health/liveness`  | Detectar falhas           |

As Probes são executadas individualmente em cada Pod.

### Consulta de saúde

```powershell
curl.exe http://localhost:8765/actuator/health
curl.exe http://localhost:8765/actuator/health/liveness
curl.exe http://localhost:8765/actuator/health/readiness
```

Exemplo de resposta:

```json
{
	"status": "UP"
}
```

O estado `UP` representa a disponibilidade das verificações realizadas pelo endpoint consultado.

### Verificar o estado dos Pods

```powershell
kubectl get pods
kubectl describe pod NOME_DO_POD
```

| Campo    | Finalidade                     |
| :------- | :----------------------------- |
| READY    | Containers prontos             |
| STATUS   | Estado apresentado pelo Pod    |
| RESTARTS | Quantidade de reinicializações |
| AGE      | Tempo desde a criação          |

### Verificar falhas de Probes

```powershell
kubectl describe pod NOME_DO_POD
```

Na seção `Events`, podem ser identificados eventos relacionados a:

- Falhas de inicialização.
- Falhas de Readiness Probe.
- Falhas de Liveness Probe.
- Reinicializações.
- Problemas de agendamento.
- Falhas de obtenção de imagens.

As configurações completas das Probes estão disponíveis na [documentação do Kubernetes](KUBERNETES.md).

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

## Monitoramento do Kafka

### Logs do broker

```powershell
kubectl logs kafka-broker-0 --tail=100
```

### Logs do provisionamento

```powershell
kubectl logs job/kafka-init
```

### Verificar tópicos

```powershell
kubectl exec kafka-broker-0 -- /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-broker:9092 --describe
```

### Monitorar Consumer Groups

```powershell
kubectl exec kafka-broker-0 -- /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka-broker:9092 --describe --all-groups
```

### Consumer Lag

O consumer lag representa a diferença entre o final do log da partição e o offset confirmado pelo grupo de consumidores.

```text
LAG = LOG-END-OFFSET - CURRENT-OFFSET
```

| Indicador      | Significado                     |
| :------------- | :------------------------------ |
| CURRENT-OFFSET | Offset confirmado               |
| LOG-END-OFFSET | Próxima posição de escrita      |
| LAG            | Registros ainda não confirmados |

Um lag momentaneamente elevado pode ocorrer durante picos de produção ou processamento.

O crescimento contínuo do lag pode indicar:

- Capacidade insuficiente dos consumidores.
- Falhas durante o processamento.
- Indisponibilidade de uma aplicação.
- Desequilíbrio entre produção e consumo.
- Limitações de paralelismo.

Após a conclusão do processamento, espera-se que o lag retorne a zero quando não existirem novas mensagens pendentes.

### Monitoramento do KRaft

```powershell
kubectl exec kafka-broker-0 -- /opt/kafka/bin/kafka-metadata-quorum.sh --bootstrap-server kafka-broker:9092 describe --status
```

Esse comando permite consultar informações sobre a coordenação do cluster Kafka.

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

A integração com o Micrometer Prometheus Registry será realizada posteriormente.

## Prometheus

**Status: planejado.**

O Prometheus será responsável pela coleta periódica e armazenamento de métricas das aplicações.

### Configuração prevista

Cada aplicação disponibilizará um endpoint no formato esperado pelo Prometheus.

```text
/actuator/prometheus
```

Será utilizada a dependência:

```xml
<dependency>
    <groupId>io.micrometer</groupId>
    <artifactId>micrometer-registry-prometheus</artifactId>
</dependency>
```

A configuração de exposição dos endpoints será atualizada:

```yaml
management:
    endpoints:
        web:
            exposure:
                include: health,info,metrics,prometheus
```

A dependência e a configuração apresentadas são previstas para a etapa de observabilidade e ainda não fazem parte da implementação confirmada.

### Coleta de métricas

O Prometheus deverá coletar métricas de cada réplica das aplicações individualmente.

Essa abordagem permitirá comparar o comportamento de diferentes Pods, identificar desequilíbrios e acompanhar alterações na quantidade de réplicas.

O método de descoberta e coleta dos Pods será definido durante a implantação do Prometheus.

| Configuração prevista   | Valor                  |
| :---------------------- | :--------------------- |
| Porta                   | 9090                   |
| Ambiente                | Kubernetes             |
| Formato                 | Prometheus             |
| Endpoint das aplicações | `/actuator/prometheus` |

O monitoramento do broker Kafka poderá exigir instrumentação ou exporter adicional, pois as métricas Actuator dos microsserviços não substituem as métricas internas do broker.

## Grafana

**Status: planejado.**

O Grafana será responsável pela apresentação visual das métricas coletadas pelo Prometheus.

### Dashboards previstos

- Visão geral das aplicações.
- Distribuição de requisições entre réplicas.
- Utilização de CPU.
- Utilização de memória.
- Métricas da JVM.
- Taxa de requisições HTTP.
- Tempo de resposta.
- Taxa de erros.
- Disponibilidade das instâncias.
- Métricas de mensageria, quando instrumentadas.

| Configuração prevista | Valor      |
| :-------------------- | :--------- |
| Porta                 | 3000       |
| Data Source           | Prometheus |
| Ambiente              | Kubernetes |

## Arquitetura de monitoramento

### Arquitetura atual

```mermaid
flowchart TD
    U[Desenvolvedor] --> K[Kubectl]
    K --> L[Logs dos containers]
    K --> M[Metrics Server]
    K --> E[Eventos Kubernetes]

    M --> N[Nodes e Pods]

    A[Aplicações Spring Boot] --> H[Actuator]
    H --> P[Probes Kubernetes]

    A --> L
    F[Kafka Broker] --> L
    U --> C[Ferramentas administrativas Kafka]
    C --> F
```

### Arquitetura prevista

```mermaid
flowchart TD
    subgraph Apps[Aplicações Spring Boot]
        G[API Gateway]
        I[Inventory Service]
        O[Order Service]
        P[Payment Service]
    end

    G --> M[Micrometer Prometheus Registry]
    I --> M
    O --> M
    P --> M

    M --> E[Endpoints Actuator Prometheus]
    PR[Prometheus] -->|Coleta individual por réplica| E

    GR[Grafana] -->|Consulta de métricas| PR

    MS[Metrics Server] --> HPA[Horizontal Pod Autoscaler]
    HPA --> D[Deployments]
```

O Prometheus e o Grafana ainda não foram implantados.

O Metrics Server e o Prometheus possuem responsabilidades distintas. O Metrics Server fornece métricas de recursos para o Kubernetes, enquanto o Prometheus permite coleta e análise histórica de métricas instrumentadas.

## Indicadores de monitoramento

| Indicador                   | Finalidade                              |
| :-------------------------- | :-------------------------------------- |
| Disponibilidade dos Pods    | Identificar instâncias indisponíveis    |
| Reinicializações            | Identificar instabilidade               |
| CPU                         | Avaliar processamento                   |
| Memória                     | Avaliar consumo e risco de encerramento |
| Requisições por segundo     | Avaliar capacidade de atendimento       |
| Tempo de resposta           | Avaliar latência                        |
| Taxa de erros               | Identificar falhas de atendimento       |
| Consumer Lag                | Avaliar capacidade de consumo           |
| Distribuição de requisições | Avaliar balanceamento                   |
| Quantidade de réplicas      | Acompanhar escalabilidade               |

Os resultados quantitativos serão registrados após os testes de carga e disponibilidade.

## Próximas implementações

- [ ] Validar a coleta de métricas pelo Metrics Server.
- [ ] Configurar o Horizontal Pod Autoscaler.
- [ ] Validar a escalabilidade automática.
- [ ] Adicionar Micrometer Prometheus Registry.
- [ ] Configurar o endpoint `/actuator/prometheus`.
- [ ] Implantar o Prometheus no Kubernetes.
- [ ] Configurar a descoberta das réplicas.
- [ ] Avaliar a instrumentação das métricas Kafka.
- [ ] Implantar o Grafana no Kubernetes.
- [ ] Configurar a fonte de dados Prometheus.
- [ ] Criar dashboards de monitoramento.
- [ ] Executar testes de carga.
- [ ] Analisar e documentar os resultados.

[Voltar ao README](../README.md)
