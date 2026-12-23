# Ecommerce — Microsserviços Spring Boot

Backend de comércio eletrônico em evolução incremental. O Gateway centraliza HTTP e documentação OpenAPI, enquanto Kafka conecta as etapas de negócio. O frontend Angular pertence a outro repositório. Este projeto oferece os contratos de negócio e autenticação para integração externa. Consulte o roadmap para saber o que está implementado e validado.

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

O marco atual é a finalização operacional do backend. Mercado Pago foi implementado como provedor oficial de pagamentos, usando Checkout Transparente com Orders API. Product e Customer possuem bancos próprios, Order fornece cotações e snapshots e a Saga mantém o pagamento PENDING até a confirmação financeira confiável.

O Payment Service oferece Pix, cartão tokenizado e parcelas, Webhook assinado, reconciliação de resultados pendentes e estorno integral. O fluxo entrega a confirmação de pagamento ao Order e confirma a reserva no Inventory pelo Kafka. O modo padrão é desabilitado. A configuração das credenciais e a homologação financeira foram adiadas pelo responsável pelo projeto. Consulte [Mercado Pago — pagamentos](docs/PAGAMENTOS_MERCADO_PAGO.md).

Na finalização de 21/12, a compilação direta de todos os fontes e testes dos sete módulos com Java 25.0.2 e a execução pelo JUnit Launcher validaram 60 testes, com zero falhas e 26 testes condicionais pendentes (PostgreSQL/Kafka). O `mvn verify` com testes habilitados foi tentado nos sete módulos, mas falhou por restrição de acesso do JDK ao ZipFS e às classes compiladas. Os três modelos Compose, a estrutura dos manifests, oito testes Python, o parser dos scripts PowerShell, o k6 inspect e a sintaxe do workflow CI passaram.

O aceite HTTP de 19/12 comprovou OIDC com PKCE, consentimento, revogação Kratos, recuperação, MFA, CSRF e logout. A atualização do aceite com checkout, cliente adicional, renovação e expiração ainda depende de acesso ao Docker Engine. O acesso ao kubeconfig e aos pipes Docker permanece bloqueado. Minikube `ecommerce-local`, HPA, rollback, dados reais do Prometheus/Grafana/Tempo, scans de imagens atuais e CI remoto seguem pendentes.

Consulte o [guia de operação local e aceite](ecommerce/OPERACAO_LOCAL.md) para as evidências, checklist e comando de retomada `run-identity-acceptance.ps1 -PendingOnly`. O [Roadmap](docs/ROADMAP.md) registra o progresso e as pendências reais.

## Desenvolvimento

Java 25, Maven, Docker Compose, Spring Boot, Spring Cloud Gateway, Apache Kafka (KRaft) e PostgreSQL. Inicie somente a infraestrutura com Compose e execute os projetos backend pelo IntelliJ com os perfis dev,local (padrão). Alternativamente, use o perfil Compose apps para executar o backend de negócio. Prometheus, Grafana e Tempo são opcionais e ficam desligados por padrão. As versões anteriores do ambiente Compose, do overlay Ory e da persistência/Saga foram validadas. As evidências da evolução atual estão no Roadmap.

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

- [Arquitetura e execução](docs/ARQUITETURA_E_EXECUCAO.md)
- [Operação local e aceite](ecommerce/OPERACAO_LOCAL.md)
- [Roadmap](docs/ROADMAP.md)
- [Planejamento original e reconciliação](docs/PLANEJAMENTO_ORIGINAL.md)
- [Auditoria inicial](docs/AUDITORIA_FASE_0.md)
- [Saga e outbox](docs/FASE_2_SAGA.md)
- [Mercado Pago — Checkout Transparente com Orders API](docs/PAGAMENTOS_MERCADO_PAGO.md)
- [Identidade e controles de acesso](docs/FASE_3_IDENTIDADE.md)
- [Contratos HTTP e autenticação do consumidor externo](docs/CONTRATOS_INTEGRACAO.md)
