import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../core/bridge/elook_api.g.dart';
import 'vpn_controller.dart';

class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  Future<void> _toggleProtection(WidgetRef ref, BuildContext context) async {
    final status = ref.read(vpnStatusProvider).value;
    final isActive = status?.state == ProtectionState.active;

    try {
      if (isActive) {
        await VpnActions.stop();
      } else {
        await VpnActions.start();
      }
      ref.invalidate(vpnStatusProvider);
    } on ProtectionConsentRequired {
      if (!context.mounted) return;
      _showMessage(
        context,
        'Permita a conexão VPN do e-look para ativar a proteção.',
      );
    } on Object catch (error) {
      if (!context.mounted) return;
      _showMessage(context, '$error');
    }
  }

  void _showMessage(BuildContext context, String message) {
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    final statusAsync = ref.watch(vpnStatusProvider);
    final status = statusAsync.value;
    final isActive = status?.state == ProtectionState.active;
    final numberFormat = NumberFormat.decimalPattern('pt_BR');

    return Scaffold(
      appBar: AppBar(
        leading: Padding(
          padding: const EdgeInsets.all(8),
          child: Image.asset('assets/images/logo.webp'),
        ),
        title: const Text('e-look'),
      ),
      body: SafeArea(
        child: ListView(
          padding: const EdgeInsets.all(20),
          children: [
            Card(
              child: Padding(
                padding: const EdgeInsets.all(20),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Icon(
                          isActive ? Icons.shield : Icons.shield_outlined,
                          color: isActive
                              ? theme.colorScheme.secondary
                              : theme.colorScheme.onSurfaceVariant,
                          size: 36,
                        ),
                        const SizedBox(width: 14),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                isActive
                                    ? 'Proteção ativa'
                                    : 'Proteção desativada',
                                style: theme.textTheme.titleLarge,
                              ),
                              const SizedBox(height: 4),
                              Text(
                                isActive
                                    ? 'O DNS do dispositivo está sendo filtrado.'
                                    : 'Ative para bloquear domínios de propaganda.',
                                style: theme.textTheme.bodyMedium?.copyWith(
                                  color: theme.colorScheme.onSurfaceVariant,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 20),
                    FilledButton.icon(
                      onPressed: () => _toggleProtection(ref, context),
                      icon: Icon(
                        isActive ? Icons.power_settings_new : Icons.play_arrow,
                      ),
                      label: Text(
                        isActive ? 'Parar proteção' : 'Ativar proteção',
                      ),
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 16),
            Card(
              child: Padding(
                padding: const EdgeInsets.all(20),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text('Resumo de hoje', style: theme.textTheme.titleMedium),
                    const SizedBox(height: 12),
                    _StatRow(
                      label: 'Consultas',
                      value: numberFormat.format(status?.queriesToday ?? 0),
                    ),
                    const Divider(height: 20),
                    _StatRow(
                      label: 'Bloqueios',
                      value: numberFormat.format(status?.blockedToday ?? 0),
                    ),
                    const Divider(height: 20),
                    _StatRow(
                      label: 'Upstream',
                      value: status?.upstreamLabel ?? 'Não configurado',
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 16),
            Card(
              child: Padding(
                padding: const EdgeInsets.all(20),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Icon(
                          Icons.privacy_tip_outlined,
                          color: theme.colorScheme.secondary,
                        ),
                        const SizedBox(width: 10),
                        Text('Privacidade', style: theme.textTheme.titleMedium),
                      ],
                    ),
                    const SizedBox(height: 8),
                    Text(
                      'O e-look analisa apenas nomes de domínio das consultas DNS '
                      'localmente no dispositivo. Nenhum histórico é enviado a servidores.',
                      style: theme.textTheme.bodyMedium?.copyWith(
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _StatRow extends StatelessWidget {
  const _StatRow({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Row(
      mainAxisAlignment: MainAxisAlignment.spaceBetween,
      children: [
        Text(label, style: theme.textTheme.bodyMedium),
        Text(value, style: theme.textTheme.titleSmall),
      ],
    );
  }
}
