# E-LOOK

Aplicativo Flutter **somente Android** (API 31 / Android 12 ou superior) que filtra consultas DNS em todo o dispositivo via `VpnService`, bloqueando domínios de propaganda com resposta `NXDOMAIN` e exibindo o log das requisições e do aplicativo que as originou. **Nada é coletado:** o filtro e o log rodam localmente, sem contas, anúncios, telemetria ou servidores próprios.

## Documentação

- `docs/ESPECIFICACAO.md` — requisitos, arquitetura, limitações da plataforma e critérios de aceite.
- `docs/PLANO_DO_PROJETO.md` — fases, entregas, riscos e matriz de testes.
- `docs/RELATORIO_FASE4.md` — validação, auditoria de privacidade e pendências da Fase 4.
- `docs/POLITICA_PRIVACIDADE.md` — política de privacidade (pt-BR).
- `docs/ASSINATURA_RELEASE.md` — keystore, build de release (R8) e verificação de assinatura.
- `docs/CHECKLIST_PLAY.md` — checklist de publicação na Google Play.
- `docs/apresentacao.html` — página de apresentação do aplicativo (abra no navegador).

## Status do projeto

- [x] **Fase 0** — Fundação: projeto Flutter/Android, `minSdk 31`, manifesto VPN, contrato Pigeon gerado, tema pt-BR, CI e testes base.
- [x] **Fase 1** — Motor VPN/DNS (`VpnService` DNS-only, UDP/TCP 53, `NXDOMAIN` TTL 0, upstream DoH/DoT/UDP protegido).
- [x] **Fase 2** — Room, lista embutida StevenBlack (~85,5 mil domínios), log persistente com retenção, preferências e atribuição de UID/app (`getConnectionOwnerUid` + fallback `/proc/net`).
- [x] **Fase 3** — UI completa (Home responsiva para celular/tablet com atalhos e avisos, Log em tempo real com filtros/detalhe, Sites bloqueados com busca/paginação/edição/importação SAF, Configurações com presets de upstream, privacidade, retenção, boot, bateria, diagnóstico e atualização da lista StevenBlack, aba Sobre; 23 testes Dart/widget).
- [x] **Fase 4** — Release 1.1.0: R8/release assinado com keystore definitiva (AAB + APK), 43 testes JVM com fuzz de robustez, 3 testes instrumentados, `NetworkCallback` para troca de rede, início assíncrono do serviço, `allowBackup=false`, auditoria de privacidade, política de privacidade, textos e capturas de tablet, vídeo de demonstração FGS e checklist da Play Store (ver `docs/RELATORIO_FASE4.md`).

## Comandos

```bash
# Regenerar o contrato Dart/Kotlin (após editar pigeons/elook_api.dart)
dart run pigeon --input pigeons/elook_api.dart

# Formatação, análise e testes
dart format --output=none --set-exit-if-changed lib test pigeons
flutter analyze
flutter test

# Testes JVM do motor nativo (Kotlin)
(cd android && ./gradlew testDebugUnitTest)

# Testes instrumentados (precisa de aparelho/emulador conectado)
(cd android && ./gradlew connectedDebugAndroidTest)

# Regenerar ícones Android a partir de docs/imagens/logo.png
# (cria antes docs/imagens/logo-com-margem.png com margem de segurança)
python3 tools/generate_icons.py

# Builds Android
flutter build apk --debug
flutter build apk --release
flutter build appbundle --release   # AAB para a Play Store (R8 + shrink resources)
```

> Para builds locais, use JDK 21 (`JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`) e `ANDROID_HOME` apontando para o Android SDK. O release usa `android/key.properties` + keystore de upload (não versionados); sem eles, cai para assinatura de debug — veja `docs/ASSINATURA_RELEASE.md`.
