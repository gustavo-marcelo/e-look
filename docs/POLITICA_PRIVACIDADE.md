# Política de Privacidade — e-look

**Última atualização:** 29 de dezembro de 2026

O **e-look** é um filtro DNS local para Android que bloqueia domínios de propaganda e rastreamento. Esta política explica, de forma direta, quais dados o aplicativo trata — e por que **nada é coletado**.

## 1. Resumo

- **Não coletamos dados pessoais.**
- **Não temos contas, anúncios, rastreadores, analytics, crash reporting ou telemetria.**
- **Não operamos servidores que recebam ou armazenem histórico de navegação.**
- **Não vendemos nem compartilhamos dados com terceiros.**
- Todo o processamento do filtro acontece no próprio aparelho.

## 2. Dados que ficam apenas no aparelho

O e-look armazena localmente, em diretório privado do aplicativo:

- **Log de consultas DNS:** domínio, tipo de registro, horário, decisão (bloqueado/permitido/erro), latência, regra aplicada e, quando o Android permite identificar, o aplicativo chamador (UID, nome do pacote e rótulo). O log pode ser limpo a qualquer momento nas configurações e o registro de domínios permitidos pode ser desativado.
- **Preferências:** resolvedor DNS escolhido, retenção do log, registro de permitidos, início automático após reiniciar e opções de privacidade.
- **Lista de bloqueio e regras:** a lista inicial vai embutida no aplicativo (baseada em StevenBlack/hosts) e não é baixada da internet; regras criadas ou importadas pelo usuário ficam locais.

Esses dados **não são enviados a lugar nenhum** e não são incluídos em backup em nuvem do Android (`allowBackup=false`). São removidos ao desinstalar o aplicativo.

## 3. O que sai do aparelho

Para abrir sites e serviços que não estão bloqueados, o e-look precisa encaminhar as consultas DNS desses domínios ao **resolvedor upstream escolhido pelo usuário**:

- Padrão: **Cloudflare DoH** (`https://1.1.1.1/dns-query`), por conexão criptografada (HTTPS);
- Também é possível escolher DoT (TLS) ou UDP/53, além de presets como Quad9 e Google ou um endereço personalizado.

Nesse encaminhamento, o resolvedor escolhido recebe o nome do domínio consultado e o endereço IP de origem, como em qualquer configuração de DNS — esse é o funcionamento normal da internet. O e-look não intermedia, registra ou recebe essas consultas; são conexões diretas do seu aparelho ao resolvedor que você configurou.

Consultas a domínios bloqueados são respondidas localmente com `NXDOMAIN` e **não são enviadas** a nenhum resolvedor.

Além do encaminhamento de DNS, o app só faz outra requisição de rede quando você toca em **"Atualizar lista (StevenBlack)"** nos Ajustes: ele baixa a lista pública StevenBlack/hosts diretamente do GitHub por HTTPS. Nenhum dado do usuário é enviado nessa requisição. Não há verificação automática de atualização, telemetria ou anúncios.

## 4. Permissões e por que são usadas

- **VPN (`BIND_VPN_SERVICE`):** cria a interface local de DNS (modo DNS-only) que intercepta as consultas do dispositivo. O consentimento é solicitado pelo próprio Android.
- **Internet / estado da rede:** encaminhar consultas permitidas ao resolvedor e detectar troca de rede.
- **Notificações:** exibir a notificação persistente exigida para o serviço de proteção em primeiro plano.
- **Serviço em primeiro plano (`specialUse` / `vpn_dns_filter`):** manter o filtro ativo com o aplicativo fechado.
- **Iniciar após reiniciar o celular (opcional, desligado por padrão):** reativar a proteção após o boot somente se o usuário ligar a opção e já tiver concedido o consentimento VPN.
- **Isenção de otimização de bateria (opcional):** solicitar ao sistema que não encerre o serviço em segundo plano.
- **Ignorar bateria:** usada apenas no pedido de isenção acima.

O aplicativo **não** solicita acesso a localização, contatos, câmera, microfone, arquivos (a importação de hosts usa o seletor de documentos do Android, que só entrega o arquivo escolhido pelo usuário) nem `QUERY_ALL_PACKAGES`. Nomes de pacotes são consultados apenas para identificar o aplicativo chamador das consultas DNS.

## 5. Crianças

O e-look não coleta dados de ninguém e não é direcionado especificamente a crianças.

## 6. Alterações nesta política

Qualquer alteração será publicada nesta página e refletida na tela "Sobre" do aplicativo. Como o e-look não coleta dados, não há dados a exportar, corrigir ou excluir em servidores — apenas os dados locais, removidos ao limpar o log ou desinstalar o app.

## 7. Contato

Dúvidas sobre privacidade podem ser enviadas para **Gustavo Marcelo Costa** — **gustavo@espalha.ai**.
