# Checklist de publicação na Google Play — e-look

**Pacote:** `ai.espalha.elook` · **minSdk:** 31 (Android 12) · **targetSdk:** 36 · **versão:** 1.0.0 (1)

## 1. Build e assinatura
- [ ] Keystore de upload definitiva configurada (`docs/ASSINATURA_RELEASE.md`) — a keystore local de teste não deve ser usada em produção.
- [ ] Play App Signing habilitado (recomendado).
- [ ] `flutter build appbundle --release` gerado com versão atualizada (`versionCode`/`versionName` em `pubspec.yaml`).
- [ ] APK/AAB de release instalado e testado em aparelho físico (R8 ativo).

## 2. Ficha do app
- [ ] Nome: **e-look**; usar os textos prontos de `docs/DESCRICAO_LOJA.md` (título, descrição curta, descrição completa e novidades da versão).
- [ ] Ícone 512×512 (a partir de `docs/imagens/logo.png` / ícone gerado) e gráfico de destaque 1024×500.
- [ ] Capturas de tela (telefone): Home com proteção ativa, Log de requisições, Sites bloqueados, Configurações e tela Sobre.
- [ ] Categoria: Ferramentas (ou Comunicação); classificação de conteúdo preenchida.
- [ ] Página de privacidade em URL HTTPS com o texto de `docs/POLITICA_PRIVACIDADE.md` (obrigatória para VPN).

## 3. Declaração de VPN (Play Console › Segurança dos dados / Permissões)
- [ ] Declarar uso do `VpnService` como **filtro DNS local** (modo DNS-only, rota 10.0.0.0/24, sem túnel de tráfego geral).
- [ ] Informar que o app usa a VPN para filtrar tráfego DNS no dispositivo e não coleta nem compartilha dados.
- [ ] Deixar claro que não há monitoramento/coleta de tráfego ou dados pessoais e que o usuário pode desativar a qualquer momento.
- [ ] `FOREGROUND_SERVICE_SPECIAL_USE` com subtipo declarado no manifesto (`vpn_dns_filter`) e justificativa no formulário da Play Console.
- [ ] Sem `QUERY_ALL_PACKAGES`; acesso a pacotes apenas para exibir o app chamador no log.

## 4. Segurança dos dados (Data Safety)
- [ ] **Nenhum dado coletado** e **nenhum dado compartilhado**.
- [ ] Dados processados localmente e não coletados: histórico de DNS/log local, preferências, regras de domínio.
- [ ] Criptografia em trânsito: sim (DoH/DoT; UDP opcional explicitamente escolhido pelo usuário).
- [ ] Usuário pode solicitar exclusão: sim (limpar log nas configurações ou desinstalar).
- [ ] Sem SDKs de anúncios/analytics/telemetria (confirmar lista de dependências).

## 5. Notificações e ciclo de vida
- [ ] `POST_NOTIFICATIONS` solicitada em runtime ao ativar a proteção (Android 13+).
- [ ] Notificação persistente do serviço em primeiro plano com ação "Parar".
- [ ] `allowBackup=false` (log local fora de backup em nuvem).
- [ ] Auto-start após boot desligado por padrão e dependente de consentimento VPN.

## 6. Teste antes de publicar
- [ ] Faixa de testes internos: instalar AAB via Play Console e validar ativação/parada/bloqueio/resolução.
- [ ] Matriz mínima: Android 12, 13, 14, 15, 16; AOSP/Pixel + pelo menos um fabricante OEM.
- [ ] Verificar aviso de DNS Privado estrito, troca Wi-Fi ↔ 4G, modo avião e reinício com auto-start.
- [ ] Conferir que domínios não aparecem em `logcat` e que nenhuma requisição inesperada é feita.
