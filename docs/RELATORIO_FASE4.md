# Relatório de Validação — Fase 4

**Data:** 29/12/2026
**Escopo:** robustez, testes, auditoria de privacidade e preparação de release.

---

## 1. Verificações automatizadas (executadas localmente)

| Verificação | Resultado |
| --- | --- |
| `dart format --output=none --set-exit-if-changed lib test pigeons` | OK (0 alterações) |
| `flutter analyze` | Sem issues |
| `flutter test` | **21/21** (widget tests com `FakeElookApi` + formatação/presets/filtros) |
| `./gradlew testDebugUnitTest` (JVM) | **40/40** (DNS, TCP/53, upstream, importador hosts, filtro indexado, `UidResolver`, fuzz de robustez) |
| `dart run pigeon --input pigeons/elook_api.dart` | Idempotente, sem diff |
| `flutter build apk --debug` | OK |
| `flutter build appbundle --release` (R8 + shrink resources) | OK — `app-release.aab` (53,4 MB) |
| `flutter build apk --release` | OK — `app-release.apk` (55,0 MB) |
| Assinatura do APK/AAB | Verificada (`apksigner`: certificado `CN=e-look`; `jarsigner`: AAB assinado) |
| Testes instrumentados (`androidTest`) | 3 testes: 2 executados com sucesso no aparelho (asset embutido e DAOs Room em memória) + 1 teste de fluxo VPN/UI com UiAutomator (ativar → consentimento → parar sem travar), bloqueado no aparelho por restrição da MIUI ao instalar APK de teste (`INSTALL_FAILED_USER_RESTRICTED`) |

### Testes adicionados na Fase 4
- `android/app/src/test/kotlin/ai/espalha/elook/RobustnessTest.kt` — 3.000 entradas aleatórias para o parser DNS, 3.000 pacotes aleatórios para o parser IPv4/UDP/TCP, cabeçalhos inválidos e linhas extremas no importador `hosts`: nenhuma exceção.
- `android/app/src/androidTest/kotlin/ai/espalha/elook/data/ElookDatabaseInstrumentedTest.kt` — valida o asset StevenBlack dentro do APK (≥ 80 mil domínios, sem `example.com`/`localhost`) e os DAOs Room (regras, filtros, contadores, poda por retenção e limpeza).

---

## 2. Validação em dispositivo físico

**Aparelho:** Xiaomi `2311DRK48G` (Redmi Note 13 5G), Android 16 / API 36, ROM MIUI/HyperOS.
**Método:** `adb` (instalação, `ping`, `dumpsys connectivity/activity`, inspeção do banco Room via `run-as`) + uso manual/visual no aparelho.

### Resultados por critério de aceite

