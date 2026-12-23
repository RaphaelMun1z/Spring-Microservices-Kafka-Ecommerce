# Operação e aceite do backend Ecommerce

O Compose continua sendo o ambiente de desenvolvimento. Minikube serve à validação de implantação em um Node, com uma réplica por aplicação. Os procedimentos pressupõem infraestrutura local exclusiva do Ecommerce. O cliente web externo permanece independente.

## Finalização operacional em 21/12/2026

Mercado Pago está implementado e sua homologação financeira foi adiada. Os testes independentes de pagamento usam o modo `disabled` e fixtures. A regressão aproveitou os cenários reais anteriores que já haviam sido comprovados.

| Verificação | Resultado desta sessão |
|---|---|
| JDK e Maven | JDK 25.0.2 selecionado no `JAVA_HOME` da sessão e confirmado pelo Maven 3.9.12. Sete `verify` com testes habilitados falharam. O primeiro bloqueio ocorreu na resolução de dependências pelo cache padrão. A execução com o cache local e javac externo chegou a `testCompile`, mas falhou com acesso negado ao ZipFS e classes inacessíveis. |
| Testes Java | 60 aprovados, zero falhas, 26 condicionais pendentes dos 86 descobertos pelo JUnit Launcher, com compilação direta de todos os 147 fontes e 29 arquivos de teste. Os sete módulos retornaram zero. 25 testes dependem de PostgreSQL e um de PostgreSQL/Kafka para recuperação entre ACK e commit. Consulte a tabela por módulo no [Roadmap](../docs/ROADMAP.md). |
| Compose e integração | Três modelos válidos pelo Compose 5.1.0. Docker Engine 29.2.1, named pipes padrão/Linux e status Docker Desktop inacessíveis. Portas locais de PostgreSQL, Kafka, Ory e Gateway indisponíveis. A tentativa `-PendingOnly` com Mercado Pago desabilitado retornou 1 no preflight do Docker (`tests/results/ory-bff-integrated-20261221-035509-0602b7b2.log`). Aceites integrados atualizados dependem do restabelecimento do acesso. |
| Kubernetes | Perfil existente `ecommerce-local` com status desconhecido, kubeconfig inacessível e três renderizações Kustomize bloqueadas por `evalsymlink`. Auditoria estática de 88 YAML/97 documentos e 21/27/39 recursos conferiu uma réplica, três probes, ConfigMaps referenciados, Secrets esperados e HPAs opcionais. A seleção do contexto local foi aprovada com fixtures. Aplicação, Pod, HPA, rollback e parada do perfil aguardam acesso. |
| Observabilidade | Oito fixtures Python passaram. Sete targets protegidos, oito painéis e três alertas conferidos. As consultas reais ao Prometheus/Grafana/Tempo, correlação de logs atuais e Promtool exigem a infraestrutura em execução. |
| CI/CD | Quatro jobs, 19 blocos Bash e 11 scripts PowerShell aprovados na análise de sintaxe. Imagens declaradas coerentes. Build e scan das imagens atuais e workflow remoto ainda pendentes. |
| Organização | `.gitignore` ampliado, `.env.example` mantido e referências a credenciais revisadas. Branch `chore/finalizacao-operacional` criada. A escrita em `.git/index.lock` foi negada, impedindo retirar nove arquivos IntelliJ do índice e preparar o commit. A tentativa de remoção de caches Python foi bloqueada pela política de execução. |

Os arquivos `tests/results/finalizacao-verify-*.log`, `finalizacao-verify-cache-*.log`, `finalizacao-junit-*.log`, `finalizacao-models.log` e `finalizacao-yaml-index.json` registram as verificações. Os dados anteriores, caches, configurações locais e volumes foram preservados. Os JARs usados pela compilação e pelo JUnit direto vieram do cache local já disponível e o runner da sessão fica em `tests/results/finalizacao-junit-runner.py`. O resultado de `verify` convencional permanece pendente.

### Limpeza local posterior

