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
    await ElookBridge.api.startProtection();
  }

  static Future<void> stop() => ElookBridge.api.stopProtection();
}
