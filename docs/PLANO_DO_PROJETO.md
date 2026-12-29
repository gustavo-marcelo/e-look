# Plano do Projeto — e-look

**Versão:** 1.0 (acompanha `docs/ESPECIFICACAO.md`)
**Data:** 2026-12-29
**Status:** Em finalização (Fases 0–3 concluídas; Fase 4 implementada e parcialmente validada em dispositivo físico — ver `docs/RELATORIO_FASE4.md`; Fase 5/v2 futura)

---

## 1. Objetivo e escopo

Construir o **e-look**, aplicativo Flutter exclusivo para Android que atua como filtro DNS local (via `VpnService`, sem root), bloqueando domínios de propaganda com resposta `NXDOMAIN` e exibindo log em tempo real das consultas e dos aplicativos que as originaram.

**Incluído na v1 (MVP):** motor VPN/DNS, lista embutida de domínios, log local com atribuição de app (melhor esforço), telas Home + Log/Bloqueados + Configurações, importação/edição de regras, upstream configurável.

**Diferido para a v2:** sincronização com API remota de domínios (contrato já previsto na especificação §5.4), modo túnel completo para capturar DoH/DoT embutido em apps, exportação avançada, traduções adicionais.

---

## 2. Stack e decisões técnicas

| Camada | Escolha | Justificativa |
| --- | --- | --- |
| UI | Flutter (Dart 3), Android-only | Pedido do usuário; uma única base de código para UI |
| Estado | Riverpod + `flutter_riverpod` | Simples, testável, sem boilerplate |
| Navegação | NavigationBar com abas (`Home`, `Log / Bloqueados`, `Configurações`) | Acesso direto aos botões pedidos |
| Ponte nativa | **Pigeon** (geração de código tipada) | Contrato seguro entre Dart e Kotlin para comandos e stream de eventos |
| Serviço VPN | Kotlin + `android.net.VpnService` | API oficial; rota DNS-only (§1 da especificação) |
| Parsing DNS | Implementação própria enxuta em Kotlin (ou biblioteca leve, ex.: `dnsjava` em modo core) | Pacote DNS é simples; evitar dependências pesadas e licenças conflitantes |
| Banco de dados | **Room** no módulo nativo | O `VpnService` roda independentemente da UI e precisa de acesso direto e rápido |
| Upstream | OkHttp (DoH) + `SSLSocket`/`DTLS`-like TLS (DoT) + `DatagramSocket` (UDP) com `protect()` | Suporte a DoH/DoT/UDP; socket protegido não reentra na VPN |
| Async nativo | Coroutines + Dispatchers.IO | Loop da TUN fora da main thread |
| Testes | `flutter_test`, `integration_test`, JUnit4/JUnit5 (JVM), testes instrumentados Android | Cobertura das regras de filtro e do ciclo de vida |
| Min / Target SDK | minSdk 31 (Android 12), targetSdk mais recente estável | Conforme definição do projeto: Android 12 ou superior |
| Idioma | pt-BR (`flutter_localizations`) | Público-alvo |

### Decisões confirmadas (29/12/2026)

1. **Abordagem VPN sem root (DNS-only)** aprovada.
2. **Lista inicial:** StevenBlack/hosts variante padrão (`adware + malware`, sem extensões), ~85.523 domínios, MIT agregador com fontes atribuídas em `assets/blocklist/ATTRIBUTION.md` (inclui fontes não comerciais — ver aviso de licença).
3. **Upstream padrão:** DoH Cloudflare `https://1.1.1.1/dns-query`, configurável para DoT/UDP e outros presets.
4. **Log de domínios permitidos:** habilitado por padrão, com opção de desligar por privacidade.
5. **Retenção do log:** 7 dias ou 5.000 registros (o que vier primeiro), configurável.
6. **Auto-start após boot:** desligado por padrão.

---

## 3. Estrutura de diretórios planejada