Foram removidos os arquivos regeneráveis das duas pastas `.idea`, preservando os dois `workspace.xml` com configurações de execução. A limpeza retirou os builds temporários, classes e JARs gerados, caches Python, logs intermediários de build e auxiliares obsoletos. A cópia `tests/results/operational-maven-cache` foi removida após conferir os 8.273 artefatos correspondentes em `.m2/repository`. Os relatórios Surefire, logs de validações, `target/classpath.txt`, dependências `tests/results/validation-jars`, runner atual e evidências históricas permanecem disponíveis. Os JARs de aplicação podem ser reconstruídos pelo Maven ou pelos Dockerfiles. `.env`, `.env.example`, `AGENTS.md` e `.codex/config.toml` foram preservados. A exclusão física das nove configurações IntelliJ rastreadas ficou registrada no working tree, pois a criação de `.git/index.lock` continuou bloqueada. Nenhum commit foi realizado.

### Preparação do commit local

O arquivo local ignorado `tests/results/finalizacao-commit-paths.txt` lista os 308 caminhos revisados da evolução do backend, infraestrutura, testes e documentação. Os 65 resultados históricos já rastreados foram preservados. Quando o Git permitir escrita no índice, confira a lista e o estado da branch a partir da raiz do repositório. Os comandos abaixo registram a retirada das configurações IntelliJ descartáveis do índice, preservam os `workspace.xml` locais, atualizam o registro anterior de `ecommerce/AGENTS.md` que já estava removido do diretório e adicionam os caminhos pertinentes de forma seletiva.

```powershell
git branch --show-current
git status --short --branch
git rm -r --cached -- ecommerce/.idea
git add -u -- ecommerce/AGENTS.md
git add -A --pathspec-from-file=ecommerce/tests/results/finalizacao-commit-paths.txt
git diff --cached --check
git diff --cached --name-status
git diff --cached --stat
git commit -m "chore: consolida validação operacional e organização do projeto"
```

Confirme a branch `chore/finalizacao-operacional` antes do commit e revise o diff e o índice para assegurar que a lista continua correspondendo aos arquivos da entrega. O commit foi solicitado somente para o repositório local.

