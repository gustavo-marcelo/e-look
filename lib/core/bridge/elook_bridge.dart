import 'elook_api.g.dart';

export 'elook_api.g.dart';

/// Acesso tipado ao módulo nativo Android.
abstract final class ElookBridge {
  static final ElookHostApi api = ElookHostApi();

  static Stream<VpnStatus> get status => api.watchStatus();

  static Stream<DnsLogEntryDto> get logs => api.watchLogs();
}
