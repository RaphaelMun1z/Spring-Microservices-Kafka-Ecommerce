# Ecommerce — Microsserviços Spring Boot

Backend de comércio eletrônico em evolução incremental. O Gateway centraliza HTTP e documentação OpenAPI, enquanto Kafka conecta as etapas de negócio. O frontend Angular pertence a outro repositório. Este projeto oferece os contratos de negócio e autenticação para integração externa. O planejamento, o roadmap, as evidências detalhadas e o questionário comercial são documentos locais mantidos fora do Git.

![Arquitetura do Ecommerce](docs/images/arquitetura-ecommerce.svg)

| Aplicação | Responsabilidade | Porta |
|---|---|---:|
| API Gateway | Entrada HTTP e roteamento | 8765 |
| BFF | Sessão web e cliente OAuth2 confidencial | 8500 |
| Order Service | Pedidos | 8300 |
| Inventory Service | Estoque e reservas | 8200 |
| Payment Service | Checkout Transparente Mercado Pago e estado de pagamentos | 8400 |
| Customer Service | Perfis comerciais e endereços | 8100 |
| Product Service | Catálogo, categorias, preços e ativação | 8150 |

## Prioridade atual

O marco atual é a evolução comercial após as respostas do questionário de 23/12, considerando o MEI como regime fiscal inicial. A loja atenderá produtos físicos no Brasil. O catálogo oferece categorias hierárquicas e múltiplas, famílias e SKUs independentes com atributos, imagens, peso, dimensões e dados fiscais preparatórios. O Inventory diferencia locais internos ao estabelecimento e condições de estoque, com alocação transacional por SKU/local. Customer permite três endereços ativos brasileiros por cliente, com padrões de entrega/cobrança. Order preserva os snapshots de preço, variante e dados físicos/fiscais. Promoções, frete Correios, devoluções, emissão fiscal e as demais integrações estão nos próximos incrementos da documentação local. Mercado Pago foi implementado como provedor oficial, usando Checkout Transparente com Orders API, e a Saga mantém o pagamento PENDING até a confirmação financeira confiável.

O incremento comercial passou em 42 testes Java dos quatro módulos alterados, incluindo PostgreSQL, e no checkout autenticado real com Ory/BFF. Foram conferidas 25 migrations Flyway nos cinco bancos locais. As imagens do incremento são Product 0.3, Customer 0.3, Order 1.10 e Gateway 1.9, com scans sem achados HIGH/CRITICAL e modelos Compose/Kustomize válidos para essas tags.

O incremento de SKUs e estoque por local passou em 73 testes Java dos módulos afetados, na recuperação Outbox/Kafka, no checkout protegido e na regressão legada com reinícios. A auditoria local confirmou 28 migrations Flyway, snapshots de NCM e ausência de divergência entre estoque agregado e locais ou entre reservas e alocações. As novas versões são Product 0.4, Order 1.11, Inventory 1.7, Gateway 1.10 e BFF 0.6. Os modelos Compose/Kustomize foram validados e os cinco scans retornaram zero achados HIGH/CRITICAL.

O Payment Service oferece Pix, cartão tokenizado e parcelas, Webhook assinado, reconciliação de resultados pendentes e estorno integral. O fluxo entrega a confirmação de pagamento ao Order e confirma a reserva no Inventory pelo Kafka. O modo padrão é desabilitado. A configuração das credenciais e a homologação financeira foram adiadas pelo responsável pelo projeto. Consulte [Mercado Pago — pagamentos](docs/PAGAMENTOS_MERCADO_PAGO.md).

Na retomada de 22–23/12, o Maven 3.9.12 com Java 25.0.2 executou `verify` com sucesso nos sete módulos. Os 86 testes Java foram aprovados, incluindo 25 testes PostgreSQL e o teste de recuperação da Outbox com Kafka real. Tomcat foi atualizado para 11.0.30 nos seis módulos MVC para corrigir a vulnerabilidade identificada no scan, com regressão aprovada e zero achados HIGH/CRITICAL nas sete imagens atuais. Os três perfis Kustomize renderizaram e passaram em validação de schema estrita, incluindo a correção do overlay de observabilidade. O Promtool aprovou as regras de alerta. Os três modelos Compose, nove testes Python, o parser dos scripts PowerShell, o k6 inspect e a sintaxe do workflow CI também possuem evidências positivas.

O aceite Ory/BFF completo de 22–23/12 passou com OIDC, PKCE, checkout autenticado, autorização de cliente adicional, renovação, revogação, recuperação de senha, MFA, CSRF, expiração e logout. Após a atualização do Tomcat, checkout protegido, persistência, reentrega Kafka, DLT e recuperação após reinícios passaram novamente. As 23 migrations Flyway dos bancos de negócio foram conferidas em execução. Prometheus, Grafana e Tempo passaram no smoke protegido, incluindo coleta dos sete serviços, oito painéis, alertas, trace distribuído e logs correlacionados. A validação dinâmica do Minikube `ecommerce-local`, HPA, rollback, centralização de logs e CI remoto seguem no marco operacional.

Consulte o [guia de operação local e aceite](ecommerce/OPERACAO_LOCAL.md) para as evidências, checklist e comando de retomada `run-identity-acceptance.ps1 -PendingOnly`. O [Roadmap](docs/ROADMAP.md) registra o progresso e as pendências reais.

## Desenvolvimento