Para repetir a regressão Maven em um terminal com acesso normal ao JDK e ao repositório de dependências, execute em `ecommerce/`:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25.0.2'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
mvn -version
foreach ($module in @('api-gateway','bff','customer-service','product-service','order-service','inventory-service','payment-service')) {
    mvn -B -f "$module/pom.xml" verify
    if ($LASTEXITCODE -ne 0) { throw "Falha Maven em $module" }
}
```

Antes do `verify` integrado de cada serviço, disponibilize um banco PostgreSQL de fixture exclusivo, configure `TEST_DATABASE_URL`, `TEST_DATABASE_USERNAME`, `TEST_DATABASE_PASSWORD` e `RUN_POSTGRES_TESTS=true`. Order, Inventory, Payment, Customer e Product aplicam suas migrations nesses bancos isolados. Execute `OutboxAckRecoveryTests` separadamente, com `RUN_OUTBOX_ACK_TEST=true` e Kafka local disponível. O procedimento de recuperação de fixtures e a proteção dos bancos existentes constam no [guia de arquitetura](../docs/ARQUITETURA_E_EXECUCAO.md).

## Evidências anteriores em 21/12/2026

O marco operacional está parcialmente validado. A revisão reaproveitou as aprovações funcionais registradas em 19/12, sem repetir os smokes de identidade e negócio já aprovados.

| Marco | Resultado e evidência |
|---|---|
| Ory/BFF | `manual-start-http-20261219-142639.log` contém três execuções com `EXIT 0` (PKCE/consentimento, revogação Kratos, recuperação, TOTP/AAL2, logout e CSRF). A execução anterior `ory-bff-integrated-20261219-143728-d47b59a8.log` parou na migration Hydra. A tentativa atual `ory-bff-integrated-20261221-015229-b0827179.log` usou `-PendingOnly` e retornou `RESULT=FAIL (setup-or-execution)` já no preflight Docker, sem alterar a configuração. Checkout atualizado com cliente adicional, autorização administrativa, compensação, renovação e expiração seguem pendentes com Ory real. |
| Kubernetes | `operational-resume-models.log` confirma 88 arquivos YAML/97 documentos, estrutura de 21 recursos base, 27 protegidos e 39 com observabilidade. Quatro HPAs opcionais conferidos. `k6 inspect` retornou 0 em `operational-resume-k6.log`. `kubectl kustomize` retorna 1 por `evalsymlink: Acesso negado` nos três perfis, conforme `operational-resume-infrastructure.log`. API/kubeconfig inacessíveis. |
| Observabilidade | Sete targets protegidos, oito painéis, três alertas, instrumentação W3C e histórico de logs JSON correlacionados. Oito testes Python aprovaram as fixtures de identidade e observabilidade (`operational-resume-fixtures.log`). Coleta Prometheus, consultas reais do Grafana, Tempo e Promtool exigem o Engine acessível. |
| Build e CI | Sete `mvn validate` aprovados anteriormente. Nesta retomada, sete `clean verify` foram bloqueados ao limpar `target`. Uma nova cópia do cache e compilação Maven em processo falharam no ZipFS. Com `javac` externo e testes Java desabilitados, sete `package` em cópias novas dos fontes retornaram `BUILD SUCCESS`. Auditoria dos JARs confirmou fontes idênticos, 139 fontes Java, 177 classes major 69, recursos e migrations, manifest executável Spring Boot, CRC e SHA-256. Evidências `operational-resume-maven-verify.log`, `operational-resume-isolated-build.log`, `operational-resume-forked-build.log`, `operational-resume-package.log` e `operational-resume-jar-audit.log`. O erro de fechamento do ZipFS permanece registrado; `verify` com testes Java e execução remota permanecem pendentes. |
| Persistência e contratos | Cinco bancos e 21 migrations confirmados no histórico JDBC, seis tópicos Saga/DLT com líderes e ISR disponíveis no histórico Kafka, e contrato `SagaMessage` equivalente nos três serviços confirmado novamente em `operational-20261221-class-contract-audit.log`. |
| Segurança e configuração | Os três modelos Compose local, identidade e observabilidade protegida passaram `config --quiet`. Revisão heurística de 349 arquivos sem candidatos nos padrões examinados de chaves privadas e tokens, arquivos locais de credenciais ignorados pelo Git. `operational-20261221-audit.log`. Scan das imagens atuais e TLS continuam pendentes. |

Os resultados desta sessão estão em `tests/results/operational-resume-*.log`. O build de recuperação usou Maven 3.9.12, JDK 25.0.2, dependências em cache local copiado para o projeto e a seguinte forma de empacotamento offline em fontes isolados: `mvn -B -o -Dmaven.repo.local=<cache-local> -Dmaven.compiler.fork=true -Dmaven.compiler.executable=<javac-do-jdk-25> -Dmaven.test.skip=true package`. Os sete JARs verificados foram copiados para os respectivos `target/<módulo>-0.0.1-SNAPSHOT.jar`, com SHA-256 idêntico ao artefato auditado. Em um ambiente com permissões normais, o comando de aceite é `mvn -B verify` nos sete módulos. As cópias temporárias ignoradas pelo Git em `tests/results/operational-maven-cache` e `test-results/` da raiz foram preservadas porque a política de execução bloqueou sua remoção.

Na execução anterior de 21/12, `docker desktop start --timeout 20` terminou com código 1 e as portas locais recusaram conexão. Nesta retomada, o Docker CLI 29.2.1 e Compose 5.1.0 responderam, mas o acesso aos pipes padrão e Linux foi negado. Minikube 1.39.0 retornou estado desconhecido por essa mesma restrição e o kubectl 1.34.1 retornou acesso negado ao kubeconfig. A execução dinâmica do Kubernetes e da observabilidade ficou bloqueada. Nenhum recurso de cluster, banco, volume ou projeto Docker foi excluído ou alterado nesta validação.

O smoke Kubernetes passou pelo parser PowerShell e por fixtures de chaves presentes/ausentes de Secrets e ConfigMaps (`operational-20261221-kubernetes-fixtures.log`). O script de observabilidade aceita o executável `docker` também em PowerShell no Linux. O patch `tests/results/operational-20261221-root-updates.patch` foi conferido e aplicado na raiz preservando as alterações locais. O workflow passa a validar o overlay de observabilidade, Promtool, fixtures Python, aceite OIDC ampliado e smoke da stack protegida. O YAML efetivo e todos os blocos Bash do workflow passaram nas verificações locais (`operational-resume-models.log` e `operational-resume-ci.log`), assim como os parsers dos scripts PowerShell. A versão do servidor Kubernetes permanece desconhecida e precisa ser confirmada para a validação de schema da entrega, atualmente parametrizada em 1.37.0 no CI.

### Recursos declarados para um Node

| Perfil | Workloads permanentes | Requests CPU / RAM | Limites CPU / RAM |
|---|---:|---:|---:|
| Base | 8 | 950m / 2560 MiB | 4500m / 5120 MiB |
| Protegido | 9 | 1050m / 2816 MiB | 5000m / 5632 MiB |
| Local com observabilidade | 11 | 1250m / 3200 MiB | 6500m / 7168 MiB |

Os valores são somas dos containers declarados, excluindo Jobs, initContainers, Ory externo e os componentes do sistema Kubernetes. São parâmetros de agendamento e limites, e o consumo observado permanece pendente. Valide primeiro a base, depois o perfil protegido e a observabilidade, com medição de memória e CPU antes de habilitar HPA.

## Estado verificado em 19/12/2026

| Marco | Evidência | Estado |
|---|---|---|
| Identidade | `tests/results/manual-start-http-20261219-142639.log` | Login OIDC, PKCE, consentimento, CSRF, recuperação, MFA e logout comprovados. |
| Aceite integrado atualizado | `tests/results/ory-bff-integrated-20261219-143728-d47b59a8.log` | Docker e Python retornaram 0. Seis imagens construídas. Bootstrap interrompido na migration Hydra, restauração com código 1, nenhum resultado final. Checkout integrado, renovação, expiração e cliente OAuth adicional ainda pendentes. |
| PostgreSQL | `tests/results/operational-database-audit.log` | Cinco bancos com proprietários corretos, 21 migrations bem-sucedidas e roles isoladas. Outboxes sem pendências na consulta. |
| Kubernetes | `tests/results/operational-structure-audit.log` | Estrutura de 21 recursos base, 27 protegidos e 39 no perfil local com observabilidade conferida. Renderização Kustomize e execução dinâmica bloqueadas pelo acesso ao ambiente. |
| Observabilidade | `tests/results/operational-structure-audit.log`, `operational-historical-log-review.log` | Sete targets protegidos, oito painéis e três regras declarados. Logs JSON históricos e traceId compartilhado conferidos. Servidores de coleta indisponíveis nesta sessão. |
| CI e segurança | `tests/results/operational-maven-models.log`, `operational-secret-audit.log`, `operational-security-http.log` | Sete modelos Maven aprovados. Tags coerentes. Métricas anônimas recusadas pelo Gateway e BFF. Scans antigos das imagens não comprovam a segurança das tags atuais. |

O acesso aos named pipes do Docker e ao kubeconfig permanece negado nesta sessão. As verificações declarativas são independentes dos testes reais de Pod, HPA, Ory em Kubernetes, Prometheus, Grafana e Tempo.

## Aceite de identidade pendente

No PowerShell do Windows com Docker Desktop acessível, confirme que a execução anterior já terminou e execute em `ecommerce/`:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tests\scripts\run-identity-acceptance.ps1 -PendingOnly
```

