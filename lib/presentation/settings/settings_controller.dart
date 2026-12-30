import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/bridge/elook_bridge.dart';
import '../home/vpn_controller.dart';

AppSettingsDto defaultSettings() => AppSettingsDto(
  upstreamType: UpstreamType.doh,
  upstreamEndpoint: 'https://1.1.1.1/dns-query',
  logAllowedQueries: true,
  logRetentionDays: 7,
  maxLogEntries: 5000,
  autoStartOnBoot: false,
  batteryOptimizationExempt: false,
);

/// Informações da lista de bloqueios ativa (para a seção de atualização).
final blocklistInfoProvider = FutureProvider<BlocklistInfo>((ref) async {
  try {
    return await ElookBridge.api.getBlocklistInfo();
  } on Object {
    return BlocklistInfo(domains: 0, source: 'embedded');
  }
});

final settingsProvider =
    AsyncNotifierProvider<SettingsNotifier, AppSettingsDto>(
      SettingsNotifier.new,
    );

class SettingsNotifier extends AsyncNotifier<AppSettingsDto> {
  @override
  Future<AppSettingsDto> build() async {
    try {
      return await ElookBridge.api.getSettings();
    } on Object {
      // Fallback para testes de widget sem canal nativo.
      return defaultSettings();
    }
  }

  Future<void> save(AppSettingsDto settings) async {
    try {
      await ElookBridge.api.setSettings(settings);
    } on Object {
      // Mantém o estado local mesmo sem canal nativo (testes).
    }
    state = AsyncData(settings);
    ref.invalidate(vpnStatusProvider);
  }

  Future<bool> requestBatteryExemption() async {
    var granted = false;
    try {
      granted = await ElookBridge.api.requestBatteryOptimizationExemption();
      if (!granted) {
        granted = await ElookBridge.api.isBatteryOptimizationExempt();
      }
    } on Object {
      granted = false;
    }
    final current = state.value;
    if (current != null) {
      final updated = AppSettingsDto(
        upstreamType: current.upstreamType,
        upstreamEndpoint: current.upstreamEndpoint,
        logAllowedQueries: current.logAllowedQueries,
        logRetentionDays: current.logRetentionDays,
        maxLogEntries: current.maxLogEntries,
        autoStartOnBoot: current.autoStartOnBoot,
        batteryOptimizationExempt: granted,
      );
      state = AsyncData(updated);
    }
    return granted;
  }
}
