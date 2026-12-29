import 'package:e_look/core/bridge/elook_api.g.dart';
import 'package:e_look/core/formatting.dart';
import 'package:e_look/domain/upstream_presets.dart';
import 'package:e_look/presentation/log/log_controller.dart';
import 'package:flutter_test/flutter_test.dart';

DnsLogEntryDto _entry({
  String domain = 'ads.example.com',
  DnsAction action = DnsAction.blocked,
  String? appLabel,
  String? packageName,
}) {
  return DnsLogEntryDto(
    id: 1,
    timestampMs: 0,
    domain: domain,
    qtype: 'A',
    action: action,
    uid: 10123,
    packageName: packageName,
    appLabel: appLabel,
    latencyMs: 3,
  );
}

void main() {
  group('formatação', () {
    test('rotula ações, origens, tipos e estados em pt-BR', () {
      expect(actionLabel(DnsAction.blocked), 'BLOQUEADO');
      expect(actionLabel(DnsAction.allowed), 'PERMITIDO');
      expect(actionLabel(DnsAction.error), 'ERRO');
      expect(sourceLabel(DomainSource.builtin), 'Embutida');
      expect(sourceLabel(DomainSource.user), 'Usuária');
      expect(sourceLabel(DomainSource.imported), 'Importada');
      expect(sourceLabel(DomainSource.api), 'API');
      expect(
        matchTypeLabel(DomainMatchType.subdomain),
        'Domínio e subdomínios',
      );
      expect(stateLabel(ProtectionState.active), 'Proteção ativa');
      expect(upstreamTypeLabel(UpstreamType.doh), 'DoH (HTTPS)');
    });

    test('usa fallback para app não identificado', () {
      expect(appDisplayName(), 'App não identificado');
      expect(
        appDisplayName(packageName: 'com.android.chrome'),
        'com.android.chrome',
      );
      expect(
        appDisplayName(
          appLabel: 'Navegador',
          packageName: 'com.android.chrome',
        ),
        'Navegador',
      );
    });

    test('formata horário e data', () {
      expect(formatTime(0), matches(RegExp(r'^\d{2}:\d{2}:\d{2}$')));
      expect(formatDateTime(0), matches(RegExp(r'^\d{2}/\d{2}/\d{4} ')));
    });
  });

  group('presets de upstream', () {
    test('cada protocolo tem presets e endpoint padrão', () {
      for (final type in UpstreamType.values) {
        expect(presetsFor(type), isNotEmpty);
        expect(defaultEndpointFor(type), isNotEmpty);
      }
      expect(defaultEndpointFor(UpstreamType.doh), contains('dns-query'));
      expect(defaultEndpointFor(UpstreamType.dot), contains(':853'));
      expect(defaultEndpointFor(UpstreamType.udp), contains(':53'));
      expect(
        presetsFor(UpstreamType.doh).map((p) => p.name),
        containsAll(['Cloudflare', 'Quad9', 'Google']),
      );
    });
  });

  group('filtro de log', () {
    final blocked = _entry(
      domain: 'ads.example.com',
      appLabel: 'Navegador',
      packageName: 'com.android.chrome',
    );
    final allowed = _entry(
      domain: 'example.com',
      action: DnsAction.allowed,
      appLabel: 'Sistema',
      packageName: 'com.android.systemui',
    );

    test('filtra por ação', () {
      expect(matchesLogFilter(blocked, const LogFilterSpec()), isTrue);
      expect(
        matchesLogFilter(
          allowed,
          const LogFilterSpec(action: LogActionFilter.blocked),
        ),
        isFalse,
      );
      expect(
        matchesLogFilter(
          allowed,
          const LogFilterSpec(action: LogActionFilter.allowed),
        ),
        isTrue,
      );
    });

    test('filtra por texto em domínio e app, sem diferenciar maiúsculas', () {
      expect(
        matchesLogFilter(blocked, const LogFilterSpec(query: 'EXAMPLE')),
        isTrue,
      );
      expect(
        matchesLogFilter(blocked, const LogFilterSpec(query: 'navegador')),
        isTrue,
      );
      expect(
        matchesLogFilter(blocked, const LogFilterSpec(query: 'systemui')),
        isFalse,
      );
    });

    test('filtra por pacote do app', () {
      expect(
        matchesLogFilter(
          blocked,
          const LogFilterSpec(packageName: 'com.android.chrome'),
        ),
        isTrue,
      );
      expect(
        matchesLogFilter(
          allowed,
          const LogFilterSpec(packageName: 'com.android.chrome'),
        ),
        isFalse,
      );
    });

    test('converte filtro de ação para o contrato', () {
      expect(actionToApi(LogActionFilter.all), isNull);
      expect(actionToApi(LogActionFilter.blocked), DnsAction.blocked);
      expect(actionToApi(LogActionFilter.allowed), DnsAction.allowed);
    });
  });
}