```
e-look/
├── docs/
│   ├── ideia.md                 # (existente, preservado)
│   ├── ESPECIFICACAO.md
│   └── PLANO_DO_PROJETO.md
├── android/app/src/main/
│   ├── AndroidManifest.xml
│   └── kotlin/ai/espalha/elook/
│       ├── ElookApplication.kt
│       ├── ElookVpnService.kt          # VpnService, TUN, notificação, ciclo de vida
│       ├── vpn/
│       │   ├── TunPacket.kt            # leitura/escrita de pacotes IPv4/IPv6
│       │   ├── VpnConfig.kt            # endereços, rotas, DNS virtual
│       │   └── PrivateDnsDetector.kt   # aviso de DNS privado estrito
│       ├── dns/
│       │   ├── DnsMessage.kt           # parser/serializador (UDP e TCP 53)
│       │   ├── DnsFilterEngine.kt      # normalização IDNA + casamento de regras
│       │   ├── NxDomainBuilder.kt      # resposta RCODE=3 com TTL baixo
│       │   └── UpstreamResolver.kt     # DoH / DoT / UDP + protect()
│       ├── attribution/
│       │   └── UidResolver.kt          # /proc/net/* + PackageManager + cache
│       ├── data/
│       │   ├── ElookDatabase.kt        # Room
│       │   ├── DomainRuleDao.kt
│       │   ├── DnsLogDao.kt
│       │   ├── BlocklistImporter.kt    # formato hosts / domínio por linha
│       │   └── Preferences.kt          # SharedPreferences / DataStore
│       └── bridge/
│           ├── ElookApi.kt             # implementação Pigeon
│           └── LogEventSink.kt         # EventChannel / stream Pigeon
├── lib/
│   ├── main.dart
│   ├── app.dart
│   ├── core/                           # tema, constantes, DI, formatação
│   ├── data/                           # repositórios, clients (API v2 na v1 só stub)
│   ├── domain/                         # entidades, normalização de domínio
│   └── presentation/
│       ├── home/                       # status + botão Ativar/Parar + resumo
│       ├── log/                        # abas: Log de requisições / Sites bloqueados
│       ├── settings/                   # upstream, retenção, boot, privacidade
│       └── widgets/
├── assets/blocklist/hosts-stevenblack.txt  # lista inicial StevenBlack (MIT) + licença/atribuição
├── pigeons/elook_api.dart              # contrato Pigeon (fonte da verdade)
├── test/                               # testes Dart
├── android/app/src/test/               # testes JVM Kotlin
└── integration_test/                   # testes de UI no dispositivo
```

---

## 4. Fases, entregas e definição de "pronto"

Estimativas em semanas de trabalho (ajustáveis após confirmação das decisões acima).

### Fase 0 — Fundação (≈ 2–3 dias)

**Tarefas**
- Criar projeto Flutter (`flutter create --platforms=android`); configurar `applicationId=ai.espalha.elook`, `minSdk=31` (Android 12), `targetSdk` atual, `usesCleartextTraffic=false`, tema e ícone.
- Configurar `AndroidManifest.xml` com `VpnService`, permissões e declarações de foreground service.
- Definir e gerar o contrato **Pigeon** (`pigeons/elook_api.dart`) com: `startProtection()`, `stopProtection()`, `getStatus()`, `getLogs(filter)`, `clearLogs()`, `getDomains()`, `addDomain()`, `removeDomain()`, `setDomainEnabled()`, `importHosts()`, `getSettings()`, `setSettings()`, `watchLogs()` (stream), `watchStatus()` (stream).
- Estruturar pastas, DI (Riverpod), tema pt-BR, pipeline de análise (`flutter analyze`, `ktlint` ou `detekt` se adotado), CI simples (build + testes).

**Pronto quando:** app abre no emulador, mostra tela base sem erros, contrato Pigeon gera código Dart + Kotlin e compila.

---

### Fase 1 — Motor VPN + DNS (≈ 1–2 semanas) — *núcleo técnico*

