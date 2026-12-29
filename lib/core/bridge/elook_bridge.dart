import 'elook_api.g.dart';

export 'elook_api.g.dart';

/// Acesso tipado ao módulo nativo Android.
abstract final class ElookBridge {
  static final ElookHostApi _defaultApi = ElookHostApi();
  static ElookHostApi? _override;

  static ElookHostApi get api => _override ?? _defaultApi;

  /// Substitui a implementação nativa em testes de widget.
  static void overrideForTesting(ElookHostApi api) {
    _override = api;
  }

  static void resetForTesting() {
    _override = null;
  }

  static Stream<VpnStatus> get status => api.watchStatus();

  static Stream<DnsLogEntryDto> get logs => api.watchLogs();
}
