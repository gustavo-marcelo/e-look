# E-LOOK

Aplicativo Flutter **somente Android** (API 31 / Android 12 ou superior) que filtra consultas DNS em todo o dispositivo via `VpnService`, bloqueando domínios de propaganda com resposta `NXDOMAIN` e exibindo o log das requisições e do aplicativo que as originou.

## Documentação

- `docs/ESPECIFICACAO.md` — requisitos, arquitetura, limitações da plataforma e critérios de aceite.
- `docs/PLANO_DO_PROJETO.md` — fases, entregas, riscos e matriz de testes.

## Status do projeto

- [x] **Fase 0** — Fundação: projeto Flutter/Android, `minSdk 31`, manifesto VPN, contrato Pigeon gerado, tema pt-BR, CI e testes base.
- [x] **Fase 1** — Motor VPN/DNS (`VpnService` DNS-only, UDP/TCP 53, `NXDOMAIN` TTL 0, upstream DoH/DoT/UDP protegido).
- [x] **Fase 2** — Room, lista embutida StevenBlack (~85,5 mil domínios), log persistente com retenção, preferências e atribuição de UID/app por `/proc/net` (36 testes JVM). *Validação em dispositivo físico pendente.*
- [x] **Fase 3** — UI completa (Home com atalhos e avisos, Log em tempo real com filtros/detalhe, Sites bloqueados com busca/paginação/edição/importação SAF, Configurações com presets de upstream, privacidade, retenção, boot, bateria e diagnóstico; 19 testes Dart/widget + 36 JVM). *Validação em dispositivo físico pendente.*
- [ ] **Fase 4** — Robustez, testes em dispositivos e build de release.
- [ ] **Fase 5 (v2)** — Sincronização com API de domínios.

## Comandos

```bash
# Regenerar o contrato Dart/Kotlin (após editar pigeons/elook_api.dart)
dart run pigeon --input pigeons/elook_api.dart

# Análise e testes
flutter analyze
flutter test

# Regenerar ícones Android a partir de docs/imagens/logo.png
# (cria antes docs/imagens/logo-com-margem.png com margem de segurança)
python3 tools/generate_icons.py

# Testes JVM do motor nativo (Kotlin)
(cd android && ./gradlew testDebugUnitTest)

# Build de debug para Android
flutter build apk --debug
```

> Para builds locais, use JDK 21 (`JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`) e `ANDROID_HOME` apontando para o Android SDK.