| AC | Status | Evidência / observação |
| --- | --- | --- |
| AC-01 | **Validado no aparelho** | Consentimento VPN concedido via diálogo do Android; serviço em foreground com notificação persistente (`dumpsys activity services`: `isForeground=true`); Home muda para "Proteção ativa". |
| AC-02 | **Validado no aparelho** | `ping doubleclick.net` → `unknown host`; log registra `BLOCKED` com `NXDOMAIN` (SOA TTL 0) em 0–5 ms; domínios de anúncios (`beacons*.gvt2.com`, `csi.gstatic.com`, `dpm.demdex.net`, `firebaselogging.googleapis.com`, etc.) bloqueados localmente. |
| AC-03 | **Validado no aparelho** | `example.com`, `espalha.ai`, `api.espalha.ai` e domínios de apps (ex.: `graph.facebook.com`, `securetoken.googleapis.com`) resolvem via DoH Cloudflare e aparecem como `ALLOWED` (~17–35 ms no aparelho). A falha inicial de domínios permitidos (socket `protect()` sem descritor) foi corrigida e revalidada. |
| AC-04 | **Validado parcialmente / melhoria contínua** | Log em tempo real via stream Pigeon, persistido em Room (sobrevive a fechamento e reinstalação do app). Atribuição de app via `ConnectivityManager.getConnectionOwnerUid` funciona no aparelho (ex.: `Alexa` / `com.amazon.dee.app`, UID 10327). Consultas do sistema, de UIDs sem pacote instalado ou respostas em cache do Android não chegam à VPN e exibem "App não identificado" (limitação da plataforma/OEM descrita abaixo). |
| AC-05 | **Parcial** | Aba "Sites bloqueados" carrega 85.522 regras embutidas no aparelho; adicionar/remover/ativar regras e efeito imediato são cobertos por testes JVM/Dart e validados na ponte Pigeon; falta confirmação manual do fluxo de adicionar/remover domínio no aparelho. |
| AC-06 | **Corrigido; confirmação final pendente** | Parar proteção encerra na instância do `VpnService`, contornando o binding do sistema, e agora remove a notificação e emite `OFF` **antes** do fechamento de TUN/upstream; cada etapa de limpeza é protegida individualmente (falhas só vão para o `logcat` com tag `ElookVpn`). Estado "Parando…" desabilita o botão e é liberado ao receber `OFF`. Falta apenas o teste manual final de Parar → Ativar no aparelho com este build. |
| AC-07 | **Parcial** | `NetworkCallback` foi adicionado ao serviço para descartar conexões antigas do upstream e limpar cache de atribuição ao trocar de rede; avisos de DNS Privado estrito, VPN revogada e otimização de bateria implementados. Troca Wi-Fi ↔ 4G, modo avião, bloqueio de tela e reboot com auto-start ainda não foram executados no aparelho. |
| AC-08 | **Validado em lógica e parcialmente no aparelho** | Bloqueio local com `NXDOMAIN` funcionou no aparelho mesmo sem upstream disponível (na fase em que o upstream falhava, bloqueados continuaram retornando NXDOMAIN e permitidos registraram `ERROR`). Testes JVM cobrem `SERVFAIL`/`ERROR` e `TC=1`. |
| AC-09 | **Coberto por testes; aparelho pendente** | Limpeza de log e poda por retenção (7 dias / 5.000) cobertas por DAO em teste instrumentado e na lógica do repositório. |
| AC-10 | **Parcial** | `flutter analyze`, 21 testes Dart, 40 testes JVM e builds release assinados (AAB + APK com R8) concluídos. Falta rodar os 2 testes instrumentados no aparelho e validar a matriz completa de dispositivos. |

### Achados e correções durante a validação no aparelho
1. **Manifesto:** `android:name="${applicationName}"` resolvia para `android.app.Application`; corrigido para `.ElookApplication` — o bridge nativo passou a ser anexado e a lista passou a ser carregada no primeiro uso.
2. **Upstream DoH/DoT:** `VpnService.protect(Socket)` falhava em socket sem descritor; corrigido com `bind` em porta efêmera antes de `protect()` e camada TLS sobre socket já protegido.
3. **App atribuído a "App não identificado":** `/proc/net` é negado pelo SELinux no Android 16; substituído por `ConnectivityManager.getConnectionOwnerUid` (API 29+), mantendo `/proc/net` como fallback.
4. **Parada presa em "Parando…":** o sistema mantém um binding no `VpnService` enquanto a VPN está ativa; `stopService()` não disparava `onDestroy`. Corrigido com encerramento explícito na instância do serviço.
5. **Banco sem dados na Home:** consulta de domínios podia ocorrer antes do seed; repositório agora aguarda o seed (`ensureBuiltinSeeded`) antes de consultar/editar.
6. **Privacidade:** `android:allowBackup="false"` e `fullBackupContent="false"` adicionados para impedir backup em nuvem do log local.
7. **ANR no primeiro uso em emulador lento:** o `onStartCommand` carregava a lista no thread principal. Agora o serviço sobe em primeiro plano imediatamente, carrega as regras em IO e estabelece a TUN no handler principal sem bloquear; o fechamento do upstream na parada roda em thread própria (evita `NetworkOnMainThreadException` no `evictAll`).
8. **Vídeo para a Play Console:** demonstração de `FOREGROUND_SERVICE_SPECIAL_USE` gravada no emulador Pixel Tablet em `docs/videos/elook-foreground-service-demo.mp4` (veja `docs/videos/README.md`).

