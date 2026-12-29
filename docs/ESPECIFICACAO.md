# Especificação Funcional e Técnica — e-look

**Versão:** 1.0 (rascunho para aprovação)
**Data:** 2026-12-29
**Plataforma:** Android (exclusivamente), Flutter + módulo nativo Kotlin
**Objetivo:** Bloquear domínios de propaganda/telemetria no nível do DNS para todo o dispositivo, exibindo em tempo real quais domínios estão sendo requisitados e qual aplicativo os originou.

---

## 1. Contexto e restrições da plataforma Android

O pedido "alterar o DNS do dispositivo" precisa ser traduzido para o que o Android permite a um aplicativo de terceiros (sem root):

| Abordagem | Viável sem root? | Observação |
| --- | --- | --- |
| Alterar `net.dns*` / `Settings.Global` (Private DNS) | **Não** | Propriedades e configurações protegidas pelo sistema; apps comuns não têm permissão. |
| `networkSecurityConfig` com `<dnsConfig>` | Sim, mas **só para o próprio app** | Não afeta outros apps nem o sistema. |
| App assinado como sistema / root (`iptables`, `dnsmasq`) | Sim, mas exige root ou ROM customizada | Fora de escopo para distribuição na Google Play. |
| **`VpnService` local com servidor DNS na interface TUN** | **Sim** | É o mecanismo oficial e suportado; permite fornecer DNS ao sistema inteiro e inspecionar/alterar respostas. |

**Decisão arquitetural (MVP):** usar `VpnService` em modo **DNS-only** (túnel com rota apenas para o endereço do nosso servidor DNS virtual), sem proxy de todo o tráfego IP. Isso dá cobertura global de DNS com baixo consumo de bateria e sem necessidade de implementar uma pilha TCP/IP completa.

### 1.1 Como funciona na prática

1. O usuário concede o consentimento de VPN (`VpnService.prepare()`), obrigatório uma vez por instalação.
2. O `VpnService` sobe em **foreground** com notificação persistente e configura:
   - Endereço virtual, ex.: `10.0.0.1/32` (e opcionalmente IPv6 `fd00:elook::1/128`);
   - Servidor DNS virtual, ex.: `10.0.0.53`;
   - Rota **apenas** `10.0.0.53/32` → todo o tráfego comum continua saindo direto pela rede real; apenas consultas DNS entram na interface TUN.
3. O sistema envia consultas DNS (UDP/53 e TCP/53) de todos os apps para `10.0.0.53`.
4. O e-look lê o pacote da TUN, extrai o nome consultado (QNAME) e consulta o banco local de domínios bloqueados:
   - **Bloqueado:** devolve resposta DNS `NXDOMAIN` (RCODE 3) com `SOA` de autoridade em TTL 0 (sem cache negativo) e flags QR/AA/RD/RA, fazendo o domínio falhar como "site inexistente" com efeito imediato ao alterar a lista.
   - **Permitido:** encaminha a consulta para o resolvedor upstream configurado (DoH/DoT ou UDP/53), usando `VpnService.protect()` no socket para que a consulta de saída não reentre no túnel, e devolve a resposta original ao app chamador.
5. Cada consulta gera um registro no log local com: horário, domínio, tipo de registro, decisão (`BLOQUEADO`/`PERMITIDO`), UID e nome do app (quando identificável), e latência.

> **Importante sobre o que é logado:** a interceptação é DNS, portanto o app vê **nomes de domínio** (ex.: `ads.example.com`), **não URLs completas, caminhos, cabeçalhos nem conteúdo**. Não há inspeção de tráfego HTTP/HTTPS.

### 1.2 Limitações conhecidas (declaração explícita)

- **Apps com DNS próprio embutido** (DoH/DoT para `1.1.1.1`, `8.8.8.8`, `dns.google`, ou conexões diretas por IP) **não passam** pelo DNS do sistema e, portanto, não são filtrados no MVP. Mitigação futura: modo túnel completo (v2) com bloqueio de endpoints DoH/DoT conhecidos.
- **"DNS Privado" do Android em modo estrito** (definido em Configurações → Rede e Internet → DNS Privado → *Hostname do provedor*) pode redirecionar as consultas antes da interface VPN. O app deve detectar/avisar e orientar a manter "Desligado" ou "Automático".
- **Atribuição de app por UID** nem sempre é possível em todas as versões/ROMs (ver §5.3). Quando não identificável, o log exibe "App não identificado" sem inventar dado.
- **Cache DNS do sistema**: após ativar ou alterar a lista, some consultas podem demorar alguns segundos a refletir o bloqueio por causa do cache do `netd`/apps; TTL baixo nas respostas `NXDOMAIN` minimiza o efeito.
- **Não há root, não há alteração persistente de DNS do sistema**: ao parar o e-look ou ao desinstalá-lo, o Android restaura automaticamente o DNS anterior.

