# IT Service Desk Core (`it-service-desk-core`)

Sistema corporativo de **Gestão de Chamados de Suporte de TI (Service Desk)** desenvolvido em **Java 17+ e Spring Boot 3.5**, focado em modelagem relacional rigorosa, controle de acesso baseado em perfis (**RBAC**), fluxo operacional **ITIL**, motor determinístico de **SLA com pausa automática** e **trilha completa de auditoria**.

> **Escopo Estritamente Transacional (Sem IA / Sem LLMs):**
> Este projeto foi concebido deliberadamente **sem qualquer uso de Inteligência Artificial generativa ou LLMs em seu núcleo**. Todas as regras de negócio, roteamento por filas, cálculo de vencimento/pausa de SLA, validações de transição de status e indicadores gerenciais (KPIs / MTTR) são **100% determinísticos, auditáveis e transacionais em banco de dados SQL**.

---

## Sumário

1. [Problema de Negócio e Escopo](#1-problema-de-negócio-e-escopo)
2. [Arquitetura em Camadas](#2-arquitetura-em-camadas)
3. [Modelagem Relacional (Diagrama ER)](#3-modelagem-relacional-diagrama-er)
4. [Ciclo de Vida do Chamado (Fluxo ITIL)](#4-ciclo-de-vida-do-chamado-fluxo-itil)
5. [Como Executar Localmente (Docker Compose e H2)](#5-como-executar-localmente-docker-compose-e-h2)
6. [Credenciais Fictícias de Teste Local](#6-credenciais-fictícias-de-teste-local)
7. [Exemplos de Requisição (`curl` e Coleção Postman)](#7-exemplos-de-requisição-curl-e-coleção-postman)
8. [Decisões Técnicas](#8-decisões-técnicas)
9. [Roteiro de Commits Semânticos Incrementais](#9-roteiro-de-commits-semânticos-incrementais)
10. [Uso de IA e Revisão Humana](#10-uso-de-ia-e-revisão-humana)

---

## 1. Problema de Negócio e Escopo

Operações corporativas de suporte de TI frequentemente sofrem com perda de rastreabilidade de incidentes, ausência de métricas confiáveis de acordo de nível de serviço (SLA), exposição indevida de notas técnicas internas aos usuários finais e falta de governança nas transições de atendimento.

O **`it-service-desk-core`** resolve esse cenário oferecendo:
- **Segregação estrita por perfis (`SOLICITANTE`, `TECNICO`, `ADMIN`)** via autenticação stateless **JWT (HMAC-SHA256)** e Spring Security.
- **Cadastros base corporativos**: Usuários (com hash BCrypt), Categorias/Filas de atendimento (Hardware, Software/M365, Rede/TCP-IP, Acessos/AD, Impressoras) com SLAs parametrizados e inventário enxuto de **Ativos de TI** (CMDB leve).
- **Motor de SLA com pausa contratual**: O cronômetro de SLA congela automaticamente enquanto o chamado permanece em `AGUARDANDO_USUARIO` e prorroga o prazo exato ao retomar o atendimento, evitando penalização injusta da equipe técnica no cálculo de cumprimento de SLA e MTTR.
- **Notas técnicas internas e Auditoria imutável**: Comentários marcados com `internalNote = true` são filtrados na camada de serviço e jamais expostos a solicitantes. Mudanças de status, prioridade, técnico ou reaberturas geram registros automáticos na tabela `ticket_audit_logs`.
- **Painel Web Integrado + OpenAPI/Swagger**: Interface web acessível e responsiva servida em `/` e documentação interativa REST em `/swagger-ui.html`.

---

## 2. Arquitetura em Camadas

```text
it-service-desk-core/
├── docker-compose.yml              # Orquestração PostgreSQL 16 + App Spring Boot
├── Dockerfile                      # Build multi-stage com Eclipse Temurin 17
├── .env.example                    # Template de variáveis de ambiente (sem segredos hardcoded)
├── docs/postman_collection.json    # Coleção importável no Postman / Insomnia
└── src/
    ├── main/
    │   ├── java/com/servicedesk/core/
    │   │   ├── config/             # Clock injetável, propriedades tipadas e OpenAPI
    │   │   ├── controller/         # Endpoints REST semânticos (Auth, Users, Categories, Assets, Tickets, KPIs)
    │   │   ├── service/            # Regras ITIL, RBAC fino, motor de SLA e cálculo de KPIs
    │   │   ├── repository/         # Spring Data JPA com JOIN FETCH e agregações SQL/JPQL
    │   │   ├── domain/
    │   │   │   ├── entity/         # Entidades JPA mapeadas e validadas contra o schema Flyway
    │   │   │   └── enums/          # Role, TicketStatus, TicketPriority, SlaStatus, AssetType, AuditField
    │   │   ├── dto/                # Java Records imutáveis com Bean Validation
    │   │   ├── security/           # JwtService (Nimbus HS256), JwtAuthenticationFilter, SecurityConfig
    │   │   └── exception/          # @RestControllerAdvice com erros HTTP padronizados (400/401/403/404/409/422)
    │   └── resources/
    │       ├── db/migration/       # V1__create_schema.sql (DDL, FKs, CHECKs, UNIQUEs e Índices)
    │       ├── db/seed/            # V2__seed_demo_data.sql (Seed inicial de desenvolvimento)
    │       └── static/             # Painel Web simples (index.html, styles.css, app.js)
    └── test/                       # Testes unitários e de integração (JUnit 5, Mockito, MockMvc)
```

---

## 3. Modelagem Relacional (Diagrama ER)

```mermaid
erDiagram
    USERS {
        bigint id PK
        varchar name
        varchar email UK
        varchar department
        varchar password_hash
        varchar role "SOLICITANTE | TECNICO | ADMIN"
        boolean active
        timestamp created_at
        timestamp updated_at
    }

    CATEGORIES {
        bigint id PK
        varchar name UK
        varchar description
        varchar queue_code UK
        int sla_first_response_hours
        int sla_resolution_hours
        boolean active
        timestamp created_at
    }

    TECHNICIAN_QUEUES {
        bigint user_id PK, FK
        bigint category_id PK, FK
    }

    ASSETS {
        bigint id PK
        varchar asset_tag UK
        varchar hostname UK
        varchar asset_type
        varchar model
        bigint owner_id FK
        varchar status "ATIVO | EM_MANUTENCAO | RESERVA | BAIXADO"
        timestamp created_at
    }

    TICKETS {
        bigint id PK
        varchar code UK "Ex: CHM-2026-0001"
        varchar title
        varchar description
        bigint requester_id FK
        bigint technician_id FK
        bigint category_id FK
        bigint asset_id FK
        varchar priority "BAIXA | MEDIA | ALTA | CRITICA"
        varchar status "ABERTO..FECHADO"
        varchar resolution_summary
        varchar cancellation_reason
        timestamp opened_at
        timestamp first_response_at
        timestamp first_response_due_at
        timestamp resolution_due_at
        timestamp sla_paused_at
        bigint total_paused_seconds
        timestamp resolved_at
        timestamp closed_at
        timestamp cancelled_at
        timestamp updated_at
    }

    TICKET_COMMENTS {
        bigint id PK
        bigint ticket_id FK
        bigint author_id FK
        varchar content
        boolean internal_note
        timestamp created_at
    }

    TICKET_AUDIT_LOGS {
        bigint id PK
        bigint ticket_id FK
        bigint changed_by_id FK
        varchar field_name "CREATED | STATUS | PRIORITY | TECHNICIAN | REOPEN"
        varchar old_value
        varchar new_value
        varchar justification
        timestamp changed_at
    }

    USERS ||--o{ TECHNICIAN_QUEUES : "atende filas"
    CATEGORIES ||--o{ TECHNICIAN_QUEUES : "possui tecnicos"
    USERS ||--o{ ASSETS : "responsavel por"
    USERS ||--o{ TICKETS : "abre (requester)"
    USERS ||--o{ TICKETS : "atende (technician)"
    CATEGORIES ||--o{ TICKETS : "classifica e define SLA"
    ASSETS ||--o{ TICKETS : "vinculado a"
    TICKETS ||--o{ TICKET_COMMENTS : "possui comentarios"
    USERS ||--o{ TICKET_COMMENTS : "escreve"
    TICKETS ||--o{ TICKET_AUDIT_LOGS : "registra trilha"
    USERS ||--o{ TICKET_AUDIT_LOGS : "executa evento"
```

---

## 4. Ciclo de Vida do Chamado (Fluxo ITIL)

```mermaid
stateDiagram-v2
    [*] --> ABERTO : Solicitante abre chamado (gera CHM-AAAA-NNNN e prazos SLA)

    ABERTO --> EM_ATENDIMENTO : TECNICO/ADMIN inicia atendimento (registra 1a resposta)
    ABERTO --> CANCELADO : Justificativa obrigatoria

    EM_ATENDIMENTO --> AGUARDANDO_USUARIO : TECNICO/ADMIN solicita retorno (PAUSA SLA)
    AGUARDANDO_USUARIO --> EM_ATENDIMENTO : Retorno do usuario ou retomada tecnica (RETOMA SLA e prorroga prazo)
    AGUARDANDO_USUARIO --> CANCELADO : Justificativa obrigatoria

    EM_ATENDIMENTO --> RESOLVIDO : TECNICO/ADMIN informa resumo obrigatorio da solucao
    EM_ATENDIMENTO --> CANCELADO : TECNICO/ADMIN com justificativa obrigatoria

    RESOLVIDO --> FECHADO : SOLICITANTE (dono), TECNICO ou ADMIN valida encerramento
    RESOLVIDO --> EM_ATENDIMENTO : Reabertura em ate 48h com justificativa auditada (evento REOPEN)

    FECHADO --> [*]
    CANCELADO --> [*]
```

---

## 5. Como Executar Localmente (Docker Compose e H2)

### Pré-requisitos
- **Opção A (Docker):** Docker e Docker Compose instalados.
- **Opção B (Execução Local Java + H2):** JDK 17+ e Maven 3.9+ (ou `./mvnw`).

### Opção A — Subindo com PostgreSQL via Docker Compose (Recomendado)

1. Copie o arquivo de exemplo de variáveis de ambiente e defina suas chaves locais:
   ```bash
   cd it-service-desk-core
   cp .env.example .env
   ```
2. Suba o banco PostgreSQL 16 e a aplicação Spring Boot:
   ```bash
   docker compose up --build
   ```
3. Acesse:
   - **Painel Web Integrado:** http://localhost:8080/
   - **Documentação OpenAPI (Swagger UI):** http://localhost:8080/swagger-ui.html

### Opção B — Modo Rápido Local com Banco H2 em Memória (Sem Docker)

O perfil `h2` configura automaticamente o H2 em modo de compatibilidade PostgreSQL, executa todas as migrations do Flyway (`V1` e `V2`) e gera uma chave JWT efêmera em memória (`SecureRandom` 256-bit):

```bash
cd it-service-desk-core
./mvnw spring-boot:run -Dspring-boot.run.profiles=h2
```
*(No Windows PowerShell: `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=h2"`)*

- **Painel Web:** http://localhost:8080/
- **Swagger UI:** http://localhost:8080/swagger-ui.html
- **Console H2 (apenas perfil `h2`):** http://localhost:8080/h2-console (`JDBC URL`: `jdbc:h2:mem:servicedesk`)

### Executando os Testes Automatizados

```bash
./mvnw test
```

---

## 6. Credenciais Fictícias de Teste Local

Quando o seed de desenvolvimento (`V2__seed_demo_data.sql`) está ativo, os seguintes usuários fictícios são carregados para validação imediata de todos os perfis RBAC:

| Perfil (`Role`) | Nome | E-mail Fictício | Senha Local de Teste | Escopo de Acesso |
| :--- | :--- | :--- | :--- | :--- |
| **`ADMIN`** | Marina Costa | `admin@servicedesk.local` | `ServiceDesk@2026` | Gestão de usuários, categorias/filas, ativos, todos os chamados e KPIs gerenciais |
| **`TECNICO`** | Carlos Oliveira | `tecnico@servicedesk.local` | `ServiceDesk@2026` | Atendimento das filas vinculadas, notas internas, prioridade, resolução e alertas SLA |
| **`SOLICITANTE`** | Ana Paula Souza | `ana.souza@servicedesk.local` | `ServiceDesk@2026` | Abre, comenta, acompanha e valida fechamento apenas dos próprios chamados |
| **`SOLICITANTE`** | Bruno Henrique Lima | `bruno.lima@servicedesk.local` | `ServiceDesk@2026` | Abre e acompanha apenas os próprios chamados (isolado dos chamados de Ana) |

---

## 7. Exemplos de Requisição (`curl` e Coleção Postman)

Uma coleção completa pronta para importação no Postman ou Insomnia encontra-se em [`docs/postman_collection.json`](docs/postman_collection.json). Abaixo estão os fluxos principais via `curl`:

### 7.1. Autenticação (`POST /api/auth/login`)
```bash
curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "email": "ana.souza@servicedesk.local",
    "password": "ServiceDesk@2026"
  }'
```

### 7.2. Abertura de Chamado com Vínculo de Ativo (`POST /api/tickets`)
```bash
curl -s -X POST http://localhost:8080/api/tickets \
  -H "Authorization: Bearer <TOKEN_SOLICITANTE>" \
  -H "Content-Type: application/json" \
  -d '{
    "title": "Falha ao autenticar no Microsoft Teams corporativo",
    "description": "Aplicativo desktop exibe código CAA2000B após troca periódica de senha do AD.",
    "categoryId": 2,
    "assetId": 1,
    "priority": "MEDIA"
  }'
```

### 7.3. Iniciar Atendimento e Registrar Nota Técnica Interna (`TECNICO`)
```bash
# 1. Muda status para EM_ATENDIMENTO (assume chamado e carimba 1ª resposta)
curl -s -X PATCH http://localhost:8080/api/tickets/3/status \
  -H "Authorization: Bearer <TOKEN_TECNICO>" \
  -H "Content-Type: application/json" \
  -d '{
    "status": "EM_ATENDIMENTO",
    "justification": "Atendimento assumido pela equipe N2"
  }'

# 2. Adiciona nota técnica interna (invisível para SOLICITANTE)
curl -s -X POST http://localhost:8080/api/tickets/3/comments \
  -H "Authorization: Bearer <TOKEN_TECNICO>" \
  -H "Content-Type: application/json" \
  -d '{
    "content": "Limpar token PRT do Entra ID via dsregcmd /status na estação do usuário.",
    "internalNote": true
  }'
```

### 7.4. Pausar SLA (`AGUARDANDO_USUARIO`) e Resolver Chamado (`RESOLVIDO`)
```bash
# Pausar contagem de SLA
curl -s -X PATCH http://localhost:8080/api/tickets/3/status \
  -H "Authorization: Bearer <TOKEN_TECNICO>" \
  -H "Content-Type: application/json" \
  -d '{
    "status": "AGUARDANDO_USUARIO",
    "justification": "Solicitado envio de captura de tela e horário do teste"
  }'

# Resolver chamado (após retomada para EM_ATENDIMENTO)
curl -s -X PATCH http://localhost:8080/api/tickets/3/status \
  -H "Authorization: Bearer <TOKEN_TECNICO>" \
  -H "Content-Type: application/json" \
  -d '{
    "status": "RESOLVIDO",
    "resolutionSummary": "Rolo tracionador da bandeja 2 higienizado e sensor óptico recalibrado."
  }'
```

### 7.5. Consultar Painel Gerencial de KPIs (`ADMIN`)
```bash
curl -s -X GET http://localhost:8080/api/kpis/summary \
  -H "Authorization: Bearer <TOKEN_ADMIN>"
```

### 7.6. Chat em Tempo Real por Chamado (WebSocket STOMP + Fallback REST)

O endpoint WebSocket está exposto em **`/ws`** (protocolo **STOMP 1.2 sobre WebSocket nativo**, sem CDN externa). O token JWT deve ser enviado no header `Authorization: Bearer <TOKEN>` do frame `CONNECT` — conexões sem JWT válido são imediatamente rejeitadas.

**Fluxo STOMP e Canais:**
- `CONNECT` → header `Authorization: Bearer <JWT>`
- `SUBSCRIBE /topic/tickets/{ticketId}/chat` → mensagens públicas (participantes autorizados)
- `SUBSCRIBE /topic/tickets/{ticketId}/chat/internal` → notas técnicas internas (**apenas `TECNICO` atribuído e `ADMIN`**; bloqueado para `SOLICITANTE`)
- `SUBSCRIBE /topic/tickets/{ticketId}/chat/typing` → eventos efêmeros de digitação (não persistidos)
- `SUBSCRIBE /topic/tickets/{ticketId}/chat/read` → recibos de leitura de mensagens públicas
- `SEND /app/tickets/{ticketId}/chat.send` → payload `{"content": "...", "internalNote": false}`
- `SEND /app/tickets/{ticketId}/chat.typing` → payload `{"typing": true}`

**Matriz RBAC Estrita do Chat (Assigned-Only):**

| Perfil / Condição | Histórico REST (`GET /messages`) | Enviar (`SEND` / `POST`) | Canal Público | Canal Interno (`internalNote=true`) |
| :--- | :---: | :---: | :---: | :---: |
| `SOLICITANTE` dono (`requester_id == uid`) | Sim (sem notas internas) | Sim (só públicas) | Sim | **Bloqueado (403 / rejeição STOMP)** |
| `SOLICITANTE` de outro chamado | **Bloqueado (403)** | **Bloqueado (403)** | **Bloqueado** | **Bloqueado** |
| `TECNICO` atribuído (`technician_id == uid`) | Sim (com notas internas) | Sim (públicas e internas) | Sim | Sim |
| `TECNICO` **NÃO** atribuído (ou anterior após reatribuição) | **Bloqueado (403)** | **Bloqueado (403 / rejeição STOMP)** | **Bloqueado (incl. drop outbound)** | **Bloqueado** |
| `ADMIN` | Sim (supervisão/auditoria) | Sim | Sim | Sim |

**Revogação na reatribuição:**
- Quando `technician == null`, apenas o `SOLICITANTE` dono e `ADMIN` acessam a sala.
- Ao reatribuir o chamado de um técnico para outro (`PATCH /api/tickets/{id}/assign`), o técnico anterior perde imediatamente o acesso no REST, no `SUBSCRIBE`, no `SEND` e no filtro outbound (`clientOutboundChannel` descarta frames destinados a sessões revogadas), enquanto o novo técnico passa a acessar normalmente.

**Política de Ciclo de Vida e Limitações:**
- Envios em chamados `CANCELADO` e `FECHADO` são bloqueados (`422` / erro STOMP) — a sala fica em modo somente leitura.
- Mensagens comuns de chat não gravam em `ticket_audit_logs` para evitar poluição da trilha de auditoria.
- **Limitação atual:** o broker STOMP usa `SimpleBroker` em memória (adequado para instância única). Para múltiplas réplicas horizontais em produção, recomenda-se substituir por broker externo (ex.: RabbitMQ/ActiveMQ STOMP relay).

**Fallback REST (`curl`):**
```bash
# Carregar histórico paginado
curl -s -X GET "http://localhost:8080/api/tickets/1/messages?page=0&size=30" \
  -H "Authorization: Bearer <TOKEN_PARTICIPANTE>"

# Registrar recibo de leitura
curl -s -X POST http://localhost:8080/api/tickets/1/messages/1/read \
  -H "Authorization: Bearer <TOKEN_PARTICIPANTE>"
```

---

## 8. Decisões Técnicas

1. **RBAC em Dupla Camada (Filtro HTTP + Regras de Domínio):**
   O `SecurityConfig` bloqueia rotas administrativas na borda (`/api/users/**`, `/api/kpis/summary`), enquanto `TicketService` valida propriedade de recursos e escopo de filas (`requester_id == usuarioAutenticado` para `SOLICITANTE`, vínculo em `technician_queues` para `TECNICO` e filtragem de `internalNote`). Isso previne vulnerabilidades de *Broken Object Level Authorization (BOLA/IDOR)*.
2. **BCrypt com Fator de Custo 10:**
   Utilizamos `BCryptPasswordEncoder(10)` com *salt* aleatório embutido por senha, protegendo credenciais contra ataques de *rainbow tables* e força bruta, sem armazenar ou trafegar hashes reversíveis.
3. **Flyway com `ddl-auto: validate`:**
   Em vez de delegar alterações estruturais ao Hibernate (`ddl-auto: update`), todo o schema SQL é versionado em `V1__create_schema.sql` com constraints explícitas (`FOREIGN KEY`, `UNIQUE`, `CHECK`, `NOT NULL`) e índices nas colunas de filtragem (`status`, `priority`, `technician_id`, `opened_at`, `resolution_due_at`). O Hibernate apenas valida a aderência estrita entre entidades JPA e tabelas reais.
4. **Estratégia Determinística de Pausa de SLA e `java.time.Clock`:**
   Ao entrar em `AGUARDANDO_USUARIO`, registramos `sla_paused_at`. Ao retomar o atendimento, somamos o intervalo pausado em `total_paused_seconds` e deslocamos `resolution_due_at` (e `first_response_due_at`, se ainda não respondido). Dessa forma, consultas SQL por vencimento permanecem indexáveis e o cálculo de **MTTR líquido** desconta exatamente os períodos em que o atendimento dependia do solicitante. A injeção de um bean `Clock` garante testes unitários determinísticos sem `Thread.sleep`.
5. **Zero Segredos Hardcoded:**
   Em produção/Docker Compose, `DB_PASSWORD` e `JWT_SECRET` (>= 256 bits) são exigidos via variáveis de ambiente. Apenas nos perfis locais `h2` e `test` é habilitado o fallback de chave efêmera gerada por `SecureRandom` a cada inicialização da JVM.

---

## 9. Roteiro de Commits Semânticos Incrementais

Caso deseje versionar o projeto em commits atômicos e semânticos seguindo Conventional Commits:

1. **`feat: setup spring boot e flyway`**
   - `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/`, `.gitignore`, `.env.example`, `Dockerfile`, `docker-compose.yml`
   - `src/main/resources/application.yml`, `src/main/resources/application-h2.yml`
   - `src/main/java/com/servicedesk/core/ItServiceDeskCoreApplication.java`, `config/`
   - `src/main/resources/db/migration/V1__create_schema.sql`, `src/main/resources/db/seed/V2__seed_demo_data.sql`
2. **`feat: autenticacao jwt e rbac`**
   - `domain/enums/Role.java`, `domain/entity/User.java`, `domain/entity/Category.java`, `repository/UserRepository.java`, `repository/CategoryRepository.java`
   - `exception/`, `security/`, `dto/AuthDtos.java`, `controller/AuthController.java`
   - `dto/UserDtos.java`, `service/UserService.java`, `controller/UserController.java`
3. **`feat: crud de chamados e regras de transicao`**
   - Demais enums e entidades (`Asset`, `Ticket`), `repository/AssetRepository.java`, `repository/TicketRepository.java`
   - `dto/CategoryDtos.java`, `dto/AssetDtos.java`, `dto/TicketDtos.java`
   - `service/CategoryService.java`, `service/AssetService.java`, `service/TicketService.java`
   - `controller/CategoryController.java`, `controller/AssetController.java`, `controller/TicketController.java`
4. **`feat: comentarios internos e auditoria`**
   - `domain/entity/TicketComment.java`, `domain/entity/TicketAuditLog.java`
   - `repository/TicketCommentRepository.java`, `repository/TicketAuditLogRepository.java`
   - Endpoints e métodos de comentários/auditoria em `TicketService` e `TicketController`
5. **`feat: calculo de sla e kpis`**
   - `service/SlaService.java`, `dto/KpiDtos.java`, `service/KpiService.java`, `controller/KpiController.java`
   - `src/main/resources/static/` (`index.html`, `styles.css`, `app.js`)
6. **`test: regras de negocio e seguranca`**
   - `src/test/resources/application-test.yml`
   - `src/test/java/com/servicedesk/core/service/SlaServiceTest.java`
   - `src/test/java/com/servicedesk/core/service/TicketLifecycleServiceTest.java`
   - `src/test/java/com/servicedesk/core/controller/SecurityAndRbacIntegrationTest.java`
7. **`docs: readme e diagrama er`**
   - `README.md`, `docs/postman_collection.json`

---

## 10. Uso de IA e Revisão Humana

> Espaço dedicado à governança de engenharia para registrar o que foi acelerado por ferramentas assistivas durante o desenvolvimento e o que passou por revisão, validação e ajuste manual humano.

### O que foi apoiado por ferramentas de IA no desenvolvimento
- Estruturação inicial do boilerplate Spring Boot, DTOs (Java Records) e esqueleto das migrations SQL compatíveis entre PostgreSQL e H2.
- Geração da interface estática base (`index.html`, `styles.css`, `app.js`) e diagramação Mermaid (ER e máquina de estados ITIL).

### Checklist de Revisão e Alterações Manuais Realizadas
- [ ] **Modelagem e Índices SQL:** Revisão manual das constraints `CHECK`, chaves estrangeiras e seletividade dos índices em `V1__create_schema.sql`.
- [ ] **Matriz de Segurança RBAC:** Conferência manual das permissões em `SecurityConfig` e validações anti-IDOR em `TicketService` (garantindo isolamento entre solicitantes e ocultação de `internal_note`).
- [ ] **Regras de SLA e Janela de Reabertura:** Validação manual dos cálculos de `total_paused_seconds`, deslocamento de `resolution_due_at` e bloqueio de reabertura fora do prazo configurado.
- [ ] **Variáveis de Ambiente e Segredos:** Verificação de ausência de chaves JWT ou senhas reais hardcoded nos arquivos versionados.
- [ ] **Observações adicionais do revisor humano:**
  - _[Descreva aqui ajustes específicos realizados manualmente após revisão de código e execução local...]_

---

## 11. Aplicativo Desktop Windows (Tauri v2 & Release)

O projeto inclui um empacotamento desktop nativo em [`desktop/`](desktop/README-DESKTOP.md) usando **Tauri v2 + WebView2** (sem navegador externo).

- **Como compilar:** instale Rust + Visual Studio C++ Build Tools (veja [`desktop/README-DESKTOP.md`](desktop/README-DESKTOP.md)) e rode `npm install && npm run tauri:build` dentro de `desktop/`.
- **Modo Standalone (automático):** gere o JAR na raiz (`.\mvnw.cmd package -DskipTests`) e coloque `it-service-desk-core.jar` na mesma pasta do `.exe`. O launcher Rust sobe o backend com o perfil **`desktop`** (banco **H2 persistido em arquivo** `./data/servicedesk.mv.db`), minimiza para a **bandeja do sistema (*System Tray*)** com notificações nativas do Windows ao fechar a janela e encerra o processo Java ao escolher **Sair completamente** na bandeja.
- **Modo Corporativo:** basta abrir o `.exe` e informar a URL do servidor central (ex.: `https://servicedesk.empresa.local`).
- **Releases no GitHub:** os binários (`.exe`, instaladores NSIS/MSI e `.jar`) **não** devem ser commitados na branch `main` — publique-os como anexos na aba **Releases** do repositório (ex.: tag `v1.0.0`).
