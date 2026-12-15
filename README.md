# Ecommerce — Microsserviços com Spring Boot e Kubernetes

Sistema de comércio eletrônico baseado em uma arquitetura distribuída de microsserviços, com foco em escalabilidade horizontal, balanceamento de carga, tolerância a falhas e comunicação assíncrona orientada a eventos.

O projeto simula o fluxo de criação de pedidos, reserva de estoque e processamento de pagamentos, utilizando aplicações independentes e stateless, orquestradas pelo Kubernetes.

## Arquitetura

<p align="center">
  <img src="./docs/images/arquitetura-ecommerce.svg" alt="Arquitetura do Ecommerce" width="100%">
</p>

O API Gateway centraliza o acesso HTTP, utilizando Spring Cloud Kubernetes para descoberta dinâmica de instâncias e Spring Cloud LoadBalancer para distribuição de requisições por Round Robin.

O Kubernetes gerencia a execução dos containers, o escalonamento automático e a recuperação de instâncias, enquanto o Apache Kafka promove a comunicação assíncrona e o desacoplamento entre os microsserviços.

| Aplicação | Responsabilidade | Porta |
|---|---|---:|
| API Gateway | Roteamento, descoberta e balanceamento de carga | 8765 |
| Order Service | Gerenciamento de pedidos | 8300 |
| Inventory Service | Validação e reserva de estoque | 8200 |
| Payment Service | Processamento de pagamentos | 8400 |

A observabilidade é realizada com Spring Boot Actuator, Micrometer, Prometheus e Grafana, permitindo o acompanhamento das métricas e do comportamento das aplicações.

## Tecnologias

- Java 25
- Spring Boot
- Spring Cloud Gateway
- Spring Cloud Kubernetes
- Spring Cloud LoadBalancer
- Apache Kafka (KRaft)
- Docker
- Kubernetes (Minikube)
- Spring Boot Actuator
- Micrometer
- Prometheus
- Grafana

## Documentação

A documentação detalhada sobre arquitetura, infraestrutura, configurações, execução e testes está disponível no diretório [`docs/`](./docs/).