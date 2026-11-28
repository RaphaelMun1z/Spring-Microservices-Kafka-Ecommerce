# Ecommerce — Microsserviços com Kubernetes e Kafka

<div align="center">
  <img src="https://img.shields.io/badge/status-em%20desenvolvimento-EAB308?style=for-the-badge" alt="Status: em desenvolvimento">
  <img src="https://img.shields.io/badge/Java-25-E76F00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 25">
  <img src="https://img.shields.io/badge/Spring%20Boot-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot">
  <img src="https://img.shields.io/badge/Kubernetes-326CE5?style=for-the-badge&logo=kubernetes&logoColor=white" alt="Kubernetes">
  <img src="https://img.shields.io/badge/Apache%20Kafka-KRaft-231F20?style=for-the-badge&logo=apachekafka" alt="Apache Kafka KRaft">
  <img src="https://img.shields.io/badge/Docker-2496ED?style=for-the-badge&logo=docker&logoColor=white" alt="Docker">
</div>

## Sumário

- [Arquitetura](#arquitetura)
- [Portas e serviços](#portas-e-serviços)
  - [Infraestrutura de apoio](#infraestrutura-de-apoio)
  - [Microsserviços](#microsserviços)
  - [Recursos do Kubernetes](#recursos-do-kubernetes)
- [Fluxo de negócio e eventos](#fluxo-de-negócio-e-eventos)
  - [Tópicos planejados](#tópicos-planejados)
- [Stack tecnológica](#stack-tecnológica)
- [Estrutura prevista](#estrutura-prevista)
- [Como executar localmente](#como-executar-localmente)
  - [Pré-requisitos](#pré-requisitos)
  - [Inicie o cluster](#1-inicie-o-cluster)
  - [Construa e disponibilize as imagens](#2-construa-e-disponibilize-as-imagens)
  - [Implante a infraestrutura e aplicações](#3-implante-a-infraestrutura-e-aplicações)
- [Validação do balanceamento de carga](#validação-do-balanceamento-de-carga)
  - [Endpoints previstos](#endpoints-previstos)
  - [Teste de distribuição](#teste-de-distribuição)
  - [Escalabilidade e recuperação](#escalabilidade-e-recuperação)

## Arquitetura

O backend segue uma arquitetura de microsserviços, na qual cada aplicação possui uma responsabilidade de negócio e pode ser implantada e escalada independentemente.

O Spring Cloud Gateway centraliza o acesso HTTP e realiza o roteamento das requisições. Os Services do Kubernetes disponibilizam endereços estáveis, realizam a descoberta de serviços por DNS e permitem a distribuição de conexões entre réplicas. O Apache Kafka integra as etapas assíncronas do fluxo de pedidos.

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

    O1 <--> K[Apache Kafka - KRaft]
    O2 <--> K
    I1 <--> K
    I2 <--> K
    P1 <--> K
    P2 <--> K
```

O roteamento ocorre dentro de cada réplica do API Gateway, sendo a caixa de roteamento apenas uma representação lógica.

Os Pods podem ser distribuídos entre diferentes Nodes, enquanto os Services permanecem como recursos lógicos, independentemente da localização física das aplicações.

A arquitetura apresenta dois níveis de balanceamento de carga:

- **Balanceamento externo:** distribuição de conexões entre as réplicas do API Gateway.
- **Balanceamento interno:** distribuição de conexões entre as réplicas do microsserviço selecionado pelo API Gateway.

O Kafka, por sua vez, permite a distribuição do processamento assíncrono por meio da atribuição de partições aos consumidores de um mesmo grupo.

## Portas e serviços

**Legenda:** ✅ Concluído · 🟡 Em desenvolvimento · 🔴 Não implementado · ⚪ Planejado ou não verificado

### Infraestrutura de apoio

| Status | Componente | Porta local | Papel |
| :----: | :--------- | :---------: | :---- |
| ⚪ | Spring Cloud Gateway | `8765` | Roteamento das requisições HTTP |
| ⚪ | Apache Kafka (KRaft) | `9092` | Mensageria e integração orientada a eventos |
| ⚪ | Docker | — | Construção e execução de containers |
| ⚪ | Kubernetes (Minikube) | — | Orquestração, descoberta e balanceamento de carga |
| ⚪ | Prometheus | `9090` | Coleta e armazenamento de métricas |
| ⚪ | Grafana | `3000` | Visualização de métricas e dashboards |

### Microsserviços

| Status do serviço | Microsserviço | Porta da aplicação | Papel |
| :---------------: | :------------ | :----------------: | :---- |
| ⚪ | Inventory Service | `8200` | Gestão de estoque e reservas |
| ⚪ | Order Service | `8300` | Criação e processamento de pedidos |
| ⚪ | Payment Service | `8400` | Processamento simulado de pagamentos |

### Recursos do Kubernetes

| Status | Componente | Recurso | Réplicas iniciais | Papel |
| :----: | :--------- | :------ | :---------------: | :---- |
| ⚪ | API Gateway | Deployment / LoadBalancer | `3` | Acesso externo e balanceamento entre Gateways |
| ⚪ | Inventory Service | Deployment / ClusterIP | `2` | Acesso interno e balanceamento entre réplicas |
| ⚪ | Order Service | Deployment / ClusterIP | `2` | Acesso interno e balanceamento entre réplicas |
| ⚪ | Payment Service | Deployment / ClusterIP | `2` | Acesso interno e balanceamento entre réplicas |
| ⚪ | Apache Kafka | StatefulSet / ClusterIP | `1` | Broker e controller em modo KRaft |
| ⚪ | Horizontal Pod Autoscaler | HPA | — | Escalabilidade horizontal automática |
| ⚪ | Metrics Server | — | — | Disponibilização de métricas de recursos para o HPA |

> As portas indicadas correspondem às portas planejadas das aplicações. No Kubernetes, apenas o API Gateway será exposto externamente por padrão. Os demais componentes serão acessados pela rede interna do cluster, salvo quando houver configuração explícita de acesso externo.

## Fluxo de negócio e eventos

A comunicação entre os microsserviços ocorre de forma assíncrona por meio do Apache Kafka.

O fluxo inicia com a criação de um pedido, passa pela reserva de estoque e pelo processamento do pagamento, retornando ao Order Service para informar o resultado da operação.

```mermaid
sequenceDiagram
    participant C as Cliente
    participant G as API Gateway
    participant O as Order Service
    participant K as Apache Kafka
    participant I as Inventory Service
    participant P as Payment Service

    C->>G: Criar pedido
    G->>O: POST /api/orders
    O->>K: order.created
    O-->>G: Pedido recebido
    G-->>C: HTTP 202 Accepted

    K->>I: order.created
    I->>K: inventory.reserved

    K->>P: inventory.reserved
    P->>K: payment.completed

    K->>O: payment.completed
```

### Tópicos planejados

| Status | Tópico | Produtor | Consumidor | Finalidade |
| :----: | :----- | :------- | :--------- | :--------- |
| ⚪ | `order.created` | Order | Inventory | Solicitar a reserva de estoque |
| ⚪ | `inventory.reserved` | Inventory | Payment | Informar que o estoque foi reservado |
| ⚪ | `inventory.rejected` | Inventory | Order | Informar a indisponibilidade de estoque |
| ⚪ | `payment.completed` | Payment | Order | Informar a aprovação do pagamento |
| ⚪ | `payment.failed` | Payment | Order, Inventory | Informar a falha e iniciar a compensação |

Inicialmente, cada tópico possuirá três partições e fator de replicação igual a um, considerando a utilização de um único broker Kafka.

As mensagens poderão utilizar o identificador do pedido como chave, permitindo que eventos com a mesma chave sejam encaminhados à mesma partição de um tópico.

Cada microsserviço consumidor possuirá seu próprio grupo de consumidores, compartilhado entre suas respectivas réplicas.

| Microsserviço | Consumer Group |
| :------------ | :------------- |
| Order Service | `order-service-group` |
| Inventory Service | `inventory-service-group` |
| Payment Service | `payment-service-group` |

A configuração permite distribuir partições entre diferentes instâncias de um mesmo microsserviço, favorecendo o processamento paralelo de eventos.

## Stack tecnológica

### Backend

- **Java 25:** linguagem e plataforma de execução das aplicações.
- **Spring Boot:** base para desenvolvimento dos microsserviços.
- **Spring Web:** implementação das APIs REST.
- **Spring Cloud Gateway (Server WebFlux):** roteamento HTTP e centralização do acesso externo.
- **Spring for Apache Kafka:** produção e consumo de eventos.
- **Spring Boot Actuator:** verificações de saúde e exposição de métricas.
- **Jakarta Validation:** validação dos dados recebidos pelas aplicações.
- **Maven:** gerenciamento de dependências e compilação dos projetos.

### Infraestrutura

- **Docker:** construção e execução de imagens das aplicações.
- **Kubernetes:** orquestração de containers, descoberta de serviços, balanceamento de carga e gerenciamento de réplicas.
- **Minikube:** execução de um cluster Kubernetes em ambiente local.
- **Kubectl:** gerenciamento dos recursos do cluster Kubernetes.
- **Apache Kafka:** comunicação assíncrona entre microsserviços.
- **KRaft:** mecanismo nativo de coordenação e gerenciamento dos metadados do Kafka.
- **Metrics Server:** coleta e disponibilização de métricas de CPU e memória dos Pods e Nodes para a API de métricas de recursos.

### Observabilidade

- **Prometheus:** coleta e armazenamento de métricas das aplicações e da infraestrutura.
- **Grafana:** visualização de métricas por meio de dashboards.
- **Spring Boot Actuator:** disponibilização de informações sobre a saúde e o funcionamento das aplicações.
- **Micrometer Prometheus Registry:** integração das métricas das aplicações Spring Boot com o Prometheus.

Não serão utilizados Lombok, Spring Data JPA, bancos de dados, Eureka, Spring Cloud LoadBalancer ou ZooKeeper no escopo inicial.

A descoberta de serviços e o balanceamento de carga serão realizados pelos mecanismos nativos do Kubernetes. As operações de negócio serão simuladas.

## Estrutura prevista

```text
ecommerce/
├── api-gateway/
│   ├── src/
│   ├── k8s/
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   ├── Dockerfile
│   └── pom.xml
│
├── order-service/
│   ├── src/
│   ├── k8s/
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   ├── Dockerfile
│   └── pom.xml
│
├── inventory-service/
│   ├── src/
│   ├── k8s/
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   ├── Dockerfile
│   └── pom.xml
│
├── payment-service/
│   ├── src/
│   ├── k8s/
│   │   ├── deployment.yaml
│   │   └── service.yaml
│   ├── Dockerfile
│   └── pom.xml
│
├── infrastructure/
│   ├── kafka/
│   └── observability/
│
└── README.md
```

Cada microsserviço corresponde a um projeto Maven independente, permitindo sua compilação, implantação e escalabilidade individual.

Os projetos podem ser agrupados em um único workspace do IntelliJ IDEA, sem a necessidade de um arquivo `pom.xml` compartilhado.

| Arquivo ou diretório | Finalidade |
| :------------------- | :--------- |
| `src/` | Código-fonte e configurações da aplicação |
| `pom.xml` | Dependências e configurações de build |
| `Dockerfile` | Definição da imagem Docker da aplicação |
| `k8s/deployment.yaml` | Configuração dos Pods e quantidade de réplicas |
| `k8s/service.yaml` | Configuração de acesso e descoberta do serviço |
| `infrastructure/kafka/` | Configurações do Apache Kafka |
| `infrastructure/observability/` | Configurações de monitoramento e observabilidade |

## Como executar localmente

> Os procedimentos a seguir correspondem à configuração planejada do projeto e dependem da implementação dos Dockerfiles, manifests e endpoints.

### Pré-requisitos

- Java Development Kit (JDK) 25;
- Maven 3.9 ou superior;
- Docker Desktop;
- Minikube;
- Kubectl;
- IntelliJ IDEA (opcional).

### 1. Inicie o cluster

```powershell
minikube start --driver=docker
```

Cria e inicializa um cluster Kubernetes local utilizando o Docker como driver.

```powershell
kubectl get nodes
```

Lista os Nodes disponíveis no cluster e seus respectivos estados.

### 2. Construa e disponibilize as imagens

Na raiz do projeto, utilizando PowerShell:

```powershell
$services = @(
    'api-gateway',
    'order-service',
    'inventory-service',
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

O script percorre os quatro projetos, compila as aplicações, constrói suas respectivas imagens Docker e disponibiliza essas imagens no cluster Minikube.

| Comando | Finalidade |
| :------ | :--------- |
| `mvn clean package -DskipTests` | Compila e empacota a aplicação sem executar os testes automatizados |
| `docker build -t <imagem>:1.0 .` | Constrói uma imagem Docker utilizando o Dockerfile |
| `minikube image load <imagem>:1.0` | Disponibiliza a imagem Docker no cluster Minikube |

Os arquivos de Deployment deverão utilizar as mesmas tags das imagens construídas e uma política de pull compatível com imagens locais, como `IfNotPresent`.

### 3. Implante a infraestrutura e aplicações

Inicialmente, implante o Apache Kafka:

```powershell
kubectl apply -f infrastructure/kafka/
```

Cria ou atualiza os recursos do Kubernetes definidos nos arquivos presentes no diretório de configuração do Kafka.

Aguarde o broker ficar disponível e os tópicos serem provisionados antes de iniciar os microsserviços.

Em seguida, implante as aplicações:

```powershell
$services = @(
    'api-gateway',
    'order-service',
    'inventory-service',
    'payment-service'
)

foreach ($service in $services) {
    kubectl apply -f "$service/k8s/"
}
```

O comando `kubectl apply` cria ou atualiza os Deployments e Services de cada microsserviço, conforme as configurações presentes nos respectivos arquivos YAML.

Verifique os recursos criados:

```powershell
kubectl get deployments
kubectl get pods -o wide
kubectl get services
kubectl get endpointslices
```

| Comando | Finalidade |
| :------ | :--------- |
| `kubectl get deployments` | Lista os Deployments e o estado de suas réplicas |
| `kubectl get pods -o wide` | Lista os Pods, seus IPs internos e respectivos Nodes |
| `kubectl get services` | Lista os Services, seus tipos, endereços e portas |
| `kubectl get endpointslices` | Lista os EndpointSlices associados aos Services |

Para disponibilizar o Service do tipo LoadBalancer externamente no Minikube, execute em outro terminal:

```powershell
minikube tunnel
```

O comando estabelece o acesso aos Services do tipo LoadBalancer no ambiente local e deve permanecer em execução enquanto esse acesso for necessário.

Consulte o endereço atribuído ao API Gateway:

```powershell
kubectl get services
```

## Validação do balanceamento de carga

### Endpoints previstos

Cada aplicação disponibilizará um endpoint responsável por identificar a instância que processou determinada requisição.

| Método | Rota pelo Gateway | Finalidade |
| :----: | :---------------- | :--------- |
| GET | `/api/gateway/instance` | Identificar o Pod do API Gateway |
| GET | `/api/orders/instance` | Identificar o Pod do Order Service |
| GET | `/api/inventory/instance` | Identificar o Pod do Inventory Service |
| GET | `/api/payments/instance` | Identificar o Pod do Payment Service |
| POST | `/api/orders` | Iniciar o fluxo assíncrono de criação de pedidos |

Os endpoints de identificação poderão retornar o hostname do container, que, por padrão, corresponde ao nome do Pod no Kubernetes.

### Teste de distribuição

#### Balanceamento entre réplicas do API Gateway

```powershell
1..100 | ForEach-Object {
    curl.exe -fsS http://127.0.0.1:8765/api/gateway/instance
} | Group-Object | Select-Object Count, Name
```

Envia 100 requisições HTTP ao API Gateway, agrupa as respostas de acordo com a instância responsável pelo processamento e apresenta a quantidade de requisições atendidas por cada réplica.

Esse teste permite avaliar o primeiro nível de balanceamento de carga da arquitetura.

#### Balanceamento entre réplicas do Order Service

```powershell
1..100 | ForEach-Object {
    curl.exe -fsS http://127.0.0.1:8765/api/orders/instance
} | Group-Object | Select-Object Count, Name
```

Envia 100 requisições ao Order Service por meio do API Gateway, permitindo observar o segundo nível de balanceamento de carga da arquitetura.

#### Balanceamento entre réplicas do Inventory Service

```powershell
1..100 | ForEach-Object {
    curl.exe -fsS http://127.0.0.1:8765/api/inventory/instance
} | Group-Object | Select-Object Count, Name
```

#### Balanceamento entre réplicas do Payment Service

```powershell
1..100 | ForEach-Object {
    curl.exe -fsS http://127.0.0.1:8765/api/payments/instance
} | Group-Object | Select-Object Count, Name
```

| Instrução | Finalidade |
| :-------- | :--------- |
| `1..100` | Gera uma sequência de 100 números |
| `ForEach-Object` | Executa uma requisição para cada elemento da sequência |
| `curl.exe -fsS` | Executa a requisição HTTP, exibindo a resposta e eventuais erros |
| `Group-Object` | Agrupa as respostas iguais |
| `Select-Object Count, Name` | Exibe a quantidade de ocorrências e o identificador de cada instância |

> Caso o endereço externo do API Gateway seja diferente de `127.0.0.1`, substitua-o pelo endereço informado pelo Kubernetes. A distribuição das requisições não precisa ser uniforme, pois o balanceamento dos Services ocorre por conexão e pode ser influenciado pela reutilização de conexões HTTP.

### Escalabilidade e recuperação

O Kubernetes permite alterar a quantidade de réplicas de uma aplicação dinamicamente, além de recuperar Pods perdidos por meio de seus controladores.

#### Escalabilidade horizontal

```powershell
kubectl scale deployment order --replicas=5
```

Altera a quantidade desejada de réplicas do Deployment `order` para cinco.

O Kubernetes cria ou remove Pods conforme necessário para atingir a quantidade especificada. Os novos Pods, quando aptos a receber tráfego, passam a participar do balanceamento de carga sem que seja necessário alterar o endereço do Service ou as rotas do API Gateway.

```powershell
kubectl get pods -o wide
```

Lista os Pods existentes no namespace atual, apresentando informações como:

- Nome do Pod;
- Estado de execução;
- Quantidade de reinicializações;
- Tempo de existência;
- Endereço IP interno;
- Node responsável pela sua execução.

Esse comando permite verificar a criação das novas réplicas e sua distribuição entre os Nodes do cluster.

Para retornar à quantidade inicial de réplicas:

```powershell
kubectl scale deployment order --replicas=2
```

Esse comando reduz a quantidade desejada de réplicas para duas. O Kubernetes remove os Pods excedentes e atualiza os endpoints associados ao Service.

#### Recuperação automática (Self-healing)

```powershell
kubectl get pods -w
```

Monitora continuamente as alterações no estado dos Pods.

O parâmetro `-w` (watch) mantém o monitoramento ativo até que o comando seja interrompido com `Ctrl+C`.

Em outro terminal, execute:

```powershell
kubectl delete pod <nome-do-pod>
```

Remove manualmente um Pod para simular a perda de uma instância da aplicação.

O ReplicaSet, gerenciado pelo Deployment, identifica que a quantidade de réplicas está abaixo do valor desejado e providencia a criação de um novo Pod.

Durante esse processo, as demais réplicas aptas continuam disponíveis para receber novas conexões por meio do Service.

O monitoramento iniciado anteriormente permite acompanhar a remoção da instância e a criação de sua substituta.

#### Verificação dos endpoints

```powershell
kubectl get endpointslices -l kubernetes.io/service-name=order-service
```

Lista os EndpointSlices associados ao Service `order-service`, permitindo verificar os endpoints registrados para o microsserviço.

O parâmetro `-l` permite filtrar os recursos por meio de seus rótulos (labels).

Para consultar informações detalhadas:

```powershell
kubectl get endpointslices -l kubernetes.io/service-name=order-service -o yaml
```

Exibe as configurações dos EndpointSlices em formato YAML, incluindo:

- Endereços IP dos endpoints;
- Portas de comunicação;
- Referências aos Pods;
- Nodes associados;
- Condições de disponibilidade dos endpoints.

Essas informações permitem verificar como o Kubernetes atualiza os destinos associados ao Service após a criação ou remoção de réplicas.

#### Escalabilidade horizontal automática (HPA)

Inicialmente, habilite o Metrics Server no Minikube:

```powershell
minikube addons enable metrics-server
```

Disponibiliza as métricas de utilização de recursos necessárias para o funcionamento do Horizontal Pod Autoscaler.

Verifique as métricas dos Pods:

```powershell
kubectl top pods
```

Apresenta informações sobre o consumo de CPU e memória de cada Pod.

Configure o escalonamento automático:

```powershell
kubectl autoscale deployment order --cpu-percent=70 --min=2 --max=5
```

Cria um Horizontal Pod Autoscaler para o Deployment `order`, considerando os seguintes parâmetros:

| Parâmetro | Descrição |
| :-------- | :-------- |
| `--cpu-percent=70` | Meta média de utilização de CPU de 70% em relação aos recursos solicitados pelos Pods |
| `--min=2` | Quantidade mínima de réplicas |
| `--max=5` | Quantidade máxima de réplicas |

O HPA monitora as métricas disponibilizadas pelo Metrics Server e ajusta a quantidade desejada de réplicas conforme a necessidade da aplicação.

Para que o escalonamento baseado na utilização percentual de CPU funcione corretamente, o Deployment deverá possuir os recursos de CPU solicitados (`resources.requests.cpu`) devidamente configurados.

Consulte o estado do HPA:

```powershell
kubectl get hpa
```

Lista os recursos de escalonamento automático, suas métricas, limites e quantidade atual de réplicas.

```powershell
kubectl get hpa -w
```

Monitora continuamente as alterações realizadas pelo HPA.

Para remover o escalonamento automático:

```powershell
kubectl delete hpa order
```

Remove o Horizontal Pod Autoscaler, permitindo que a quantidade de réplicas volte a ser gerenciada manualmente. A remoção do HPA não altera automaticamente a quantidade atual de réplicas.

#### Resumo dos comandos

| Comando | Finalidade |
| :------ | :--------- |
| `kubectl scale deployment order --replicas=5` | Aumentar a quantidade desejada de réplicas |
| `kubectl scale deployment order --replicas=2` | Reduzir a quantidade desejada de réplicas |
| `kubectl get pods -o wide` | Verificar os Pods e sua distribuição entre Nodes |
| `kubectl get pods -w` | Monitorar alterações nos Pods em tempo real |
| `kubectl delete pod <nome-do-pod>` | Simular a perda de uma instância |
| `kubectl get endpointslices` | Consultar os endpoints associados aos Services |
| `minikube addons enable metrics-server` | Habilitar o Metrics Server |
| `kubectl top pods` | Consultar o consumo de CPU e memória dos Pods |
| `kubectl autoscale deployment order --cpu-percent=70 --min=2 --max=5` | Configurar o escalonamento automático |
| `kubectl get hpa` | Consultar o estado do HPA |
| `kubectl get hpa -w` | Monitorar o escalonamento automático |
| `kubectl delete hpa order` | Remover o escalonamento automático |

> Os nomes `order` e `order-service` devem corresponder aos nomes definidos nos respectivos arquivos `deployment.yaml` e `service.yaml`. Os parâmetros do comando `kubectl autoscale` devem ser compatíveis com a versão do Kubectl utilizada.