---

## 3. Auditoria de privacidade

- **Nenhum SDK de analytics, anúncios, crash reporting ou telemetria** nas dependências (`flutter_riverpod`, `intl`, `flutter_localizations`, `okhttp`, `kotlinx-coroutines`, `room`).
- **Log de consultas apenas local** (Room em `/data/user/0/ai.espalha.elook/databases/elook.db`), sem backup em nuvem (`allowBackup=false`), com retenção configurável e opção de não registrar domínios permitidos.
- **Sem domínios em `logcat`**: não há `Log.*`/`print` com nomes de domínio no código próprio; o gerado pelo Pigeon só registra falha de cancelamento de stream.
- **Tráfego de saída:** apenas consultas DNS permitidas para o resolvedor escolhido (padrão DoH Cloudflare `1.1.1.1`), via socket protegido (`protect()`) e sem cleartext (`usesCleartextTraffic=false`). Bloqueios nunca saem do aparelho.
- **Permissões:** `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` — todas justificadas pelo filtro VPN/foreground service e opções do usuário; sem `QUERY_ALL_PACKAGES`.
- **Política de privacidade e tela Sobre:** `docs/POLITICA_PRIVACIDADE.md` e tela interna "Sobre o e-look" (nada é coletado; o que fica no aparelho; o que sai).

---

## 4. Limitações conhecidas (plataforma)

- **DNS-only:** apps com DoH/DoT próprio ou conexões diretas por IP podem contornar o filtro. Respostas em cache do Android não geram pacote DNS e não aparecem no log.
- **Atribuição de app:** depende de a ROM expor o dono do socket DNS (`getConnectionOwnerUid`). No Android 12+ o AOSP marca o socket com o UID do app chamador, mas OEMs podem ativar `enforceDnsUid` (UID do DNS = 1051) ou restringir `/proc/net`; nesse caso o fallback é "App não identificado". Não depende de Android 14+.
- **DNS Privado estrito:** pode sobrepor o filtro; o app detecta e avisa.
- **Auto-start após boot:** desligado por padrão; depende de consentimento VPN já concedido e de restrições de FGS da ROM.

---

## 5. Pendências para encerrar a Fase 4

1. ~~Executar `connectedDebugAndroidTest`~~ — os 2 testes instrumentados (asset StevenBlack e DAOs Room) passaram no aparelho; o teste de UI com UiAutomator ficou bloqueado pela MIUI (`INSTALL_FAILED_USER_RESTRICTED`) e pode ser executado em aparelho/emulador sem essa restrição.
2. Validar em outros aparelhos a matriz complementar: Android 12–15 (API 31–35), Samsung/Xiaomi/Motorola/AOSP, Wi-Fi ↔ 4G, modo avião, bloqueio de tela, reboot com auto-start, background prolongado e soak de 30 min.
3. Medir latência mediana de domínios permitidos e vazamento de DNS com captura externa em aparelho físico.
4. ~~Keystore definitiva~~ — criada e configurada (`android/key.properties` + `android/app/elook-upload.jks`, fora do Git); AAB/APK finais assinados e verificados.
5. Publicar a política de privacidade em URL HTTPS e preencher o formulário de segurança de dados/VPN da Play Console (`docs/CHECKLIST_PLAY.md`), usando `docs/DESCRICAO_LOJA.md`, as capturas de `docs/imagens/tablet/` e o vídeo de `docs/videos/`.
6. A atualização manual da lista StevenBlack (`Ajustes → Atualizar lista`) foi implementada e validada no emulador Pixel Tablet (download HTTPS, validação, troca transacional, recarga do filtro e UI com fonte/última atualização).