O bootstrap verifica a saúde de PostgreSQL/Kafka e o estado dos cinco jobs de inicialização com prazo limitado. O modo `-PendingOnly` reutiliza imagens existentes, executa checkout com cliente OAuth adicional, renovação e expiração de sessão e registra `RESULT=PASS (pending-only)` após a restauração. Utilize esse modo quando as imagens correspondem ao código validado e as evidências de revogação, recuperação e MFA já estão aprovadas. Se houver mudanças relevantes na implementação ou nas imagens, execute sem `-PendingOnly` para reconstruir os módulos e retestar todos os cenários. Consulte o arquivo gerado em `tests/results/ory-bff-integrated-*.log`. Os testes preservam os volumes e criam fixtures exclusivas.

## Kubernetes local

Use o perfil Minikube existente `ecommerce-local`, exclusivo do Ecommerce. Confirme o acesso ao Docker, o perfil e o contexto antes de aplicar recursos. As portas do Compose podem continuar ocupadas durante as verificações declarativas. Para o aceite em execução, confira as portas e pare somente os serviços Compose do Ecommerce que precisem ceder recursos, registrando seu estado anterior. O port-forward do Gateway durante o smoke usa `127.0.0.1:18765`.

```powershell
minikube profile list
minikube status -p ecommerce-local
minikube start -p ecommerce-local --nodes=1
kubectl config current-context
kubectl --context ecommerce-local get nodes
kubectl --context ecommerce-local get storageclass
kubectl --context ecommerce-local -n default get deployments,statefulsets,services,hpa,pvc
kubectl kustomize .
kubectl kustomize overlays/protected
kubectl kustomize overlays/local-observability
```