---

## 2. Público-alvo e casos de uso

- Usuário Android que deseja reduzir anúncios e rastreamento em apps e navegadores sem root.
- Usuário que quer **transparência**: ver quais domínios seus apps estão consultando.
- Usuário que quer gerenciar sua própria lista de bloqueio (além da lista embutida e, no futuro, da API).

### Histórias de usuário

| ID | História |
| --- | --- |
| US-01 | Como usuário, quero ativar/desativar a proteção com um botão para que todo o DNS do dispositivo passe pelo filtro. |
| US-02 | Como usuário, quero que domínios de propaganda falhem como se não existissem (`NXDOMAIN`). |
| US-03 | Como usuário, quero abrir o **Log** e ver a lista de domínios requisitados, horário, se foram bloqueados e qual app chamou. |
| US-04 | Como usuário, quero filtrar o log por "Bloqueados", "Permitidos", por app ou por texto. |
| US-05 | Como usuário, quero abrir a aba **Sites bloqueados** para consultar, pesquisar, ativar/desativar e adicionar domínios manualmente. |
| US-06 | Como usuário, quero continuar protegido mesmo com o app fechado e após reiniciar o celular (opção configurável). |
| US-07 | Como usuário, quero escolher o resolvedor DNS upstream (padrão: DoH/DoT confiável; customizável). |
| US-08 | Como usuário (v2), quero receber atualizações automáticas da lista de domínios a partir da API do e-look. |

---

## 3. Requisitos funcionais

### 3.1 Proteção / Motor de filtro

| RF | Descrição |
| --- | --- |
| RF-01 | Solicitar consentimento `VpnService` via `VpnService.prepare()` e iniciar/parar o serviço em foreground com notificação persistente. |
| RF-02 | Interceptar consultas DNS UDP/53 e TCP/53 recebidas na interface TUN. |
| RF-03 | Normalizar o domínio consultado: minúsculas, remoção de ponto final, conversão IDNA/Punycode, suporte a domínios Unicode. |
| RF-04 | Casar o domínio com a lista de bloqueio por correspondência exata ou por subdomínio (`*.exemplo.com`), com precedência bem definida: bloqueio explícito > exceção/allowlist > subdomínio. |
| RF-05 | Responder `NXDOMAIN` (RCODE 3) para domínios bloqueados, com `SOA` em TTL 0 (sem cache negativo); manter o formato da resposta compatível com o cliente (mesmo ID, flags QR/AA/RD/RA, pergunta original). |
| RF-06 | Encaminhar domínios permitidos ao upstream configurado, preservando ID, pergunta e tipo; tratar timeouts e falhas com `SERVFAIL` e registro no log. |
| RF-07 | Aplicar alterações na lista (adicionar/remover/importar domínio) **sem reiniciar o VPN** e com efeito imediato nas próximas consultas. |
| RF-08 | Manter funcionamento offline usando exclusivamente a lista embutida no APK. |
| RF-09 | Evitar vazamento de DNS: o socket upstream deve usar `protect()`; se o upstream falhar, não responder com o DNS do sistema de forma silenciosa sem registrar o erro. |
| RF-10 | Opcional (configurável): não registrar domínios permitidos, apenas bloqueados, para maior privacidade. |

### 3.2 Log de requisições

| RF | Descrição |
| --- | --- |
| RF-11 | Registrar cada consulta DNS com: `id`, `timestamp`, `domain`, `qtype`, `action` (`BLOCKED`/`ALLOWED`/`ERROR`), `uid`, `packageName`, `appLabel`, `matchedRule`, `latencyMs`. |
| RF-12 | Exibir botão "Log" na tela principal e organizar **Log** e **Sites bloqueados** como abas da mesma tela (atendendo "pode ser junto"). |
| RF-13 | Exibir lista em tempo real (ou atualização automática) com ordem cronológica decrescente, badge de bloqueio, nome/ícone do app quando disponível. |
| RF-14 | Oferecer filtros: todos / bloqueados / permitidos; busca por domínio ou app; filtro por app; botão "Limpar log". |
| RF-15 | Limitar retenção (padrão: 7 dias ou 5.000 registros, o que vier primeiro) com exclusão automática em background; limite configurável. |
| RF-16 | Opcional: exportar log local (CSV/JSON) via compartilhamento do Android. |

