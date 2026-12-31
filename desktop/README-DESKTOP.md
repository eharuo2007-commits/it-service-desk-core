# IT Service Desk Core — Desktop Windows (Tauri v2)

Esta pasta empacota o painel do **`it-service-desk-core`** em um executável nativo Windows (`.exe` / instalador NSIS/MSI) usando **Tauri v2 + WebView2**, sem depender de navegador externo.

## Como funciona
- Ao abrir o aplicativo desktop, o launcher em `src-tauri/src/lib.rs`:
  1. Verifica se já existe um servidor respondendo em `127.0.0.1:8080`.
  2. Se não houver, procura automaticamente o arquivo `it-service-desk-core.jar` (ou `resources/it-service-desk-core.jar`, ou `../target/it-service-desk-core-1.0.0.jar` em dev) e inicia o backend Spring Boot em segundo plano com **`--spring.profiles.active=desktop`** (sem janela de console extra).
  3. O perfil **`desktop`** persiste todos os chamados, usuários, auditoria e histórico de chat em arquivo H2 local (**`./data/servicedesk.mv.db`** na mesma pasta do `.jar`/`.exe`), mantendo os dados entre fechamentos.
  4. **Bandeja do Sistema (*System Tray*):** ao fechar a janela no botão `X`, o app continua ativo na bandeja do Windows (com notificação nativa avisando na primeira vez). Para encerrar totalmente o app e o backend Java, clique com o botão direito no ícone da bandeja e escolha **Sair completamente**.
- A tela inicial (`ui/index.html`) verifica o servidor configurado (padrão `http://localhost:8080`, editável para servidores corporativos remotos com PostgreSQL) e redireciona a janela WebView2 diretamente para o painel completo (preservando REST, JWT, Swagger, chat WebSocket STOMP e notificações nativas).

---

## Passo 1 — Instalar pré-requisitos no Windows (apenas uma vez)

### 1.1. Microsoft C++ Build Tools (Visual Studio Build Tools)
Baixe em https://visualstudio.microsoft.com/visual-cpp-build-tools/ e marque a carga de trabalho:
- **Desenvolvimento para desktop com C++** (*Desktop development with C++*)

Ou via `winget` no PowerShell (Administrador):
```powershell
winget install Microsoft.VisualStudio.2022.BuildTools --override "--passive --wait --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended"
```

### 1.2. Rust (`rustup`)
Baixe em https://rustup.rs/ ou instale via `winget`:
```powershell
winget install Rustlang.Rustup
```
Após instalar, **feche e reabra** o PowerShell e confirme:
```powershell
rustc --version
cargo --version
```

*(O Microsoft Edge WebView2 já vem instalado no Windows 10/11.)*

---

## Passo 2 — Instalar o CLI do Tauri e gerar o `.exe`

```powershell
cd c:\Users\enzos\Downloads\Sys_chamados\it-service-desk-core\desktop
npm install
npm run tauri:build
```

Os artefatos serão gerados em:
- **Executável direto:** `desktop\src-tauri\target\release\it-service-desk-core-desktop.exe`
- **Instaladores:** `desktop\src-tauri\target\release\bundle\nsis\` e `...\bundle\msi\`

### Modo desenvolvimento (janela ao vivo)
```powershell
cd c:\Users\enzos\Downloads\Sys_chamados\it-service-desk-core\desktop
npm run tauri:dev
```

---

## Passo 3 — Empacotar em modo Standalone (opcional)

Para que o `.exe` suba o backend localmente sem servidor externo:
1. Gere o JAR do Spring Boot na raiz do projeto:
   ```powershell
   cd c:\Users\enzos\Downloads\Sys_chamados\it-service-desk-core
   .\mvnw.cmd clean package -DskipTests
   ```
2. Copie `target\it-service-desk-core-1.0.0.jar` para a mesma pasta do `.exe` (ou `resources\it-service-desk-core.jar`), mantendo Java 17+ disponível na máquina.
   - Para uso **corporativo multiusuário**, não precisa copiar o `.jar`: basta abrir o `.exe` e informar a URL do servidor central (ex.: `https://servicedesk.empresa.local`).