**Tarefas**
1. `ElookVpnService`: `onStartCommand`, `VpnService.prepare()`, `Builder` com endereço/rota/DNS virtual (IPv4; IPv6 opcional), notificação persistente com status e contador de bloqueios, `onDestroy` limpo, tratamento de `onRevoke()` (usuário revoga VPN nas configurações).
2. `TunPacket`: leitura de datagramas IP, validação de cabeçalho IPv4 (e IPv6), extração de UDP/TCP e portas 53, construção do pacote de resposta com IP/porta de origem trocados e checksums corretos.
3. `DnsMessage`: parser/serializador de mensagens DNS (header, pergunta, resposta, compressão de nomes para permitir respostas upstream: preservar offset/bytes da pergunta; suporte a TCP 53 com prefixo de 2 bytes).
4. `NxDomainBuilder`: montar resposta `NXDOMAIN` com o mesmo ID/flags/pergunta (QR/AA/RD/RA) e `SOA` em TTL 0 para efeito imediato.
5. `UpstreamResolver`: encaminhar via `protect()` para DoH (padrão), DoT e UDP/53; timeout configurável (~3 s), `SERVFAIL` em falha, métrica de latência.
6. `DnsFilterEngine`: carregar regras do Room em cache em memória (mapa + sufixos), normalização IDNA/minúsculas, precedência exata > allowlist > subdomínio, atualização incremental sem reiniciar o VPN.
7. `PrivateDnsDetector` e aviso de DNS privado estrito; tratamento de modo avião/troca de rede (reabrir sockets upstream quando necessário).

**Entregas:** serviço funcional com lista de teste embutida; bloqueio e liberação mensuráveis via `nslookup`/`dig`.

**Pronto quando:** AC-01, AC-02, AC-03, AC-06 e AC-08 passam em dispositivo físico; pacotes malformados não derrubam o serviço; sem vazamento de DNS (consultas permitidas saem protegidas pelo `protect()`).

---

### Fase 2 — Persistência, lista e atribuição de app (≈ 1 semana) — *implementada*

> **Implementação:** Room 2.8.5 (`ElookDatabase`, `DomainRuleDao`, `DnsLogDao`), `ElookRepository`, `Preferences` (SharedPreferences), `BlocklistImporter` + `assets/blocklist/hosts-stevenblack.txt` (85.523 domínios, seed transacional versionado), `UidResolver` (`/proc/net/{udp,tcp,udp6,tcp6}` → UID → `PackageManager`, cache 2 s, fallback "App não identificado"), log assíncrono no `VpnService` com flag de privacidade e limpeza por retenção (7 dias / 5.000), ponte Pigeon completa, `BootReceiver` condicionado a `autoStartOnBoot` (desligado por padrão). Importação por arquivo via SAF (`pickHostsFile`) concluída na Fase 3; falta a validação em dispositivo físico.

**Tarefas**
- Room: entidades `DomainRule`, `DnsLogEntry`, DAOs com índices e paginação (`PagingSource` ou consulta com limite), migrações versionadas, limpeza automática por retenção.
- `BlocklistImporter`: lista inicial `assets/blocklist/domains.txt` carregada na primeira execução (versionada por `BUILTIN_v1`), parser de formato `hosts`, validação de domínio (rejeitar IPs, espaços, curingas inválidos), deduplicação, importação por arquivo via `ActivityResultContracts` (SAF).
- `UidResolver`: leitura de `/proc/net/udp`, `/proc/net/tcp` (e `6`), casamento por porta de origem → UID → `PackageManager.getPackagesForUid()` → rótulo/ícone; cache com TTL; fallback "App não identificado"; testes em API 31, 33, 34, 35, 36 e pelo menos uma ROM OEM.
- Escrita do log no serviço (batch assíncrono para não bloquear o loop DNS) com `action`, `uid`, `packageName`, `appLabel`, `matchedRuleId`, `latencyMs`; flag de privacidade para registrar ou não domínios permitidos.
- Ponte Pigeon completa + stream de novos registros para a UI (throttled, ex.: 200 ms).

**Pronto quando:** AC-04, AC-05 e AC-09 passam; atribuição de app verificada em pelo menos 2 fabricantes; log sobrevive a fechamento/reabertura do app; regras editadas têm efeito imediato.

---

### Fase 3 — Interface do usuário (≈ 1 semana) — *implementada*

