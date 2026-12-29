import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/bridge/elook_bridge.dart';

/// Estado da proteção, alimentado pelo serviço nativo via Pigeon.
final vpnStatusProvider = StreamProvider<VpnStatus>((ref) async* {
  VpnStatus initial;
  try {
    initial = await ElookBridge.api.getStatus();
  } on Object {
    // Fallback para ambientes sem canal nativo (ex.: testes de widget).
    initial = VpnStatus(
      state: ProtectionState.off,
      upstreamLabel: 'Cloudflare DoH (1.1.1.1)',
      blockedToday: 0,
      queriesToday: 0,
      privateDnsWarning: false,
    );
  }
  yield initial;
  yield* ElookBridge.status;
});

/// Estatísticas persistidas do log (hoje e total).
final logStatsProvider = FutureProvider<LogStats>((ref) async {
  try {
    return await ElookBridge.api.getLogStats();
  } on Object {
    return LogStats(queriesToday: 0, blockedToday: 0, totalEntries: 0);
  }
});

/// Resumo da lista de domínios (total e por origem), sem carregar as regras.
final domainSummaryProvider = FutureProvider<DomainPage>((ref) async {
  try {
    return await ElookBridge.api.getDomains(DomainQuery(limit: 1));
  } on Object {
    return DomainPage(
      items: const [],
      total: 0,
      blockedCount: 0,
      allowedCount: 0,
      builtinCount: 0,
      userCount: 0,
      importedCount: 0,
    );
  }
});

class ProtectionConsentRequired implements Exception {
  const ProtectionConsentRequired();

  @override
  String toString() => 'Consentimento VPN ainda não concedido.';
}

/// Ações de controle da proteção encaminhadas ao módulo nativo.
abstract final class VpnActions {
  static Future<void> start() async {
    final granted = await ElookBridge.api.prepareProtection();
    if (!granted) throw const ProtectionConsentRequired();
    try {
      await ElookBridge.api.requestNotificationPermission();
    } on Object {
      // Notificação negada não impede o funcionamento da VPN.
    }
    await ElookBridge.api.startProtection();
  }

  static Future<void> stop() => ElookBridge.api.stopProtection();
}