Prossiga quando o perfil listado corresponder ao Ecommerce, `kubectl config current-context` retornar `ecommerce-local` e houver um único Node Ready. Habilite `minikube addons enable csi-hostpath-driver -p ecommerce-local` se necessário aos PVCs que já usam essa classe. Preserve o perfil e os volumes existentes.

O guia principal `../docs/ARQUITETURA_E_EXECUCAO.md` descreve a criação de Secrets de banco a partir de arquivos locais ignorados pelo Git. Para os cinco bancos de negócio, mantenha as senhas correspondentes ao `postgres-bootstrap` e aos cinco Secrets individuais. Carregue imagens locais de tags atuais no Minikube com `minikube image load -p ecommerce-local <imagem:tag>`. Aplique o Kustomize raiz e aguarde o Job de bootstrap e as aplicações. O dry-run de servidor exige o contexto local confirmado.

```powershell
kubectl --context ecommerce-local -n default apply --dry-run=server -k .
kubectl --context ecommerce-local -n default apply -k .
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tests\scripts\kubernetes-smoke.ps1 -Context ecommerce-local
```

O smoke verifica um Node, uma réplica por aplicação, probes de Deployments e StatefulSets, Services, EndpointSlices, PVCs, ConfigMaps montados, chaves obrigatórias de Secrets preenchidas sem exibir seus valores, cinco bancos, tópicos Saga/DLT, rotas via port-forward exclusivo e a substituição de um Pod do Product. Os endpoints de readiness/liveness do Gateway são consultados antes e após a recuperação. A opção `-Protected` valida os recursos adicionais de BFF e as chaves dos ConfigMaps de identidade. Após aplicar o overlay local de observabilidade, execute o smoke com `-Observability` para verificar também Prometheus, Grafana, Tempo e os três PVCs da stack.

O overlay protegido `overlays/protected` exige Ory acessível a partir do cluster. Configure issuer e JWKS, audience, URLs públicas e administrativas de Hydra/Kratos, cliente confidencial, Secret BFF e ingresso HTTPS. A prova de comunicação autenticada precisa utilizar esses endpoints reais. O smoke de infraestrutura protegido cobre apenas a prontidão, a topologia e as rotas públicas/401; a autenticação Ory pelo ingresso permanece um critério adicional.

### HPA e recuperação

Após o aceite de uma réplica, verifique `kubectl --context ecommerce-local top pods -n default` e a disponibilidade da API de métricas. O HPA `api-gateway/k8s/hpa.yaml` utiliza 70% do request de CPU como alvo e limita o Gateway a duas réplicas. Em um ambiente exclusivo, aplique somente esse HPA e use uma carga curta de leitura pelo Gateway, por exemplo o cenário `tests/k6/replicas-test.js` com `MODE=load`, `DURATION=60s` e `BASE_URL` apontando para o port-forward local. Registre `kubectl --context ecommerce-local get hpa`, `kubectl --context ecommerce-local top pods`, os EndpointSlices e o resultado do k6 antes, durante e depois da carga. O aceite exige observar duas réplicas Ready quando a utilização justificar a escala e o retorno a uma réplica após a janela de estabilização de cinco minutos. Se a carga ficar abaixo do alvo, registre a utilização observada e ajuste a carga local dentro da capacidade do Node. Para encerrar o experimento, retire somente o HPA criado para o teste e restaure a réplica original. Preserve os HPAs preexistentes. BFF permanece com uma réplica até a solução de sessões distribuídas.

## Observabilidade

Depois do aceite de identidade, com as APIs protegidas no Compose:

```powershell
./scripts/start-observability.ps1 -Protected
$env:TRACING_EXPORT_ENABLED='true'
$env:TRACE_SAMPLE_RATE='1.0'
./scripts/start-dev.ps1 -Bff
python -u tests/scripts/observability-smoke.py 2>&1 | Tee-Object -FilePath ("tests/results/observability-" + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.log')
```