> **Implementação:** `HomeScreen` (estado da proteção, botão grande, atalhos para Log/Bloqueados, resumo com contadores persistidos e total de domínios, avisos de DNS Privado estrito, VPN revogada, erro e otimização de bateria com ação de isenção), `LogBlocosScreen` com abas: *Log de requisições* (tempo real via stream, filtros Todos/Bloqueados/Permitidos, busca com debounce, filtro por app, pausar/retomar, limpar com confirmação, detalhe em bottom sheet com permitir/bloquear domínio, filtrar por app e copiar) e *Sites bloqueados* (contadores por origem/status, busca, filtros de status e origem, paginação "Carregar mais", switch por regra, adicionar domínio com correspondência/exceção, remover regra do usuário/importada, importar hosts via SAF nativo `pickHostsFile`). `SettingsScreen` (upstream DoH/DoT/UDP com presets e endpoint customizado, log de permitidos, retenção/máximo, auto-start no boot, isenção de bateria, diagnóstico de resolução bloqueado/permitido, seção v2/API e sobre). Permissão `POST_NOTIFICATIONS` solicitada ao ativar a proteção (Android 13+). Testes: 19 Dart/widget com `FakeElookApi` em memória + 36 JVM. *Validação em dispositivo físico pendente.*

**Tarefas**
- **Home:** status (Protegido / Desligado / Aguardando consentimento / Erro), botão grande "Ativar proteção" / "Parar proteção", cartões de resumo (consultas hoje, bloqueios hoje, upstream ativo), avisos (DNS privado, VPN revogada, otimização de bateria), explicação simples de privacidade.
- **Tela Log / Bloqueados (aba única com dois botões de acesso rápido na Home e NavigationBar):**
  - Aba *Log*: lista em tempo real com horário, domínio, badge `BLOQUEADO`/`PERMITIDO`/`ERRO`, ícone+nome do app, filtros (Todos / Bloqueados / Permitidos), busca, filtro por app, pausar/retomar, limpar log, detalhe da consulta em bottom sheet.
  - Aba *Sites bloqueados*: busca, contagem, filtro por origem/categoria, switch por regra, botão "Adicionar domínio", "Importar hosts", remover regra do usuário, indicador de origem (`Embutida`, `Usuário`, `Importada`).
- **Configurações:** upstream (DoH/DoT/UDP + presets + custom), log de permitidos, retenção, auto-start no boot, isenção de bateria, sobre/política de privacidade, botão de diagnóstico (teste de resolução bloqueada/permitida).
- Empty states, loading, tratamento de permissão negada (incluindo `POST_NOTIFICATIONS`), acessibilidade e formatação pt-BR.

**Pronto quando:** fluxos US-01 a US-07 navegáveis sem erros; UI responsiva a rotação e tamanhos de fonte; `flutter analyze` limpo; golden/oportunistic widget tests dos fluxos principais.

---

### Fase 4 — Robustez, testes e preparação de release (≈ 1 semana) — *implementada; validação em andamento*

> **Implementação:** `NetworkCallback` no serviço para descartar conexões do upstream ao trocar de rede; `UpstreamResolver.resetConnections()`; fuzz de robustez no parser DNS e em pacotes IPv4/UDP/TCP (`RobustnessTest`, 40 testes JVM); 2 testes instrumentados (`androidTest`: asset StevenBlack e DAOs Room em memória); R8 + shrink de recursos com `proguard-rules.pro`; assinatura de release via `android/key.properties` (com fallback para debug) e artefatos `app-release.aab`/`app-release.apk` gerados e verificados; `allowBackup=false`; auditoria de privacidade sem domínios em `logcat` e sem SDKs de coleta; documentação `RELATORIO_FASE4.md`, `POLITICA_PRIVACIDADE.md`, `ASSINATURA_RELEASE.md`, `CHECKLIST_PLAY.md`; CI com formatação e build de AAB release. **Pendente:** executar testes instrumentados no aparelho, confirmar parada/regras no dispositivo e completar a matriz de APIs/OEMs, modo avião/reboot/soak de 30 min e keystore definitiva.

**Tarefas**
- Matriz de testes em dispositivos/emuladores: Android 12, 13, 14, 15, 16 (API 31–36); Samsung, Xiaomi, Motorola; Wi-Fi, 4G, Wi-Fi+4G, modo avião, VPN revogada externamente, reinício, bateria otimizada/não otimizada, app em background por longo período.
- Testes automatizados:
  - Dart: normalização de domínios, formatação, filtros de log, repositórios (com fakes).
  - Kotlin/JVM: parser DNS (incluindo compressão, fragmentos, perguntas malformadas), casamento de regras/IDNA, resposta NXDOMAIN, parser `/proc/net`, importador `hosts`.
  - Instrumentados: `VpnService.prepare()` → iniciar → consulta bloqueada/permitida → parar (usando `Instrumentation`/shell `am` e comandos DNS no dispositivo).