### 3.3 Lista de domínios bloqueados

| RF | Descrição |
| --- | --- |
| RF-17 | Embarcar lista inicial curada de domínios de propaganda/telemetria no APK (formato `hosts` e/ou domínio por linha), versionada e auditável. |
| RF-18 | Exibir aba "Sites bloqueados" com busca, categoria, origem (`EMBUTIDA`, `API`, `USUARIO`), quantidade total e status de ativação por item. |
| RF-19 | Permitir adicionar domínio manualmente, remover domínios do usuário e ativar/desativar regras individuais. |
| RF-20 | Permitir importar lista em formato `hosts` (ex.: `0.0.0.0 ads.exemplo.com`) a partir de arquivo local, com validação e deduplicação. |
| RF-21 | Manter allowlist de exceções (domínios que nunca devem ser bloqueados mesmo que estejam na lista geral). |

### 3.4 Configurações e ciclo de vida

| RF | Descrição |
| --- | --- |
| RF-22 | Selecionar upstream: DoH (HTTPS), DoT (TLS) ou UDP/53; presets (Cloudflare, Quad9, Google) e endereço customizado. |
| RF-23 | Iniciar automaticamente após boot (`RECEIVE_BOOT_COMPLETED`), opção desligada por padrão. |
| RF-24 | Avisar quando o "DNS Privado" do sistema estiver em modo estrito, explicando o conflito e como resolver. |
| RF-25 | Solicitar isenção de otimização de bateria (Doze) para manter o serviço estável, com explicação ao usuário. |
| RF-26 | Interface em português (pt-BR), com estados claros de carregamento, erro e permissão negada. |

### 3.5 Integração com API (versão 2 — escopo futuro, não implementar no MVP)

| RF | Descrição |
| --- | --- |
| RF-27 | Sincronizar lista de domínios a partir de endpoint HTTPS configurável, com `ETag`/`If-None-Match` e atualização incremental (`delta` por versão). |
| RF-28 | Validar integridade/assinatura da resposta (ex.: Ed25519) e fazer troca atômica da lista; em caso de falha, manter a última lista válida (offline-first). |
| RF-29 | Política de sincronização: somente Wi-Fi, manual e/ou periódica via `WorkManager`; configurável. |
| RF-30 | Tela de status da API: última sincronização, versão da lista, quantidade de domínios, erro e botão "Atualizar agora". |

---

## 4. Requisitos não funcionais

| Categoria | Requisito |
| --- | --- |
| **Desempenho** | Latência adicional de resolução < 20 ms (mediana) para domínios permitidos; bloqueio local < 5 ms. Não bloquear a UI thread nem o loop da TUN. |
| **Consumo** | Serviço em foreground leve; sem polling ativo; uso de memória alvo < 60 MB; sem wakelocks desnecessários. |
| **Privacidade** | Logs armazenados **apenas localmente** em diretório privado do app; nenhum domínio ou dado de uso enviado a terceiros sem consentimento explícito; sem telemetria no MVP; política de privacidade clara. |
| **Segurança** | Comunicação com API/DoH/DoT exclusivamente HTTPS/TLS; validação de certificados; assinatura da lista na v2; nenhum dado sensível em logs do sistema (`logcat`). |
| **Confiabilidade** | Sobreviver a troca Wi-Fi ↔ dados móveis, modo avião, bloqueio de tela e reinício; restauração correta do DNS ao parar; sem crash em pacotes DNS malformados ou truncados. |
| **Compatibilidade** | Android 12 (API 31) ou superior; target SDK mais recente estável (API 36+); testado em AOSP e OEMs (Samsung, Xiaomi/MIUI, Motorola). |
| **Acessibilidade** | Contraste adequado, textos escaláveis (sp), content-descriptions, suporte a TalkBack. |
| **Distribuição** | Cumprir a política da Google Play para apps VPN: consentimento explícito, notificação visível, declaração no Play Console, política de privacidade pública e ausência de coleta oculta. |

---

## 5. Arquitetura proposta

### 5.1 Visão geral

