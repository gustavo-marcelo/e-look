import 'dart:async';
import 'dart:io';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/bridge/elook_bridge.dart';
import '../../core/formatting.dart';
import '../../domain/upstream_presets.dart';
import '../about/about_screen.dart';
import '../home/vpn_controller.dart';
import 'settings_controller.dart';

class SettingsScreen extends ConsumerStatefulWidget {
  const SettingsScreen({super.key});

  @override
  ConsumerState<SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends ConsumerState<SettingsScreen> {
  final _endpointController = TextEditingController();
  final _blockedTestController = TextEditingController(text: 'doubleclick.net');
  final _allowedTestController = TextEditingController(text: 'example.com');

  UpstreamType _upstreamType = UpstreamType.doh;
  bool _logAllowedQueries = true;
  int _retentionDays = 7;
  int _maxEntries = 5000;
  bool _autoStartOnBoot = false;
  bool _dirty = false;
  bool _initialized = false;
  bool _saving = false;
  bool _requestingBattery = false;
  bool _updatingBlocklist = false;
  bool _testing = false;
  String? _testResult;

  static const _retentionOptions = [1, 3, 7, 14, 30];
  static const _maxEntriesOptions = [1000, 2500, 5000, 10000, 25000, 50000];

  @override
  void dispose() {
    _endpointController.dispose();
    _blockedTestController.dispose();
    _allowedTestController.dispose();
    super.dispose();
  }

  void _syncFrom(AppSettingsDto settings) {
    _upstreamType = settings.upstreamType;
    _endpointController.text = settings.upstreamEndpoint;
    _logAllowedQueries = settings.logAllowedQueries;
    _retentionDays =
        _retentionOptions.contains(settings.logRetentionDays.toInt())
        ? settings.logRetentionDays.toInt()
        : 7;
    _maxEntries = _maxEntriesOptions.contains(settings.maxLogEntries.toInt())
        ? settings.maxLogEntries.toInt()
        : 5000;
    _autoStartOnBoot = settings.autoStartOnBoot;
    _dirty = false;
    _initialized = true;
  }

  void _markDirty(VoidCallback change) {
    setState(() {
      change();
      _dirty = true;
    });
  }

  Future<void> _save() async {
    final endpoint = _endpointController.text.trim();
    if (endpoint.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Informe o endereço do resolvedor DNS.')),
      );
      return;
    }
    final current = ref.read(settingsProvider).value ?? defaultSettings();
    final updated = AppSettingsDto(
      upstreamType: _upstreamType,
      upstreamEndpoint: endpoint,
      logAllowedQueries: _logAllowedQueries,
      logRetentionDays: _retentionDays,
      maxLogEntries: _maxEntries,
      autoStartOnBoot: _autoStartOnBoot,
      batteryOptimizationExempt: current.batteryOptimizationExempt,
    );
    setState(() => _saving = true);
    try {
      await ref.read(settingsProvider.notifier).save(updated);
      if (!mounted) return;
      setState(() {
        _dirty = false;
        _saving = false;
      });
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(const SnackBar(content: Text('Configurações salvas.')));
    } on Object catch (error) {
      if (!mounted) return;
      setState(() => _saving = false);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Não foi possível salvar: $error')),
      );
    }
  }

  Future<void> _requestBatteryExemption() async {
    if (_requestingBattery) return;
    setState(() => _requestingBattery = true);
    try {
      final granted = await ref
          .read(settingsProvider.notifier)
          .requestBatteryExemption();
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            granted
                ? 'e-look isento da otimização de bateria.'
                : 'Isenção não concedida. O Android pode encerrar o serviço em segundo plano.',
          ),
        ),
      );
    } on Object catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Não foi possível solicitar: $error')),
      );
    } finally {
      if (mounted) setState(() => _requestingBattery = false);
    }
  }

  Future<void> _updateBlocklist() async {
    if (_updatingBlocklist) return;
    setState(() => _updatingBlocklist = true);
    try {
      final info = await ElookBridge.api.updateBlocklist();
      if (!mounted) return;
      ref.invalidate(blocklistInfoProvider);
      ref.invalidate(domainSummaryProvider);
      setState(() => _updatingBlocklist = false);
      final numberFormat = NumberFormat.decimalPattern('pt_BR');
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            'Lista atualizada: ${numberFormat.format(info.domains)} domínios bloqueados.',
          ),
        ),
      );
    } on Object catch (error) {
      if (!mounted) return;
      setState(() => _updatingBlocklist = false);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Não foi possível atualizar a lista: $error')),
      );
    }
  }

  Future<void> _runDiagnostic() async {
    final blockedDomain = _blockedTestController.text.trim();
    final allowedDomain = _allowedTestController.text.trim();
    if (blockedDomain.isEmpty || allowedDomain.isEmpty) {
      setState(() => _testResult = 'Informe os dois domínios para o teste.');
      return;
    }
    setState(() {
      _testing = true;
      _testResult = null;
    });
    final blocked = await _lookup(blockedDomain);
    final allowed = await _lookup(allowedDomain);
    if (!mounted) return;
    final status = ref.read(vpnStatusProvider).value;
    setState(() {
      _testing = false;
      _testResult =
          '${status?.state == ProtectionState.active ? '' : 'Atenção: proteção desativada — o teste usou o DNS do sistema.\n'}'
          'Bloqueado ($blockedDomain): $blocked\n'
          'Permitido ($allowedDomain): $allowed';
    });
  }

  Future<String> _lookup(String domain) async {
    try {
      final addresses = await InternetAddress.lookup(
        domain,
      ).timeout(const Duration(seconds: 5));
      if (addresses.isEmpty) return 'sem resposta';
      return 'resolveu para ${addresses.map((a) => a.address).join(', ')}';
    } on SocketException {
      return 'não encontrado (NXDOMAIN)';
    } on TimeoutException {
      return 'tempo esgotado';
    } on Object catch (error) {
      return 'erro: $error';
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final settingsAsync = ref.watch(settingsProvider);
    final settings = settingsAsync.value;
    final blocklistInfo = ref.watch(blocklistInfoProvider).value;

    ref.listen<AsyncValue<AppSettingsDto>>(settingsProvider, (previous, next) {
      final value = next.value;
      if (value != null && !_dirty && !_initialized) {
        setState(() => _syncFrom(value));
      }
    });

    if (settings != null && !_initialized) {
      _syncFrom(settings);
    }

    return Scaffold(
      appBar: AppBar(title: const Text('Configurações')),
      body: settingsAsync.when(
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (error, _) => Center(
          child: Padding(
            padding: const EdgeInsets.all(32),
            child: Text('Não foi possível carregar as configurações: $error'),
          ),
        ),
        data: (value) {
          return Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 900),
              child: Column(
                children: [
                  Expanded(
                    child: ListView(
                      padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
                      children: [
                        _SectionTitle(
                          icon: Icons.dns_outlined,
                          title: 'Resolvedor DNS (upstream)',
                        ),
                        const SizedBox(height: 8),
                        Card(
                          child: Padding(
                            padding: const EdgeInsets.all(16),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                SegmentedButton<UpstreamType>(
                                  segments: const [
                                    ButtonSegment(
                                      value: UpstreamType.doh,
                                      label: Text('DoH'),
                                    ),
                                    ButtonSegment(
                                      value: UpstreamType.dot,
                                      label: Text('DoT'),
                                    ),
                                    ButtonSegment(
                                      value: UpstreamType.udp,
                                      label: Text('UDP'),
                                    ),
                                  ],
                                  selected: {_upstreamType},
                                  onSelectionChanged: (selection) {
                                    final type = selection.first;
                                    _markDirty(() {
                                      _upstreamType = type;
                                      if (!upstreamPresets.any(
                                        (p) =>
                                            p.type == type &&
                                            p.endpoint ==
                                                _endpointController.text.trim(),
                                      )) {
                                        _endpointController.text =
                                            defaultEndpointFor(type);
                                      }
                                    });
                                  },
                                ),
                                const SizedBox(height: 12),
                                Text(
                                  'Presets',
                                  style: theme.textTheme.labelLarge?.copyWith(
                                    color: theme.colorScheme.onSurfaceVariant,
                                  ),
                                ),
                                const SizedBox(height: 6),
                                Wrap(
                                  spacing: 8,
                                  runSpacing: 6,
                                  children: [
                                    for (final preset in presetsFor(
                                      _upstreamType,
                                    ))
                                      ChoiceChip(
                                        label: Text(preset.name),
                                        tooltip: preset.endpoint,
                                        selected:
                                            _endpointController.text.trim() ==
                                            preset.endpoint,
                                        onSelected: (_) => _markDirty(() {
                                          _endpointController.text =
                                              preset.endpoint;
                                        }),
                                      ),
                                  ],
                                ),
                                const SizedBox(height: 12),
                                TextField(
                                  controller: _endpointController,
                                  onChanged: (_) {
                                    if (!_dirty) setState(() => _dirty = true);
                                  },
                                  keyboardType: TextInputType.url,
                                  decoration: InputDecoration(
                                    labelText: 'Endereço do resolvedor',
                                    hintText: switch (_upstreamType) {
                                      UpstreamType.doh =>
                                        'https://dns.exemplo.com/dns-query',
                                      UpstreamType.dot => 'dns.exemplo.com:853',
                                      UpstreamType.udp => '1.1.1.1:53',
                                    },
                                    border: OutlineInputBorder(
                                      borderRadius: BorderRadius.circular(12),
                                    ),
                                  ),
                                ),
                                const SizedBox(height: 8),
                                Text(
                                  switch (_upstreamType) {
                                    UpstreamType.doh =>
                                      'Consultas permitidas são enviadas por HTTPS (DoH).',
                                    UpstreamType.dot =>
                                      'Consultas permitidas são enviadas por TLS na porta 853 (DoT).',
                                    UpstreamType.udp =>
                                      'Consultas permitidas são enviadas em UDP/53 sem criptografia.',
                                  },
                                  style: theme.textTheme.bodySmall?.copyWith(
                                    color: theme.colorScheme.onSurfaceVariant,
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                        const SizedBox(height: 20),
                        _SectionTitle(
                          icon: Icons.privacy_tip_outlined,
                          title: 'Privacidade e log',
                        ),
                        const SizedBox(height: 8),
                        Card(
                          child: Column(
                            children: [
                              SwitchListTile(
                                title: const Text(
                                  'Registrar domínios permitidos',
                                ),
                                subtitle: const Text(
                                  'Desligado, apenas bloqueios e erros são registrados.',
                                ),
                                value: _logAllowedQueries,
                                onChanged: (value) => _markDirty(() {
                                  _logAllowedQueries = value;
                                }),
                              ),
                              const Divider(height: 1),
                              ListTile(
                                title: const Text('Retenção do log'),
                                trailing: DropdownButton<int>(
                                  value: _retentionDays,
                                  underline: const SizedBox.shrink(),
                                  items: [
                                    for (final days in _retentionOptions)
                                      DropdownMenuItem(
                                        value: days,
                                        child: Text(
                                          days == 1 ? '1 dia' : '$days dias',
                                        ),
                                      ),
                                  ],
                                  onChanged: (value) {
                                    if (value != null) {
                                      _markDirty(() => _retentionDays = value);
                                    }
                                  },
                                ),
                              ),
                              ListTile(
                                title: const Text('Máximo de registros'),
                                trailing: DropdownButton<int>(
                                  value: _maxEntries,
                                  underline: const SizedBox.shrink(),
                                  items: [
                                    for (final max in _maxEntriesOptions)
                                      DropdownMenuItem(
                                        value: max,
                                        child: Text(
                                          max.toString().replaceAllMapped(
                                            RegExp(r'\B(?=(\d{3})+(?!\d))'),
                                            (_) => '.',
                                          ),
                                        ),
                                      ),
                                  ],
                                  onChanged: (value) {
                                    if (value != null) {
                                      _markDirty(() => _maxEntries = value);
                                    }
                                  },
                                ),
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 20),
                        _SectionTitle(
                          icon: Icons.power_settings_new,
                          title: 'Inicialização e bateria',
                        ),
                        const SizedBox(height: 8),
                        Card(
                          child: Column(
                            children: [
                              SwitchListTile(
                                title: const Text(
                                  'Iniciar após reiniciar o celular',
                                ),
                                subtitle: const Text(
                                  'Desligado por padrão. Requer consentimento VPN já concedido.',
                                ),
                                value: _autoStartOnBoot,
                                onChanged: (value) => _markDirty(() {
                                  _autoStartOnBoot = value;
                                }),
                              ),
                              const Divider(height: 1),
                              ListTile(
                                leading: Icon(
                                  value.batteryOptimizationExempt
                                      ? Icons.battery_charging_full
                                      : Icons.battery_alert_outlined,
                                  color: value.batteryOptimizationExempt
                                      ? theme.colorScheme.secondary
                                      : theme.colorScheme.primary,
                                ),
                                title: const Text('Otimização de bateria'),
                                subtitle: Text(
                                  value.batteryOptimizationExempt
                                      ? 'e-look isento: o serviço permanece estável em segundo plano.'
                                      : 'Sem isenção, o Android pode encerrar a proteção em segundo plano.',
                                ),
                                trailing: value.batteryOptimizationExempt
                                    ? null
                                    : TextButton(
                                        onPressed: _requestingBattery
                                            ? null
                                            : _requestBatteryExemption,
                                        child: const Text('Solicitar'),
                                      ),
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 20),
                        _SectionTitle(
                          icon: Icons.health_and_safety_outlined,
                          title: 'Diagnóstico',
                        ),
                        const SizedBox(height: 8),
                        Card(
                          child: Padding(
                            padding: const EdgeInsets.all(16),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                const Text(
                                  'Testa a resolução com o DNS atual do dispositivo. '
                                  'Com a proteção ativa, o domínio bloqueado deve falhar e o permitido deve resolver.',
                                ),
                                const SizedBox(height: 12),
                                TextField(
                                  controller: _blockedTestController,
                                  keyboardType: TextInputType.url,
                                  decoration: const InputDecoration(
                                    labelText: 'Domínio que deve ser bloqueado',
                                    border: OutlineInputBorder(),
                                  ),
                                ),
                                const SizedBox(height: 10),
                                TextField(
                                  controller: _allowedTestController,
                                  keyboardType: TextInputType.url,
                                  decoration: const InputDecoration(
                                    labelText: 'Domínio que deve resolver',
                                    border: OutlineInputBorder(),
                                  ),
                                ),
                                const SizedBox(height: 12),
                                FilledButton.tonalIcon(
                                  onPressed: _testing ? null : _runDiagnostic,
                                  icon: _testing
                                      ? const SizedBox(
                                          width: 16,
                                          height: 16,
                                          child: CircularProgressIndicator(
                                            strokeWidth: 2,
                                          ),
                                        )
                                      : const Icon(Icons.play_circle_outline),
                                  label: const Text('Testar resolução'),
                                ),
                                if (_testResult != null) ...[
                                  const SizedBox(height: 12),
                                  SelectableText(
                                    _testResult!,
                                    style: theme.textTheme.bodyMedium,
                                  ),
                                ],
                              ],
                            ),
                          ),
                        ),
                        const SizedBox(height: 20),
                        _SectionTitle(
                          icon: Icons.public_outlined,
                          title: 'Lista de bloqueios (StevenBlack)',
                        ),
                        const SizedBox(height: 8),
                        Card(
                          child: Padding(
                            padding: const EdgeInsets.all(16),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Row(
                                  children: [
                                    Icon(
                                      Icons.shield_outlined,
                                      color: theme.colorScheme.secondary,
                                    ),
                                    const SizedBox(width: 10),
                                    Expanded(
                                      child: Text(
                                        blocklistInfo == null
                                            ? 'Carregando informações da lista…'
                                            : '${NumberFormat.decimalPattern('pt_BR').format(blocklistInfo.domains)} domínios bloqueados',
                                        style: theme.textTheme.titleMedium,
                                      ),
                                    ),
                                  ],
                                ),
                                const SizedBox(height: 8),
                                Text(
                                  blocklistInfo?.source == 'online'
                                      ? 'Fonte: StevenBlack/hosts (atualizada online)'
                                      : 'Fonte: StevenBlack/hosts (lista embutida no APK)',
                                  style: theme.textTheme.bodyMedium?.copyWith(
                                    color: theme.colorScheme.onSurfaceVariant,
                                  ),
                                ),
                                if (blocklistInfo?.updatedAtMs != null) ...[
                                  const SizedBox(height: 4),
                                  Text(
                                    'Última atualização: ${formatDateTime(blocklistInfo!.updatedAtMs!)}',
                                    style: theme.textTheme.bodySmall?.copyWith(
                                      color: theme.colorScheme.onSurfaceVariant,
                                    ),
                                  ),
                                ],
                                const SizedBox(height: 12),
                                FilledButton.tonalIcon(
                                  onPressed: _updatingBlocklist
                                      ? null
                                      : _updateBlocklist,
                                  icon: _updatingBlocklist
                                      ? const SizedBox(
                                          width: 16,
                                          height: 16,
                                          child: CircularProgressIndicator(
                                            strokeWidth: 2,
                                          ),
                                        )
                                      : const Icon(Icons.refresh),
                                  label: Text(
                                    _updatingBlocklist
                                        ? 'Atualizando lista…'
                                        : 'Atualizar lista (StevenBlack)',
                                  ),
                                ),
                                const SizedBox(height: 8),
                                Text(
                                  'Baixa a versão mais recente de StevenBlack/hosts por HTTPS e aplica na hora, '
                                  'mantendo suas regras e exceções. Requer conexão com a internet. '
                                  'Licença MIT e fontes de terceiros atribuídas.',
                                  style: theme.textTheme.bodySmall?.copyWith(
                                    color: theme.colorScheme.onSurfaceVariant,
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                        const SizedBox(height: 20),
                        _SectionTitle(icon: Icons.info_outline, title: 'Sobre'),
                        const SizedBox(height: 8),
                        Card(
                          child: ListTile(
                            leading: Icon(
                              Icons.privacy_tip_outlined,
                              color: theme.colorScheme.secondary,
                            ),
                            title: const Text('Sobre o e-look e privacidade'),
                            subtitle: const Text(
                              'Nada é coletado: o que fica no aparelho, o que sai e limitações.',
                            ),
                            trailing: const Icon(Icons.chevron_right),
                            onTap: () => Navigator.of(context).push(
                              MaterialPageRoute<void>(
                                builder: (_) => const AboutScreen(),
                              ),
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                  SafeArea(
                    top: false,
                    child: Padding(
                      padding: const EdgeInsets.fromLTRB(16, 8, 16, 12),
                      child: FilledButton.icon(
                        onPressed: (_dirty && !_saving) ? _save : null,
                        icon: _saving
                            ? const SizedBox(
                                width: 18,
                                height: 18,
                                child: CircularProgressIndicator(
                                  strokeWidth: 2,
                                ),
                              )
                            : const Icon(Icons.save_outlined),
                        label: Text(
                          _dirty ? 'Salvar alterações' : 'Tudo salvo',
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          );
        },
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle({required this.icon, required this.title});

  final IconData icon;
  final String title;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Row(
      children: [
        Icon(icon, color: theme.colorScheme.secondary, size: 20),
        const SizedBox(width: 8),
        Text(title, style: theme.textTheme.titleMedium),
      ],
    );
  }
}
