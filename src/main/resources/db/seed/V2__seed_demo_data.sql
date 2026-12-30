-- =============================================================================
-- V2__seed_demo_data.sql
-- Dados fictícios de demonstração para ambiente local / testes
-- Credenciais fictícias de teste local (hash BCrypt custo 10 para 'ServiceDesk@2026'):
--   admin@servicedesk.local     (ADMIN)
--   tecnico@servicedesk.local   (TECNICO)
--   ana.souza@servicedesk.local (SOLICITANTE)
--   bruno.lima@servicedesk.local(SOLICITANTE)
-- =============================================================================

INSERT INTO users (name, email, department, password_hash, role, active, created_at, updated_at)
VALUES
    ('Marina Costa (Admin TI)', 'admin@servicedesk.local', 'Governança de TI', '$2a$10$J7eoDjwymaWeFkEP8yVoIOMgvfK00JcP4yBfPYJBJSGmiB3eYdjr.', 'ADMIN', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('Carlos Oliveira (N2 Suporte)', 'tecnico@servicedesk.local', 'Operações e Suporte TI', '$2a$10$J7eoDjwymaWeFkEP8yVoIOMgvfK00JcP4yBfPYJBJSGmiB3eYdjr.', 'TECNICO', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('Ana Paula Souza', 'ana.souza@servicedesk.local', 'Financeiro', '$2a$10$J7eoDjwymaWeFkEP8yVoIOMgvfK00JcP4yBfPYJBJSGmiB3eYdjr.', 'SOLICITANTE', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('Bruno Henrique Lima', 'bruno.lima@servicedesk.local', 'Comercial', '$2a$10$J7eoDjwymaWeFkEP8yVoIOMgvfK00JcP4yBfPYJBJSGmiB3eYdjr.', 'SOLICITANTE', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

-- Categorias / Filas de Atendimento ITIL
INSERT INTO categories (name, description, queue_code, sla_first_response_hours, sla_resolution_hours, active, created_at)
VALUES
    ('Hardware e Estações', 'Falhas físicas em notebooks, desktops, docks e monitores corporativos', 'FILA-HW', 2, 8, TRUE, CURRENT_TIMESTAMP),
    ('Software e Microsoft 365', 'Instalação de aplicativos homologados, Outlook, Teams, Excel e licenciamento', 'FILA-SW', 2, 6, TRUE, CURRENT_TIMESTAMP),
    ('Rede, VPN e TCP-IP', 'Conectividade Wi-Fi corporativa, VPN SSL, DNS, DHCP e cabeamento estruturado', 'FILA-NET', 1, 4, TRUE, CURRENT_TIMESTAMP),
    ('Acessos e Active Directory', 'Reset de senha AD, MFA, permissões em pastas de rede e grupos de segurança', 'FILA-IAM', 1, 4, TRUE, CURRENT_TIMESTAMP),
    ('Impressoras e Periféricos', 'Filas de impressão em rede, toners, scanners e periféricos USB', 'FILA-PRT', 4, 12, TRUE, CURRENT_TIMESTAMP);

-- Vincula o Técnico padrão às filas de atendimento iniciais
INSERT INTO technician_queues (user_id, category_id)
SELECT u.id, c.id
FROM users u
CROSS JOIN categories c
WHERE u.email = 'tecnico@servicedesk.local';

-- Ativos de TI (CMDB leve)
INSERT INTO assets (asset_tag, hostname, asset_type, model, owner_id, status, created_at)
VALUES
    ('PAT-2026-0101', 'NB-FIN-ANA01', 'NOTEBOOK', 'Dell Latitude 5440 i7 16GB', (SELECT id FROM users WHERE email = 'ana.souza@servicedesk.local'), 'ATIVO', CURRENT_TIMESTAMP),
    ('PAT-2026-0102', 'NB-COM-BRU01', 'NOTEBOOK', 'Lenovo ThinkPad T14 Gen 4', (SELECT id FROM users WHERE email = 'bruno.lima@servicedesk.local'), 'ATIVO', CURRENT_TIMESTAMP),
    ('PAT-2026-0205', 'PRN-ANDAR03-FIN', 'IMPRESSORA', 'Brother Laser Corporativa MFC-L8900', NULL, 'ATIVO', CURRENT_TIMESTAMP),
    ('PAT-2026-0310', 'MON-FIN-ANA01', 'MONITOR', 'Dell UltraSharp 24 U2422H', (SELECT id FROM users WHERE email = 'ana.souza@servicedesk.local'), 'ATIVO', CURRENT_TIMESTAMP);

-- Chamados de exemplo cobrindo diferentes status e prazos de SLA
INSERT INTO tickets (
    code, title, description, requester_id, technician_id, category_id, asset_id,
    priority, status, resolution_summary, cancellation_reason,
    opened_at, first_response_at, first_response_due_at, resolution_due_at,
    sla_paused_at, total_paused_seconds, resolved_at, closed_at, cancelled_at, updated_at
)
VALUES
    (
        'CHM-2026-0001',
        'VPN corporativa desconecta com erro de gateway TLS',
        'Ao tentar conectar no FortiClient VPN fora do escritório, a conexão trava em 40% informando falha na negociação TLS.',
        (SELECT id FROM users WHERE email = 'ana.souza@servicedesk.local'),
        (SELECT id FROM users WHERE email = 'tecnico@servicedesk.local'),
        (SELECT id FROM categories WHERE queue_code = 'FILA-NET'),
        (SELECT id FROM assets WHERE asset_tag = 'PAT-2026-0101'),
        'ALTA',
        'EM_ATENDIMENTO',
        NULL,
        NULL,
        CURRENT_TIMESTAMP - INTERVAL '3' HOUR,
        CURRENT_TIMESTAMP - INTERVAL '2' HOUR,
        CURRENT_TIMESTAMP - INTERVAL '2' HOUR,
        CURRENT_TIMESTAMP + INTERVAL '1' HOUR,
        NULL,
        0,
        NULL,
        NULL,
        NULL,
        CURRENT_TIMESTAMP - INTERVAL '1' HOUR
    ),
    (
        'CHM-2026-0002',
        'Solicitação de permissão na pasta de fechamento contábil',
        'Necessito acesso de leitura/escrita no compartilhamento \\srv-arq01\financeiro\fechamento-2026 aprovado pela gestora.',
        (SELECT id FROM users WHERE email = 'ana.souza@servicedesk.local'),
        (SELECT id FROM users WHERE email = 'tecnico@servicedesk.local'),
        (SELECT id FROM categories WHERE queue_code = 'FILA-IAM'),
        NULL,
        'MEDIA',
        'RESOLVIDO',
        'Usuário incluído no grupo AD GRP_FIN_FECHAMENTO_RW. Replicação Kerberos validada junto à solicitante.',
        NULL,
        CURRENT_TIMESTAMP - INTERVAL '6' HOUR,
        CURRENT_TIMESTAMP - INTERVAL '5' HOUR,
        CURRENT_TIMESTAMP - INTERVAL '5' HOUR,
        CURRENT_TIMESTAMP - INTERVAL '2' HOUR,
        NULL,
        0,
        CURRENT_TIMESTAMP - INTERVAL '3' HOUR,
        NULL,
        NULL,
        CURRENT_TIMESTAMP - INTERVAL '3' HOUR
    ),
    (
        'CHM-2026-0003',
        'Impressora do 3º andar atolando papel na bandeja 2',
        'Equipamento exibe código de atolamento traseiro sempre que enviamos relatórios frente e verso.',
        (SELECT id FROM users WHERE email = 'bruno.lima@servicedesk.local'),
        NULL,
        (SELECT id FROM categories WHERE queue_code = 'FILA-PRT'),
        (SELECT id FROM assets WHERE asset_tag = 'PAT-2026-0205'),
        'MEDIA',
        'ABERTO',
        NULL,
        NULL,
        CURRENT_TIMESTAMP - INTERVAL '1' HOUR,
        NULL,
        CURRENT_TIMESTAMP + INTERVAL '3' HOUR,
        CURRENT_TIMESTAMP + INTERVAL '11' HOUR,
        NULL,
        0,
        NULL,
        NULL,
        NULL,
        CURRENT_TIMESTAMP - INTERVAL '1' HOUR
    );

-- Comentários iniciais (incluindo nota técnica interna invisível ao solicitante)
INSERT INTO ticket_comments (ticket_id, author_id, content, internal_note, created_at)
VALUES
    (
        (SELECT id FROM tickets WHERE code = 'CHM-2026-0001'),
        (SELECT id FROM users WHERE email = 'tecnico@servicedesk.local'),
        'Olá Ana! Identificamos expiração na cadeia intermediária do perfil VPN antigo. Estou enviando o pacote atualizado via Intune.',
        FALSE,
        CURRENT_TIMESTAMP - INTERVAL '2' HOUR
    ),
    (
        (SELECT id FROM tickets WHERE code = 'CHM-2026-0001'),
        (SELECT id FROM users WHERE email = 'tecnico@servicedesk.local'),
        '[NOTA INTERNA N2] Verificar no firewall concentrador fw-edge-01 se o túnel IPsec/SSL do pool VLAN-FIN-20 está descartando pacotes MTU > 1380.',
        TRUE,
        CURRENT_TIMESTAMP - INTERVAL '90' MINUTE
    );

-- Auditoria inicial dos chamados
INSERT INTO ticket_audit_logs (ticket_id, changed_by_id, field_name, old_value, new_value, justification, changed_at)
VALUES
    (
        (SELECT id FROM tickets WHERE code = 'CHM-2026-0001'),
        (SELECT id FROM users WHERE email = 'ana.souza@servicedesk.local'),
        'CREATED',
        NULL,
        'ABERTO',
        'Abertura do chamado',
        CURRENT_TIMESTAMP - INTERVAL '3' HOUR
    ),
    (
        (SELECT id FROM tickets WHERE code = 'CHM-2026-0001'),
        (SELECT id FROM users WHERE email = 'tecnico@servicedesk.local'),
        'STATUS',
        'ABERTO',
        'EM_ATENDIMENTO',
        'Início de atendimento técnico N2',
        CURRENT_TIMESTAMP - INTERVAL '2' HOUR
    ),
    (
        (SELECT id FROM tickets WHERE code = 'CHM-2026-0002'),
        (SELECT id FROM users WHERE email = 'ana.souza@servicedesk.local'),
        'CREATED',
        NULL,
        'ABERTO',
        'Abertura do chamado',
        CURRENT_TIMESTAMP - INTERVAL '6' HOUR
    ),
    (
        (SELECT id FROM tickets WHERE code = 'CHM-2026-0002'),
        (SELECT id FROM users WHERE email = 'tecnico@servicedesk.local'),
        'STATUS',
        'ABERTO',
        'EM_ATENDIMENTO',
        'Atendimento iniciado',
        CURRENT_TIMESTAMP - INTERVAL '5' HOUR
    ),
    (
        (SELECT id FROM tickets WHERE code = 'CHM-2026-0002'),
        (SELECT id FROM users WHERE email = 'tecnico@servicedesk.local'),
        'STATUS',
        'EM_ATENDIMENTO',
        'RESOLVIDO',
        'Permissão aplicada no Active Directory',
        CURRENT_TIMESTAMP - INTERVAL '3' HOUR
    ),
    (
        (SELECT id FROM tickets WHERE code = 'CHM-2026-0003'),
        (SELECT id FROM users WHERE email = 'bruno.lima@servicedesk.local'),
        'CREATED',
        NULL,
        'ABERTO',
        'Abertura do chamado',
        CURRENT_TIMESTAMP - INTERVAL '1' HOUR
    );
