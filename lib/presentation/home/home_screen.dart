import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/bridge/elook_api.g.dart';
import '../../core/formatting.dart';
import '../about/about_screen.dart';
import '../settings/settings_controller.dart';
import 'vpn_controller.dart';

class HomeScreen extends ConsumerStatefulWidget {
  const HomeScreen({
    super.key,
    required this.onOpenLog,
    required this.onOpenBlocked,
  });

  final VoidCallback onOpenLog;
  final VoidCallback onOpenBlocked;

  @override
  ConsumerState<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends ConsumerState<HomeScreen> {
  bool _actionInFlight = false;
  bool _pendingStop = false;

  Future<void> _toggleProtection() async {
    final state =
        ref.read(vpnStatusProvider).value?.state ?? ProtectionState.off;
    if (_actionInFlight ||
        state == ProtectionState.stopping ||
        state == ProtectionState.starting) {
      return;
    }
    final shouldStop = state == ProtectionState.active;
    setState(() {
      _actionInFlight = true;
      _pendingStop = shouldStop;
    });

    try {
      if (shouldStop) {
        await VpnActions.stop();
      } else {
        await VpnActions.start();
      }
      ref.invalidate(logStatsProvider);
    } on ProtectionConsentRequired {
      if (mounted) {
        setState(() => _actionInFlight = false);
      }
      if (!mounted) return;
      _showMessage(
        context,
        'Permita a conexão VPN do e-look para ativar a proteção.',
      );
    } on Object catch (error) {
      if (mounted) {
        setState(() => _actionInFlight = false);
      }
      if (!mounted) return;
      _showMessage(context, '$error');
    }
  }

  Future<void> _requestBatteryExemption() async {
    final granted = await ref
        .read(settingsProvider.notifier)
        .requestBatteryExemption();
    if (!mounted) return;
    _showMessage(
      context,
      granted
          ? 'e-look isento da otimização de bateria.'
          : 'Isenção não concedida. O Android pode encerrar a proteção em segundo plano.',
    );
  }

  void _showMessage(BuildContext context, String message) {
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  bool _isTerminalForAction(ProtectionState state) {
    if (_pendingStop) {
      return state == ProtectionState.off ||
          state == ProtectionState.error ||
          state == ProtectionState.revoked;
    }
    return state == ProtectionState.active ||
        state == ProtectionState.error ||
        state == ProtectionState.revoked;
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final statusAsync = ref.watch(vpnStatusProvider);
    final status = statusAsync.value;
    final state = status?.state ?? ProtectionState.off;
    final logStats = ref.watch(logStatsProvider).value;
    final domainSummary = ref.watch(domainSummaryProvider).value;
    final settings = ref.watch(settingsProvider).value;
    final numberFormat = NumberFormat.decimalPattern('pt_BR');

    // Atualiza os resumos e libera o botão quando o serviço muda de estado.
    ref.listen<AsyncValue<VpnStatus>>(vpnStatusProvider, (previous, next) {
      final before = previous?.value;
      final now = next.value;
      if (now == null) return;
      if (before == null ||
          now.state != before.state ||
          now.queriesToday != before.queriesToday ||
          now.blockedToday != before.blockedToday ||
          now.upstreamLabel != before.upstreamLabel) {
        ref.invalidate(logStatsProvider);
        ref.invalidate(domainSummaryProvider);
      }
      if (_actionInFlight && _isTerminalForAction(now.state)) {
        setState(() => _actionInFlight = false);
      }
    });

    final stopping =
        state == ProtectionState.stopping || (_actionInFlight && _pendingStop);
    final starting =
        state == ProtectionState.starting ||
        (_actionInFlight && !_pendingStop && state != ProtectionState.active);
    final activeOrStarting = state == ProtectionState.active || starting;
    final buttonBusy = stopping || starting || _actionInFlight;
    final buttonDisabled =
        _actionInFlight ||
        state == ProtectionState.stopping ||
        state == ProtectionState.starting;

    final subtitle = switch (state) {
      ProtectionState.off => 'Ative para bloquear domínios de propaganda.',
      ProtectionState.starting => 'Preparando a interface VPN…',
      ProtectionState.active => 'O DNS do dispositivo está sendo filtrado.',
      ProtectionState.stopping =>
        'Restaurando o DNS do sistema e encerrando o filtro…',
      ProtectionState.revoked =>
        'Outra VPN ou o sistema desativou o filtro. Ative novamente para retomar.',
      ProtectionState.error =>
        status?.errorMessage ?? 'Falha ao iniciar a proteção.',
    };

    final shieldColor = switch (state) {
      ProtectionState.active => theme.colorScheme.secondary,
      ProtectionState.starting ||
      ProtectionState.stopping => theme.colorScheme.primary,
      ProtectionState.error ||
      ProtectionState.revoked => theme.colorScheme.error,
      ProtectionState.off => theme.colorScheme.onSurfaceVariant,
    };

    final batteryExempt = settings?.batteryOptimizationExempt ?? false;
    final shownState = stopping
        ? ProtectionState.stopping
        : (starting ? ProtectionState.starting : state);
    final buttonLabel = stopping
        ? 'Parando…'
        : starting
        ? 'Ativando…'
        : activeOrStarting
        ? 'Parar proteção'
        : 'Ativar proteção';
    final buttonIcon = buttonBusy
        ? const SizedBox(
            width: 18,
            height: 18,
            child: CircularProgressIndicator(strokeWidth: 2),
          )
        : Icon(activeOrStarting ? Icons.power_settings_new : Icons.play_arrow);

    final statusCard = Card(
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(
                  activeOrStarting ? Icons.shield : Icons.shield_outlined,
                  color: shieldColor,
                  size: 36,
                ),
                const SizedBox(width: 14),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        stateLabel(shownState),
                        style: theme.textTheme.titleLarge,
                      ),
                      const SizedBox(height: 4),
                      Text(
                        subtitle,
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
              onPressed: buttonDisabled ? null : _toggleProtection,
              icon: buttonIcon,
              label: Text(buttonLabel),
            ),
          ],
        ),
      ),
    );

    final quickAccessCard = Card(
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Row(
          children: [
            Expanded(
              child: OutlinedButton.icon(
                onPressed: widget.onOpenLog,
                icon: const Icon(Icons.receipt_long_outlined),
                label: const Text('Log'),
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: OutlinedButton.icon(
                onPressed: widget.onOpenBlocked,
                icon: const Icon(Icons.block_outlined),
                label: const Text('Bloqueados'),
              ),
            ),
          ],
        ),
      ),
    );

    final warningWidgets = <Widget>[
      if (status?.privateDnsWarning == true) ...[
        const SizedBox(height: 12),
        const _WarningCard(
          icon: Icons.warning_amber_rounded,
          text:
              'O "DNS Privado" do sistema está em modo estrito e pode ignorar o filtro. '
              'Em Configurações do Android › Rede › DNS privado, escolha Automático ou Desligado.',
        ),
      ],
      if (state == ProtectionState.revoked) ...[
        const SizedBox(height: 12),
        const _WarningCard(
          icon: Icons.vpn_key_off_outlined,
          text:
              'A VPN foi revogada pelo sistema. Ative a proteção novamente para retomar o filtro.',
        ),
      ],
      if (state == ProtectionState.error && status?.errorMessage != null) ...[
        const SizedBox(height: 12),
        _WarningCard(icon: Icons.error_outline, text: status!.errorMessage!),
      ],
      if (!batteryExempt && settings != null) ...[
        const SizedBox(height: 12),
        _WarningCard(
          icon: Icons.battery_alert_outlined,
          text:
              'Otimização de bateria ativa: o Android pode encerrar a proteção em segundo plano.',
          actionLabel: 'Isentar',
          onAction: _requestBatteryExemption,
        ),
      ],
    ];

    final summaryCard = Card(
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('Resumo de hoje', style: theme.textTheme.titleMedium),
            const SizedBox(height: 12),
            _StatRow(
              label: 'Consultas',
              value: numberFormat.format(
                logStats?.queriesToday ?? status?.queriesToday ?? 0,
              ),
            ),
            const Divider(height: 20),
            _StatRow(
              label: 'Bloqueios',
              value: numberFormat.format(
                logStats?.blockedToday ?? status?.blockedToday ?? 0,
              ),
            ),
            const Divider(height: 20),
            _StatRow(
              label: 'Domínios bloqueados',
              value: domainSummary == null
                  ? '—'
                  : numberFormat.format(domainSummary.blockedCount),
            ),
            const Divider(height: 20),
            _StatRow(
              label: 'Upstream',
              value: status?.upstreamLabel ?? 'Não configurado',
            ),
          ],
        ),
      ),
    );

    final privacyCard = Card(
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
    );

    return Scaffold(
      appBar: AppBar(
        leading: Padding(
          padding: const EdgeInsets.all(8),
          child: Image.asset('assets/images/logo.png'),
        ),
        title: const Text('e-look'),
        actions: [
          IconButton(
            tooltip: 'Sobre e privacidade',
            icon: const Icon(Icons.info_outline),
            onPressed: () => Navigator.of(context).push(
              MaterialPageRoute<void>(builder: (_) => const AboutScreen()),
            ),
          ),
        ],
      ),
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, constraints) {
            // Tablet/landscape: duas colunas; celular: coluna única.
            final wide = constraints.maxWidth >= 1000;
            if (!wide) {
              return ListView(
                padding: const EdgeInsets.all(20),
                children: [
                  statusCard,
                  const SizedBox(height: 12),
                  quickAccessCard,
                  ...warningWidgets,
                  const SizedBox(height: 16),
                  summaryCard,
                  const SizedBox(height: 16),
                  privacyCard,
                ],
              );
            }
            return Center(
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 1260),
                child: ListView(
                  padding: const EdgeInsets.fromLTRB(24, 24, 24, 32),
                  children: [
                    Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Expanded(
                          child: Column(
                            children: [
                              statusCard,
                              const SizedBox(height: 16),
                              quickAccessCard,
                              ...warningWidgets,
                            ],
                          ),
                        ),
                        const SizedBox(width: 24),
                        Expanded(
                          child: Column(
                            children: [
                              summaryCard,
                              const SizedBox(height: 16),
                              privacyCard,
                            ],
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            );
          },
        ),
      ),
    );
  }
}

class _WarningCard extends StatelessWidget {
  const _WarningCard({
    required this.icon,
    required this.text,
    this.actionLabel,
    this.onAction,
  });

  final IconData icon;
  final String text;
  final String? actionLabel;
  final VoidCallback? onAction;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Card(
      color: theme.colorScheme.error.withValues(alpha: 0.12),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(color: theme.colorScheme.error.withValues(alpha: 0.4)),
      ),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Icon(icon, color: theme.colorScheme.error),
            const SizedBox(width: 10),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(text, style: theme.textTheme.bodyMedium),
                  if (actionLabel != null && onAction != null) ...[
                    const SizedBox(height: 6),
                    TextButton(
                      onPressed: onAction,
                      style: TextButton.styleFrom(
                        padding: EdgeInsets.zero,
                        minimumSize: const Size(0, 32),
                      ),
                      child: Text(actionLabel!),
                    ),
                  ],
                ],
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
        Flexible(
          child: Text(
            value,
            textAlign: TextAlign.end,
            style: theme.textTheme.titleSmall,
          ),
        ),
      ],
    );
  }
}
