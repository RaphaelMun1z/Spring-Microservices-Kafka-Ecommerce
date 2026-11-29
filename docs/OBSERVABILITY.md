# Observabilidade

[Voltar ao README](../README.md)

## Sumário

- [Arquitetura](#arquitetura)
- [Componentes](#componentes)
- [Endpoints](#endpoints)
- [Métricas](#métricas)
- [Verificações de saúde](#verificações-de-saúde)
- [Dashboards](#dashboards)
- [Arquivos de infraestrutura](#arquivos-de-infraestrutura)

## Arquitetura

```mermaid
flowchart TD
    subgraph Apps[Aplicações Spring Boot]
        G[API Gateway]
        O[Order Service]
        I[Inventory Service]
        P[Payment Service]
    end

    G --> M[Actuator / Micrometer]
    O --> M
    I --> M
    P --> M

    PR[Prometheus] -->|Coleta de métricas| M
    GR[Grafana] -->|Consulta| PR

    K[Kubelets] --> MS[Metrics Server]
    HPA[Horizontal Pod Autoscaler] -->|API de métricas| MS
```

A caixa Actuator / Micrometer representa os componentes presentes em cada aplicação, não um serviço centralizado.

## Componentes

| Status | Componente                     | Responsabilidade                                                |
| :----: | :----------------------------- | :-------------------------------------------------------------- |
|   🟡   | Spring Boot Actuator           | Exposição de informações e verificações de saúde                |
|   ⚪   | Micrometer Prometheus Registry | Exportação de métricas no formato Prometheus                    |
|   ⚪   | Prometheus                     | Coleta e armazenamento de métricas                              |
|   ⚪   | Grafana                        | Visualização de métricas                                        |
|   ⚪   | Metrics Server                 | Disponibilização de métricas de CPU e memória para o Kubernetes |

O Metrics Server atende ao monitoramento de recursos e ao HPA. O Prometheus atende à coleta e análise de métricas de observabilidade.

## Endpoints

Disponíveis nas respectivas portas HTTP das aplicações.

| Status | Método | Endpoint                     | Responsabilidade             |
| :----: | :----: | :--------------------------- | :--------------------------- |
|   🟡   |  GET   | `/actuator/health`           | Saúde geral                  |
|   🟡   |  GET   | `/actuator/health/liveness`  | Funcionamento da aplicação   |
|   🟡   |  GET   | `/actuator/health/readiness` | Disponibilidade para tráfego |
|   🟡   |  GET   | `/actuator/info`             | Informações da aplicação     |
|   🟡   |  GET   | `/actuator/metrics`          | Métricas registradas         |
|   ⚪   |  GET   | `/actuator/prometheus`       | Exportação de métricas       |

### Configuração compartilhada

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

| Propriedade             | Responsabilidade                           |
| :---------------------- | :----------------------------------------- |
| `web.exposure.include`  | Endpoints disponibilizados via HTTP        |
| `health.probes.enabled` | Habilitação dos grupos de saúde das probes |

## Métricas

### Aplicações

| Métrica                | Responsabilidade                     |
| :--------------------- | :----------------------------------- |
| `http.server.requests` | Quantidade e duração das requisições |
| `process.cpu.usage`    | Consumo de CPU do processo           |
| `system.cpu.usage`     | Utilização de CPU do sistema         |
| `jvm.memory.used`      | Memória utilizada pela JVM           |
| `jvm.memory.max`       | Limite das áreas de memória da JVM   |
| `jvm.threads.live`     | Quantidade de threads ativas         |
| `process.uptime`       | Tempo de execução da aplicação       |

### Kubernetes

| Indicador            | Responsabilidade               |
| :------------------- | :----------------------------- |
| CPU por Pod          | Utilização de processamento    |
| Memória por Pod      | Consumo de memória             |
| Réplicas disponíveis | Disponibilidade das aplicações |
| Reinicializações     | Estabilidade dos containers    |
| Estado dos Pods      | Condições de execução          |

### Kafka

| Indicador            | Responsabilidade                |
| :------------------- | :------------------------------ |
| Consumer Lag         | Atraso no consumo das mensagens |
| Taxa de produção     | Volume de mensagens publicadas  |
| Taxa de consumo      | Volume de mensagens consumidas  |
| Partições atribuídas | Distribuição do processamento   |

A disponibilidade dessas métricas depende da instrumentação e dos coletores configurados. Métricas de estado do Kubernetes e consumer lag podem exigir componentes complementares.

## Verificações de saúde

| Propriedade                           |   Liveness    | Readiness |
| :------------------------------------ | :-----------: | :-------: |
| Verifica funcionamento                |      Sim      |     —     |
| Verifica disponibilidade para tráfego |       —       |    Sim    |
| Pode provocar reinicialização         |      Sim      |    Não    |
| Retira a instância do tráfego         | Indiretamente |    Sim    |

Os endpoints são utilizados pelas probes configuradas nos Deployments do Kubernetes.

## Dashboards

### Dashboards planejados

| Status | Dashboard      | Indicadores                                  |
| :----: | :------------- | :------------------------------------------- |
|   ⚪   | API Gateway    | Requisições, latência e erros HTTP           |
|   ⚪   | Microsserviços | CPU, memória, JVM e requisições              |
|   ⚪   | Kubernetes     | Pods, réplicas e utilização de recursos      |
|   ⚪   | Kafka          | Produção, consumo e consumer lag             |
|   ⚪   | Load Balancing | Distribuição de requisições entre instâncias |

## Arquivos de infraestrutura

```text
infrastructure/observability/
├── prometheus/
│   ├── configmap.yaml
│   ├── deployment.yaml
│   └── service.yaml
└── grafana/
    ├── deployment.yaml
    ├── service.yaml
    └── dashboards/
```