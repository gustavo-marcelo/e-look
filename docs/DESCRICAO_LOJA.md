# Textos para a Google Play Store — e-look

## Título do app (máx. 30 caracteres)

**e-look: bloqueador DNS** *(22 caracteres)*

Alternativas:
- e-look — privacidade no DNS *(27)*
- e-look: adblock e privacidade *(29)*

---

## Descrição curta (máx. 80 caracteres)

**Bloqueador de anúncios e rastreadores via DNS. Nada é coletado.** *(63 caracteres)*

---

## Descrição completa (máx. 4.000 caracteres)

O e-look bloqueia domínios de propaganda e rastreamento direto no DNS do seu Android, sem root e sem enviar seus dados para ninguém. O filtro e o histórico ficam somente no seu aparelho.

PRIVACIDADE EM PRIMEIRO LUGAR
• Nada é coletado: sem contas, sem login, sem anúncios dentro do app, sem rastreadores, sem analytics e sem telemetria.
• O log de consultas fica em um banco local privado, pode ser limpo quando você quiser e não entra em backup na nuvem.
• Domínios bloqueados são respondidos localmente com NXDOMAIN e nunca saem do aparelho.
• Somente consultas permitidas são encaminhadas ao resolvedor DNS que você escolher (padrão: Cloudflare DoH em 1.1.1.1, por conexão criptografada). Não operamos servidores de coleta.

BLOQUEIO QUE FUNCIONA NA HORA
• Lista inicial embutida no aplicativo com cerca de 85 mil domínios de propaganda e malware (baseada no projeto StevenBlack/hosts), funcionando offline.
• Respostas NXDOMAIN com SOA TTL 0: o domínio falha como se não existisse e regras novas valem na próxima consulta, sem reiniciar a VPN.
• Suporte a consultas DNS via UDP e TCP.

CONTROLE TOTAL
• Escolha o resolvedor upstream: DoH (HTTPS), DoT (TLS) ou UDP/53, com presets Cloudflare, Quad9 e Google ou endereço personalizado.
• Sites bloqueados: pesquise, filtre por origem, ative/desative regras, adicione domínios manualmente, crie exceções (allowlist) e importe arquivos hosts do seu aparelho.
• Atualização da lista de bloqueios: baixe a versão mais recente do StevenBlack/hosts por HTTPS direto em Ajustes, sem reiniciar a VPN e mantendo suas regras e exceções.
• Log de requisições em tempo real: veja domínio, horário, decisão, latência e, quando o Android permite, qual aplicativo fez a consulta. Filtre por bloqueados/permitidos, busque por domínio ou app, pause, limpe e ajuste a retenção (padrão: 7 dias / 5.000 registros).
• Avisos úteis: DNS Privado estrito, VPN revogada, otimização de bateria e diagnóstico de resolução.
• Tema escuro, interface em português e opção de iniciar automaticamente após reiniciar o celular (desligada por padrão).

COMO FUNCIONA
O e-look usa a API oficial de VPN do Android em modo DNS-only: apenas as consultas DNS passam pelo filtro; o restante do tráfego continua direto na sua rede. Ao tocar em "Ativar proteção", o Android pede seu consentimento para a conexão VPN e exibe uma notificação persistente com botão de parar. Você pode desligar a qualquer momento.

TRANSPARÊNCIA E LIMITAÇÕES
• O filtro atua no DNS: aplicativos com DNS próprio (DoH/DoT embutido) ou conexões diretas por IP podem contornar o filtro.
• Se o "DNS Privado" do Android estiver em modo estrito, o sistema pode sobrepor o filtro; o app avisa quando isso acontece.
• A identificação do aplicativo chamador é feita por melhor esforço, conforme o que o Android e o fabricante permitem; quando não é possível, o log mostra "App não identificado".
• Respostas em cache do Android não passam pela VPN e não aparecem no log.
• A lista é baseada no projeto StevenBlack/hosts (licença MIT e fontes de terceiros atribuídas; algumas com uso não comercial) e pode ser atualizada manualmente em Ajustes.

Requer Android 12 ou superior.

Desenvolvido por Gustavo Marcelo Costa — gustavo@espalha.ai

---

## Novidades da versão 1.1.0 (notas de release, máx. 500 caracteres)

Primeira versão do e-look:
• Filtro DNS local com bloqueio NXDOMAIN e lista embutida de ~85 mil domínios.
• Atualização manual da lista de bloqueios pelo StevenBlack/hosts (HTTPS), sem reiniciar a VPN.
• Upstream DoH, DoT e UDP configurável (Cloudflare, Quad9, Google ou personalizado).
• Log em tempo real com filtros, busca e app chamador (melhor esforço).
• Gestão de sites bloqueados, exceções e importação de arquivos hosts.
• Tela Sobre com política de privacidade: nada é coletado.

*(488 caracteres)*

---

## Ficha de contato / desenvolvedor

- **Nome do desenvolvedor:** Gustavo Marcelo Costa
- **E-mail de contato:** gustavo@espalha.ai
- **Site:** espalha.ai (opcional)
- **Política de privacidade:** publicar `docs/POLITICA_PRIVACIDADE.md` em URL HTTPS

## Palavras-chave para a ficha (não há campo dedicado na Play; usar naturalmente no texto)

bloqueador de anúncios, adblock, DNS, privacidade, anti-rastreamento, firewall, segurança, sem root, filtra ANÚNCIOS, Android
