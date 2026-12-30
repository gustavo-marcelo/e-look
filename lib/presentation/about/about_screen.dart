import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

class AboutScreen extends StatelessWidget {
  const AboutScreen({super.key});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);

    return Scaffold(
      appBar: AppBar(title: const Text('Sobre o e-look')),
      body: SafeArea(
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 900),
            child: ListView(
              padding: const EdgeInsets.fromLTRB(20, 12, 20, 32),
              children: [
                Center(
                  child: Column(
                    children: [
                      Image.asset(
                        'assets/images/logo.png',
                        width: 96,
                        height: 104,
                        fit: BoxFit.contain,
                      ),
                      const SizedBox(height: 8),
                      Text('e-look', style: theme.textTheme.headlineSmall),
                      const SizedBox(height: 4),
                      Text(
                        'Versão 1.1.0',
                        style: theme.textTheme.bodySmall?.copyWith(
                          color: theme.colorScheme.onSurfaceVariant,
                        ),
                      ),
                      const SizedBox(height: 4),
                      Text(
                        'Privacidade em primeiro lugar',
                        style: theme.textTheme.titleSmall?.copyWith(
                          color: theme.colorScheme.secondary,
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 24),
                _PrivacyHighlight(
                  icon: Icons.lock_outline,
                  title: 'Nada é coletado',
                  text:
                      'O e-look não coleta, não envia e não compartilha nenhum dado pessoal ou de uso. '
                      'Não há contas, anúncios, rastreadores, analytics nem telemetria. '
                      'Nenhum histórico de navegação é enviado a servidores — nem nossos, porque não operamos servidores de coleta.',
                ),
                const SizedBox(height: 16),
                _InfoCard(
                  icon: Icons.phone_android_outlined,
                  title: 'O que fica só no seu aparelho',
                  children: const [
                    _Bullet(
                      'Log de consultas DNS: fica no banco de dados privado do app, '
                      'no próprio celular. Você pode limpá-lo a qualquer momento e '
                      'desligar o registro de domínios permitidos em Ajustes.',
                    ),
                    _Bullet(
                      'Preferências: resolvedor DNS escolhido, retenção do log, '
                      'início automático após reiniciar e opções de privacidade.',
                    ),
                    _Bullet(
                      'Lista de bloqueio embutida no APK (cerca de 85 mil domínios) '
                      'e as regras de exceção ou bloqueio que você criar.',
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                _InfoCard(
                  icon: Icons.cloud_off_outlined,
                  title: 'O que sai do aparelho',
                  children: const [
                    _Bullet(
                      'Somente as consultas DNS de domínios permitidos são '
                      'encaminhadas ao resolvedor upstream que você escolher '
                      '(padrão: Cloudflare DoH, 1.1.1.1, por conexão criptografada). '
                      'Esse encaminhamento é necessário para abrir os sites que você acessa.',
                    ),
                    _Bullet(
                      'Domínios bloqueados são respondidos localmente com NXDOMAIN '
                      'e não são enviados a nenhum resolvedor.',
                    ),
                    _Bullet(
                      'O e-look não recebe, não guarda e não vende histórico de '
                      'navegação. A escolha do upstream é sua.',
                    ),
                    _Bullet(
                      'Ao tocar em "Atualizar lista" nos Ajustes, o app baixa a '
                      'lista pública StevenBlack/hosts diretamente do GitHub por '
                      'HTTPS. Nenhum dado do usuário é enviado nessa requisição.',
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                _InfoCard(
                  icon: Icons.shield_outlined,
                  title: 'Nosso objetivo',
                  children: const [
                    _Bullet(
                      'Tornar a navegação mais limpa e privada sem root, sem '
                      'depender de VPN de terceiros e sem entregar seus dados em troca.',
                    ),
                    _Bullet(
                      'Todo o filtro roda localmente no seu celular, com código '
                      'simples e auditável: o aparelho decide o que bloquear e o '
                      'que encaminhar.',
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(18),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            Icon(
                              Icons.person_outline,
                              color: theme.colorScheme.secondary,
                              size: 22,
                            ),
                            const SizedBox(width: 10),
                            Expanded(
                              child: Text(
                                'Desenvolvido por',
                                style: theme.textTheme.titleMedium,
                              ),
                            ),
                          ],
                        ),
                        const SizedBox(height: 8),
                        Text(
                          'Gustavo Marcelo Costa',
                          style: theme.textTheme.titleSmall,
                        ),
                        const SizedBox(height: 6),
                        Row(
                          children: [
                            Icon(
                              Icons.email_outlined,
                              size: 18,
                              color: theme.colorScheme.onSurfaceVariant,
                            ),
                            const SizedBox(width: 8),
                            const Expanded(
                              child: SelectableText('gustavo@espalha.ai'),
                            ),
                            IconButton(
                              tooltip: 'Copiar e-mail',
                              icon: const Icon(Icons.copy, size: 18),
                              onPressed: () async {
                                await Clipboard.setData(
                                  const ClipboardData(
                                    text: 'gustavo@espalha.ai',
                                  ),
                                );
                                if (!context.mounted) return;
                                ScaffoldMessenger.of(context).showSnackBar(
                                  const SnackBar(
                                    content: Text('E-mail copiado.'),
                                  ),
                                );
                              },
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 12),
                _InfoCard(
                  icon: Icons.policy_outlined,
                  title: 'Transparência e limitações',
                  children: const [
                    _Bullet(
                      'O filtro atua no DNS do dispositivo: aplicativos com DNS '
                      'próprio (DoH/DoT embutido) ou conexões diretas por IP podem '
                      'não passar pelo filtro.',
                    ),
                    _Bullet(
                      'Se o "DNS Privado" do Android estiver em modo estrito, o '
                      'sistema pode sobrepor o filtro; o app avisa quando isso ocorre.',
                    ),
                    _Bullet(
                      'A identificação do aplicativo chamador é feita por melhor '
                      'esforço, conforme o que o Android e o fabricante permitem '
                      'expor. Quando não é possível, o log mostra "App não identificado".',
                    ),
                    _Bullet(
                      'A lista de domínios é baseada no projeto StevenBlack/hosts '
                      '(licença MIT e fontes de terceiros atribuídas; algumas com '
                      'uso não comercial) e pode ser atualizada manualmente em '
                      'Ajustes.',
                    ),
                  ],
                ),
                const SizedBox(height: 20),
                Center(
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(
                        Icons.verified_user_outlined,
                        size: 18,
                        color: theme.colorScheme.secondary,
                      ),
                      const SizedBox(width: 8),
                      Text(
                        'Feito para proteger sua privacidade',
                        style: theme.textTheme.bodyMedium?.copyWith(
                          color: theme.colorScheme.secondary,
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _PrivacyHighlight extends StatelessWidget {
  const _PrivacyHighlight({
    required this.icon,
    required this.title,
    required this.text,
  });

  final IconData icon;
  final String title;
  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Card(
      color: theme.colorScheme.secondary.withValues(alpha: 0.12),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(
          color: theme.colorScheme.secondary.withValues(alpha: 0.45),
        ),
      ),
      child: Padding(
        padding: const EdgeInsets.all(18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(icon, color: theme.colorScheme.secondary, size: 28),
                const SizedBox(width: 12),
                Expanded(child: Text(title, style: theme.textTheme.titleLarge)),
              ],
            ),
            const SizedBox(height: 12),
            Text(text, style: theme.textTheme.bodyMedium),
          ],
        ),
      ),
    );
  }
}

class _InfoCard extends StatelessWidget {
  const _InfoCard({
    required this.icon,
    required this.title,
    required this.children,
  });

  final IconData icon;
  final String title;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(icon, color: theme.colorScheme.secondary, size: 22),
                const SizedBox(width: 10),
                Expanded(
                  child: Text(title, style: theme.textTheme.titleMedium),
                ),
              ],
            ),
            const SizedBox(height: 10),
            ...children,
          ],
        ),
      ),
    );
  }
}

class _Bullet extends StatelessWidget {
  const _Bullet(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Padding(
            padding: const EdgeInsets.only(top: 7, right: 10),
            child: Container(
              width: 6,
              height: 6,
              decoration: BoxDecoration(
                color: theme.colorScheme.secondary,
                shape: BoxShape.circle,
              ),
            ),
          ),
          Expanded(
            child: Text(
              text,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