```
┌──────────────────────────────────────────────────────────────┐
│                      Flutter (UI / Dart)                     │
│  Home · Log + Bloqueados (abas) · Configurações               │
│  Riverpod + Pigeon (contrato tipado com o nativo)             │
└───────────────────────────┬──────────────────────────────────┘
                            │ Pigeon / MethodChannel + EventChannel
┌───────────────────────────▼──────────────────────────────────┐
│                  Módulo nativo Android (Kotlin)              │
│                                                              │
│  ElookVpnService (VpnService + TUN + foreground)              │
│     ├── DnsCodec        (parse/serialização UDP/TCP 53)        │
│     ├── DnsFilter       (normalização + casamento de regras)   │
│     ├── UpstreamResolver(DoH/DoT/UDP via protect())           │
│     ├── UidResolver     (/proc/net/* → UID → PackageManager)   │
│     └── Room DB         (domínios + log; acessível ao serviço) │
└──────────────────────────────────────────────────────────────┘
```

**Por que o banco fica no nativo (Room)?** O `VpnService` continua rodando mesmo quando a UI Flutter não está aberta; ele precisa ler a lista de bloqueio e gravar o log com baixa latência sem depender do engine Flutter. A UI acessa os mesmos dados via Pigeon/EventChannel.

**Por que DNS-only em vez de túnel completo?** Com rota restrita ao IP do DNS virtual, não é preciso reescrever/encaminhar todo o tráfego TCP/UDP do dispositivo: menos código, menos superfície de bug, menor consumo de bateria e menor risco de quebra de conexões. O custo é não capturar apps que usam DoH/DoT próprio (documentado em §1.2; endereçável na v2).

### 5.2 Modelo de dados

**`DomainRule`**
| Campo | Tipo | Descrição |
| --- | --- | --- |
| `id` | Long (PK) | Identificador |
| `domain` | String (index, unique) | Domínio normalizado (lowercase, IDNA), ex.: `doubleclick.net` |
| `matchType` | Enum | `EXACT`, `SUBDOMAIN` (cobre `*.domain`), `WILDCARD` |
| `category` | Enum/String | `ADS`, `TRACKING`, `TELEMETRY`, `MALWARE`, `CUSTOM` |
| `source` | Enum | `BUILTIN`, `API`, `USER`, `IMPORTED` |
| `isAllowed` | Boolean | `false` = bloqueia; `true` = exceção/allowlist |
| `enabled` | Boolean | Regra ativa |
| `createdAt` / `updatedAt` | Long (epoch ms) | Auditoria |

**`DnsLogEntry`**
| Campo | Tipo | Descrição |
| --- | --- | --- |
| `id` | Long (PK) | Identificador |
| `timestamp` | Long (epoch ms) | Momento da consulta |
| `domain` | String (index) | Domínio consultado normalizado |
| `qtype` | String | `A`, `AAAA`, `CNAME`, `HTTPS`, etc. |
| `action` | Enum | `BLOCKED`, `ALLOWED`, `ERROR` |
| `uid` | Int? | UID do processo originador, se descoberto |
| `packageName` | String? | Pacote Android, se descoberto |
| `appLabel` | String? | Nome legível do app (cacheado) |
| `matchedRuleId` | Long? | Regra que causou o bloqueio/exceção |
| `latencyMs` | Int | Tempo de resposta |
| `detail` | String? | Motivo de erro / informação adicional |

**`SyncState` (v2)** — `lastSyncAt`, `listVersion`, `etag`, `status`, `lastError`.

### 5.3 Atribuição da consulta ao aplicativo (UID)

O pacote recebido na TUN contém apenas endereços IP e portas, não UIDs. Estratégia em camadas:

1. **Mapeamento por porta efêmera:** o socket DNS pertence ao UID do app chamador. Consultar `/proc/net/udp`, `/proc/net/tcp` (e variantes `6`) procurando a porta de origem do pacote e ler o campo `uid`. Converter `uid → packageName` via `PackageManager.getPackagesForUid(uid)` e obter rótulo/ícone via `PackageManager.getApplicationInfo()`. Isso **não exige `QUERY_ALL_PACKAGES`**.
2. **Fallback:** se o acesso a `/proc/net` for restrito (algumas versões Android/ROMs) ou a porta não for encontrada (consulta já expirada), registrar `uid = null` e exibir **"App não identificado"** — nunca atribuir a um app aleatório.
3. **Cache em memória** `porta → (uid, packageName, label)` com TTL curto para reduzir leitura de `/proc`.
4. **Exclusões por app (opcional):** `VpnService.Builder.addDisallowedApplication()` permite excluir apps específicos do túnel; útil para diagnosticar incompatibilidades.

> A atribuição é "melhor esforço" e deve ser testada em cada API alvo durante a Fase 2.

### 5.4 Contrato da API de lista (v2)