O script prepara uma credencial de coleta `ops.read` com a audience efetiva do BFF e gera o arquivo de configuração de Prometheus `.env.prometheus-config.yaml`. O segredo fica em `.env.prometheus`. Ambos são ignorados pelo Git. O smoke consulta os sete targets, métricas HTTP/Kafka/outbox, datasources e dashboard Grafana, três regras de alerta avaliadas, um trace HTTP através de BFF/Gateway/Product e logs JSON. A comprovação de traceId presente em mais de um serviço depende de registro recente de eventos com contexto, como a Saga durante a execução das fixtures. O perfil local utiliza `--local` no smoke, `start-observability.ps1` sem `-Protected` e as aplicações em modo local. Customer e BFF exigem coleta autenticada.

Ao concluir o teste temporário no Compose, pare apenas os componentes de observabilidade iniciados para o aceite, preservando volumes e a execução anterior dos demais serviços:

```powershell
docker compose -p ecommerce -f compose.yaml -f compose.observability-secure.yaml --profile observability stop prometheus grafana tempo
```

Para coleta local, omita `-f compose.observability-secure.yaml`. Restaure os valores anteriores de `TRACING_EXPORT_ENABLED` e `TRACE_SAMPLE_RATE` e a configuração efetiva das aplicações caso tenham sido alterados durante o teste.

No Kubernetes local, após preparar o Secret `grafana-admin` com a chave `password`, o overlay `overlays/local-observability` agrega Prometheus, Grafana e Tempo com um Pod de cada componente, volumes persistentes, dashboard provisionado, regras de alerta e exportação OTLP. As regras de alerta incluem fixtures para estados saudáveis e disparos.

```powershell
kubectl --context ecommerce-local -n default apply --dry-run=server -k overlays/local-observability
kubectl --context ecommerce-local -n default apply -k overlays/local-observability
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tests\scripts\kubernetes-smoke.ps1 -Context ecommerce-local -Observability
docker run --rm --entrypoint /bin/promtool -v "${PWD}/infrastructure/observability/prometheus:/rules:ro" -w /rules prom/prometheus:v3.15.0 test rules alerts.test.yaml
```

O overlay Kubernetes de observabilidade local coleta os cinco serviços que permitem métricas locais. Para o perfil Kubernetes protegido, a configuração de OAuth da coleta depende do endpoint Hydra e do Secret de cliente operacional do ambiente. O Compose protegido já possui esse mecanismo. A entrega de notificações de alertas ainda depende de Alertmanager, destino autorizado e teste real. A centralização com Loki/Alloy permanece uma etapa de operação posterior; os logs atuais usam JSON e correlação W3C.

## CI, implantação e rollback

Após a integração Mercado Pago de 21/12, as imagens de aplicação declaradas no Compose e nos manifests possuem as mesmas tags, incluindo `api-gateway:1.8`, `order-service:1.9`, `inventory-service:1.6`, `payment-service:1.5`, `customer-service:0.2`, `product-service:0.2` e `ecommerce-bff:0.5`. A infraestrutura declara PostgreSQL 17, Kafka 4.1.1, Kratos/Hydra v26.2.0, Mailpit v1.35.1, Prometheus v3.15.0, Grafana 13.2.0 e Tempo 2.9.0. A auditoria confirmou as tags declaradas e sua correspondência com o workflow. Os digests locais, builds de imagens e scans atuais dependem do Docker Engine. O workflow prevê builds/testes Maven, validação declarativa, scans e tags pelo SHA do Git. Execução remota, publicação de imagens e implantação em ambiente autorizado precisam de evidência própria. A validação operacional pode prosseguir com Mercado Pago desabilitado e a homologação financeira adiada.

Antes de uma implantação local registre o manifesto renderizado, os digests das imagens, o estado dos Jobs e os backups. O rollback de Deployment deve utilizar a revisão de imagem anterior somente após conferir a compatibilidade do esquema de dados e do contrato Saga. No contexto local confirmado, use `kubectl --context ecommerce-local -n default rollout history deployment/<servico>` e `kubectl --context ecommerce-local -n default rollout undo deployment/<servico> --to-revision=<revisao>`, seguidos por `rollout status`, readiness e smoke. Migrations Flyway permanecem imutáveis. Se a versão anterior for incompatível com o esquema atual, planeje correção aditiva ou recuperação em bancos isolados. Preserve PVCs, inbox/outbox, offsets e dados de identidade. O procedimento de restauração de fixture consta no guia de arquitetura. Um rollback operacional completo, RPO/RTO, TLS e backups integrados ainda exigem teste real.