- Verificação de vazamento de DNS e de latência; ajustes de pool/timeout.
- Auditoria de privacidade: nenhum domínio em `logcat`, nenhuma requisição de rede não autorizada, política de privacidade.
- Checklist Google Play: declaração de VPN, formulário de dados/política, capturas de tela, descrição, ícone, build assinado (upload keystore), `bundle` de release, ofuscação/R8 configurada com keep rules para Pigeon/Room.

**Pronto quando:** todos os AC-01..AC-10 validados; zero crashes em teste de estabilidade de 30 min; bundle assinado gerado e instalável.

---

### Fase 5 — API de domínios (versão 2, futura)

**Tarefas (a iniciar quando a API estiver disponível)**
- Contrato HTTP conforme especificação §5.4 (`GET /v1/domains`, `If-None-Match`, `delta`, assinatura Ed25519).
- Cliente HTTP no nativo (ou via WorkManager + ponte Pigeon), com validação de esquema, tamanho máximo e atomicidade da troca de lista.
- Configurações de endpoint, modo de sincronização (Wi-Fi/manual/periódico), status/versão da lista e rollback offline-first.
- Testes de contrato com mock server, cenários de 304, delta inconsistente, assinatura inválida e ausência de rede.

---

## 5. Matriz de riscos

| Risco | Impacto | Mitigação |
| --- | --- | --- |
| DNS Privado estrito do sistema sobrepõe o VPN | Alto — filtro parece não funcionar | Detectar e avisar na Home; instruir a usar "Desligado"/"Automático"; considerar túnel completo na v2 |
| Apps com DoH/DoT próprio ou conexão direta por IP burlam o filtro | Médio | Documentar claramente; v2 com túnel completo + bloqueio de endpoints conhecidos |
| `/proc/net` restrito em algumas ROMs/APIs | Médio — perde nome do app | Fallback "App não identificado"; testar matriz de dispositivos; avaliar inclusão/exclusão por app via `Builder` |
| Otimização de bateria (Doze / OEM) mata o serviço | Alto — proteção cai sem aviso | Foreground service + notificação persistente + pedido de isenção + `onRevoke()`/restart handler + aviso de status |
| Corrupção de pacotes DNS / loop de encaminhamento | Alto — perda de conectividade | `protect()` obrigatório no upstream, validação rigorosa de pacotes, timeouts, `SERVFAIL` controlado, testes fuzz no parser |
| Lista muito grande degrade memória/latência | Médio | Cache indexado por sufixo, carregamento assíncrono, limite/compactação, benchmarks na Fase 1 |
| Rejeição na Google Play (política VPN) | Alto — bloqueio de publicação | Consentimento explícito, notificação visível, política de privacidade, sem telemetria oculta, declaração completa |
| Cache DNS do sistema atrasa aplicação de nova regra | Baixo | TTL baixo no `NXDOMAIN`; aviso de "pode levar alguns segundos"; documentação no app |

---

## 6. Entregáveis e marcos

| Marco | Entregável |
| --- | --- |
| M0 | Projeto Flutter/Android configurado + contrato Pigeon + CI |
| M1 | `VpnService` com bloqueio `NXDOMAIN` e upstream funcional (demo técnica) |
| M2 | Room + lista embutida + log com atribuição de app |
| M3 | UI completa (Home, Log/Bloqueados, Configurações) |
| M4 | Build de release assinado + relatório de testes/estabilidade |
| M5 (v2) | Cliente da API + sincronização assinada com rollback |

---

## 7. Convenções de trabalho

- Commits em português ou inglês, consistentes, com escopo (`feat(vpn): ...`, `fix(dns): ...`); repositório Git inicializado na raiz do projeto com `.gitignore` para Flutter/Android e **sem** keystores ou credenciais versionados.
- Código nativo formatado com `ktfmt`/`detekt`; Dart com `dart format` + `flutter analyze` sem warnings.
- Toda mudança no formato DNS ou rotas VPN exige teste em dispositivo físico antes de marcar como concluída.
- Nenhuma dependência ou lista de domínios adicionada sem conferir licença compatível com a distribuição pretendida.
- Documentação de decisões técnicas relevantes em `docs/` (ADRs curtas se necessário).