```
GET /v1/domains
Headers: If-None-Match: "<etag>"
200 OK
{
  "version": 42,
  "etag": "v42-abc123",
  "updatedAt": "2027-03-01T12:00:00Z",
  "domains": [
    { "domain": "doubleclick.net", "matchType": "SUBDOMAIN", "category": "ADS" }
  ]
}
304 Not Modified

GET /v1/domains/delta?since=41
{
  "version": 42,
  "added": [ ... ],
  "removed": [ "antigo.exemplo.com" ]
}

Header opcional: X-Signature (Ed25519 sobre o corpo canônico)
```

Regras: endpoint configurável em Configurações (desabilitado no MVP), HTTPS obrigatório, validação de esquema/tamanho antes de aplicar,troca atômica em transação Room, rollback automático se a lista ficar vazia ou inválida.

---

## 6. Permissões e declarações Android

| Item | Uso |
| --- | --- |
| `<service>` com `android.permission.BIND_VPN_SERVICE` + intent-filter `android.net.VpnService` | Registro do serviço VPN |
| `VpnService.prepare()` | Consentimento do usuário (não é permissão runtime) |
| `android.permission.INTERNET` | Upstream DNS e API v2 |
| `android.permission.ACCESS_NETWORK_STATE` | Detectar estado da rede / DNS privado |
| `android.permission.POST_NOTIFICATIONS` (API 33+) | Notificação persistente do serviço |
| `android.permission.FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | Serviço em foreground (API 34+ exige tipo declarado: `specialUse` com subtipo `vpn_dns_filter`, justificável na Play Console) |
| `android.permission.RECEIVE_BOOT_COMPLETED` | Auto-start opcional |
| `android.permission.WAKE_LOCK` (se necessário) | Estabilidade do loop TUN |

**Explicitamente evitadas:** `QUERY_ALL_PACKAGES` (restrição de política da Play), `SYSTEM_ALERT_WINDOW`, permissões de root.

O app deve incluir `android:usesCleartextTraffic="false"`, declaração de uso de VPN no Play Console e política de privacidade acessível na UI.

---

## 7. Critérios de aceite (MVP)

1. **AC-01** — Primeiro acesso mostra uma explicação clara e, ao tocar em "Ativar proteção", abre o diálogo de consentimento VPN do Android. Após aceitar, a notificação persistente aparece e o status muda para "Protegido".
2. **AC-02** — Com a proteção ativa, `nslookup` / navegador / app consultando um domínio da lista embutida recebe falha de resolução (`NXDOMAIN`), exibindo "site não encontrado" como se o domínio não existisse.
3. **AC-03** — Domínios não bloqueados (ex.: `example.com`) resolvem normalmente via upstream configurado, com latência aceitável.
4. **AC-04** — O Log exibe as consultas em tempo real, com domínio, horário, decisão e nome do app quando identificável; "App não identificado" quando não houver UID.
5. **AC-05** — A aba "Sites bloqueados" lista os domínios da lista embutida; adicionar `teste-bloqueio.example` bloqueia imediatamente a próxima consulta sem reiniciar o VPN; removê-lo libera a consulta.
6. **AC-06** — Parar a proteção remove a rota/servidor DNS virtual e a conectividade normal é restaurada imediatamente (teste com `dns.google` e navegação).
7. **AC-07** — Trocar Wi-Fi ↔ 4G, ativar/desativar modo avião, bloquear/desbloquear a tela e reiniciar o dispositivo (com auto-start habilitado) não geram crash nem vazamento persistente de DNS.
8. **AC-08** — Funciona sem internet para o bloqueio local (lista embutida); consultas permitidas falham com `ERROR` registrado quando não há upstream disponível.
9. **AC-09** — Limpar log e aplicar retenção máxima funcionam sem degradar o serviço.
10. **AC-10** — `flutter analyze`, testes unitários Dart e testes JVM/Kotlin passam; build de release assinado gerado.

---

## 8. Glossário

| Termo | Significado |
| --- | --- |
| **TUN** | Interface virtual de rede usada pelo `VpnService` para receber/enviar pacotes IP. |
| **NXDOMAIN** | Código DNS `RCODE=3`: "domínio não existe". |
| **QNAME / QTYPE** | Nome e tipo de registro da pergunta DNS (ex.: `ads.foo.com`, `A`). |
| **Upstream** | Resolvedor DNS ao qual consultas permitidas são encaminhadas. |
| **DoH / DoT** | DNS over HTTPS / DNS over TLS. |
| **UID** | Identificador do processo/usuário Android dono do socket. |
| **DNS-only VPN** | VPN que roteia apenas o tráfego destinado ao servidor DNS virtual. |