Ao finalizar o aceite, encerre o port-forward e os HPAs temporários criados pelo teste, confirme a restauração de uma réplica e pare o perfil com `minikube stop -p ecommerce-local`. Confira `minikube status -p ecommerce-local` e restaure o estado anterior dos serviços Compose do Ecommerce que precisaram ser pausados. O perfil e os volumes continuam disponíveis para a próxima sessão.

## Reconciliação para a entrega final

| Requisito original | Estado |
|---|---|
| Gateway e microsserviços independentes | Sete módulos implementados, com contratos e modelos de build disponíveis. Execução da versão atual completa ainda depende do ambiente. |
| PostgreSQL, JPA e Flyway | Cinco bancos e roles próprios, 21 migrations e isolamento conferidos no histórico JDBC. Recuperação de fixture aprovada anteriormente. |
| Kafka, Saga, Outbox, Inbox e DLT | Contrato v1 conferido nesta retomada. Reentrega, compensação, reinícios e rollback após ACK possuem evidências históricas. |
| Ory, BFF, OIDC e autorização | Implementação e evidências funcionais positivas parciais; checkout e renovação da versão atual, expiração, TLS e sessão distribuída pendentes. |
| Catálogo, preços e estoque | Product independente, preço BRL, categorias e disponibilidade, com regressão PostgreSQL/HTTP anteriormente aprovada. |
| Clientes e endereços | Customer independente, isolamento por subject, endereços e snapshots com regressão anteriormente aprovada. |
| Observabilidade | Instrumentação, dashboard e alertas disponíveis, fixtures aprovadas, execução da stack real e centralização de logs pendentes. |
| Operação e CI/CD | Compose e estrutura Kubernetes conferidos, patch CI aplicado, sete JARs empacotados e auditados. Regressão Maven `verify`, cluster dinâmico, HPA, scan atual, CI remoto e rollback real pendentes. |

## Checklist de entrega

- [x] Sete módulos backend e contratos de negócio documentados.
- [x] Bancos próprios, migrations vigentes e isolamento de roles conferidos.
- [x] Saga v1 com contrato consistente, tópicos e DLT declarados.
- [x] Logs de testes funcionais anteriores de identidade e negócio conferidos.
- [x] OIDC/PKCE, consentimento, revogação, recuperação, MFA, logout e CSRF reais com evidência positiva de 19/12.
- [ ] Aceite integrado Ory/BFF atualizado com resultado final bem-sucedido.
- [x] Modelos Maven, Compose, estrutura dos manifests e tags CI revisados.
- [x] Fixtures direcionadas para as novas verificações de Secrets, ConfigMaps e dashboard.
- [x] Empacotamento Maven dos sete módulos, integridade dos JARs e versão Java 25 conferidas (testes Java desabilitados no build de recuperação).
- [ ] Maven `verify` completo e build/scan das imagens Docker atuais.
- [ ] Renderização Kustomize e validação de schema/API das versões atuais.
- [ ] Minikube Ready, comunicação com Ory, recuperação de Pod e HPA reais.
- [ ] Stack real Prometheus/Grafana/Tempo, trace distribuído e testes Promtool.
- [ ] Coleta centralizada de logs e política de retenção, se requerida na entrega.
- [ ] Scans atualizados das imagens, CI remoto e rollback em ambiente autorizado.
- [ ] Política de TLS, segredos, sessões distribuídas, backup/RPO/RTO e aceite de sandbox do Mercado Pago.

Pagamentos permanecem PENDING até resultado confirmado do Mercado Pago, cujo aceite de sandbox foi adiado e está detalhado no [guia de pagamentos](../docs/PAGAMENTOS_MERCADO_PAGO.md). O commit local da finalização está pendente de acesso ao índice da branch `chore/finalizacao-operacional`. Frontend, publicação e deploy externo seguem fora deste procedimento.