Java 25, Maven, Docker Compose, Spring Boot, Spring Cloud Gateway, Apache Kafka (KRaft) e PostgreSQL. Antes de executar o Maven, confirme com `mvn -version` que o `JAVA_HOME` aponta para um JDK 25 instalado. Inicie somente a infraestrutura com Compose e execute os projetos backend pelo IntelliJ com os perfis dev,local (padrão). Alternativamente, use o perfil Compose apps para executar o backend de negócio. Prometheus, Grafana e Tempo são opcionais e ficam desligados por padrão. As evidências da evolução atual estão no Roadmap local.

1. Em `ecommerce/`, execute `./scripts/start-dev.ps1` para preparar PostgreSQL e Kafka. Em ambiente novo comprovado pelo Docker, o script cria `.env` com credenciais locais distintas. Se encontrar banco existente sem `.env`, solicita a recuperação das credenciais.
2. Os jobs postgres-init e kafka-init provisionam os recursos ausentes e verificam o bootstrap. O volume existente é reutilizado.
3. Inicie cada aplicação pelo IntelliJ em Java 25, configurando DB_PASSWORD para cada serviço de negócio (incluindo CUSTOMER_DB_PASSWORD para Customer e PRODUCT_DB_PASSWORD para Product), ou execute `./scripts/start-dev.ps1 -Apps` para o backend em containers. O script constrói imagens de aplicação ausentes, uma por vez. Para código alterado, solicite um build seletivo com `-BuildServices order-service`.
4. Acesse http://localhost:8765/swagger-ui.html. Use as APIs de catálogo e ajuste de estoque ou `./scripts/seed-dev-catalog.ps1` para cadastrar produtos, categorias e saldos locais. O fluxo Kafka registra a reserva e o pagamento pendente; o cancelamento passa pela compensação.

Para inicializar também Kratos, Hydra e Mailpit, use `./scripts/start-dev.ps1 -Apps -Identity` em `ecommerce/`. Em um ambiente novo, essa opção prepara todas as credenciais locais na primeira execução. Com o ambiente de desenvolvimento em execução, o smoke integrado pode ser executado com `./tests/scripts/phase1-smoke.ps1 -ReplayKafka -RestartKafka -RestartPostgres -RestartApps`. Ele usa fixtures exclusivas e reinicia os serviços do Ecommerce para verificar recuperação e durabilidade. Os resultados do último teste estão no [Roadmap](docs/ROADMAP.md#retomada-com-docker-desktop-acessível--18122026).

Para validar a sessão e as APIs autenticadas, execute `./scripts/start-dev.ps1 -Bff`. O script ativa Ory, registra o cliente confidencial local e inicia Gateway e serviços com o perfil protegido. O teste `python tests/scripts/bff-smoke.py --refresh` usa Python 3 e agrupa login OIDC, checkout autenticado, isolamento entre dois clientes, permissões, cancelamento, renovação após expiração e logout. Execute também `python tests/scripts/identity-smoke.py` para recuperação e MFA real do Kratos. Ambos exigem o Ory local disponível. Configure `EXTERNAL_UI_ORIGIN` em `.env` quando a futura origem web estiver definida. O smoke de infraestrutura acima exige o perfil local. O Customer Service permanece protegido mesmo no perfil local; para testar perfis e endereços use o BFF. Os bancos customer_db e product_db são provisionados pelo bootstrap, preservando as credenciais existentes. O Product inicia com catálogo vazio. Depois que o Gateway local estiver pronto, execute `./scripts/seed-dev-catalog.ps1` em ecommerce/ para cadastrar uma categoria, produtos e estoque de desenvolvimento. O smoke autenticado cadastra suas próprias fixtures. A atualização de esquema ocorre por novas migrations Flyway descritas em [MARCOS_NEGOCIO.md](docs/MARCOS_NEGOCIO.md).

Para encerrar o ambiente preservando os volumes, execute em `ecommerce/`:

```powershell
docker compose -f compose.yaml -f compose.identity.yaml --profile apps --profile identity --profile bff stop
```

Observabilidade opcional: `./scripts/start-observability.ps1 -Protected` configura a coleta autenticada. Os serviços expõem métricas HTTP/Kafka, outbox e estados de negócio; o exportador OTLP é habilitado por configuração. O guia de operação descreve o aceite, a validação de alertas e o encerramento temporário da stack preservando os volumes.

Kubernetes permanece disponível para validação e implantação. O Gateway usa DNS HTTP e os Services ClusterIP fazem a distribuição de conexões. O perfil local utiliza uma réplica por aplicação, sem HPA.

### Documentação local

Os arquivos a seguir estão disponíveis no ambiente de desenvolvimento que mantém a documentação privada.

- [Questionário comercial respondido](docs/README_DECISOES_COMERCIAIS.md)
- [Decisões comerciais consolidadas e marcos](docs/MARCOS_NEGOCIO.md)
- [Arquitetura e execução](docs/ARQUITETURA_E_EXECUCAO.md)
- [Operação local e aceite](ecommerce/OPERACAO_LOCAL.md)
- [Roadmap](docs/ROADMAP.md)
- [Planejamento original e reconciliação](docs/PLANEJAMENTO_ORIGINAL.md)
- [Auditoria inicial](docs/AUDITORIA_FASE_0.md)
- [Saga e outbox](docs/FASE_2_SAGA.md)
- [Mercado Pago — Checkout Transparente com Orders API](docs/PAGAMENTOS_MERCADO_PAGO.md)
- [Identidade e controles de acesso](docs/FASE_3_IDENTIDADE.md)
- [Contratos HTTP e autenticação do consumidor externo](docs/CONTRATOS_INTEGRACAO.md)
