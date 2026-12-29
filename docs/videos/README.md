# Vídeo de demonstração — FOREGROUND_SERVICE_SPECIAL_USE

Arquivo: `elook-foreground-service-demo.mp4`
Legendas (queimadas no vídeo, em inglês): `elook-foreground-service-demo.en.srt`
Formato: MP4 H.264, 1280×800, 55,8 s, silencioso, ~1 MB.

## Motivo da permissão (texto para a Play Console)

O e-look usa um serviço em primeiro plano do tipo `specialUse` com subtipo
declarado no manifesto `vpn_dns_filter`. A permissão mantém o filtro DNS local
ativo de forma contínua enquanto o usuário está protegido — inclusive com o app
em segundo plano ou a tela bloqueada — usando `VpnService` em modo DNS-only
(rota 10.0.0.0/24 e DNS virtual 10.0.0.53), com notificação persistente e ação
"Parar". O serviço não coleta nem envia dados; apenas filtra consultas DNS
localmente e encaminha domínios permitidos ao resolvedor escolhido pelo usuário.
O início automático após reiniciar o celular é opcional e vem desligado por padrão.

## O que o vídeo mostra

| Tempo | Cena |
| --- | --- |
| 0:00–0:03 | Tela inicial do e-look com a proteção desligada |
| 0:03–0:08 | Toque em "Ativar proteção" → diálogo de consentimento VPN do Android |
| 0:08–0:14 | Permissão de notificação (Android 13+) para a notificação persistente |
| 0:14–0:23 | Serviço em primeiro plano inicia ("Proteção ativa") com notificação imediata |
| 0:23–0:29 | Gaveta de notificações: "e-look protegendo sua rede", contadores e ação "Parar" |
| 0:29–0:36 | Log em tempo real: `doubleclick.net` BLOQUEADO (NXDOMAIN, 1 ms) e `www.wikipedia.org` PERMITIDO |
| 0:36–0:44 | App em segundo plano (Configurações do Android abertas) com a notificação do serviço ainda ativa (1 bloqueio · 2 consultas) |
| 0:44–0:48 | Retorno ao e-look (proteção ativa) |
| 0:48–0:55 | Toque em "Parar proteção" → serviço encerrado, notificação removida e tela "Proteção desativada" |

## Envio

Se a Play Console pedir um link, publique o MP4 como **YouTube não listado**
(preferencialmente com legendas em inglês/português) ou Google Drive com acesso
por link e cole a URL no campo de declaração do serviço em primeiro plano.
