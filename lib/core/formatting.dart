import 'package:intl/intl.dart';

import 'bridge/elook_api.g.dart';

final _timeFormat = DateFormat('HH:mm:ss');
final _dateTimeFormat = DateFormat('dd/MM/yyyy HH:mm:ss');

String formatTime(int timestampMs) =>
    _timeFormat.format(DateTime.fromMillisecondsSinceEpoch(timestampMs));

String formatDateTime(int timestampMs) =>
    _dateTimeFormat.format(DateTime.fromMillisecondsSinceEpoch(timestampMs));

String actionLabel(DnsAction action) => switch (action) {
  DnsAction.blocked => 'BLOQUEADO',
  DnsAction.allowed => 'PERMITIDO',
  DnsAction.error => 'ERRO',
};

String sourceLabel(DomainSource source) => switch (source) {
  DomainSource.builtin => 'Embutida',
  DomainSource.api => 'API',
  DomainSource.user => 'Usuária',
  DomainSource.imported => 'Importada',
};

String matchTypeLabel(DomainMatchType type) => switch (type) {
  DomainMatchType.exact => 'Exato',
  DomainMatchType.subdomain => 'Domínio e subdomínios',
  DomainMatchType.wildcard => 'Curinga',
};

String stateLabel(ProtectionState state) => switch (state) {
  ProtectionState.off => 'Proteção desativada',
  ProtectionState.starting => 'Iniciando proteção…',
  ProtectionState.active => 'Proteção ativa',
  ProtectionState.stopping => 'Parando proteção…',
  ProtectionState.revoked => 'Proteção revogada',
  ProtectionState.error => 'Erro na proteção',
};

String appDisplayName({String? appLabel, String? packageName}) {
  if (appLabel != null && appLabel.isNotEmpty) return appLabel;
  if (packageName != null && packageName.isNotEmpty) return packageName;
  return 'App não identificado';
}

String upstreamTypeLabel(UpstreamType type) => switch (type) {
  UpstreamType.doh => 'DoH (HTTPS)',
  UpstreamType.dot => 'DoT (TLS)',
  UpstreamType.udp => 'UDP/53',
};
