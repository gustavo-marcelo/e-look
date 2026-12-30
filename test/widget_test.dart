import 'dart:async';

import 'package:e_look/app.dart';
import 'package:e_look/core/bridge/elook_bridge.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'support/fake_elook_api.dart';

void main() {
  late FakeElookApi api;

  setUp(() {
    api = FakeElookApi();
    ElookBridge.overrideForTesting(api);
  });

  tearDown(() async {
    ElookBridge.resetForTesting();
    await api.dispose();
  });

  Future<void> pumpApp(WidgetTester tester) async {
    tester.view.physicalSize = const Size(900, 1800);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    await tester.pumpWidget(const ProviderScope(child: ElookApp()));
    await tester.pumpAndSettle();
  }

  testWidgets('exibe a tela inicial e a navegação principal', (tester) async {
    await pumpApp(tester);

    expect(find.text('e-look'), findsOneWidget);
    expect(find.text('Proteção desativada'), findsOneWidget);
    expect(find.text('Ativar proteção'), findsOneWidget);
    expect(find.text('Início'), findsOneWidget);
    expect(find.text('Log / Bloqueados'), findsOneWidget);
    expect(find.text('Ajustes'), findsOneWidget);
  });

  testWidgets('abre tela Sobre com foco em privacidade', (tester) async {
    await pumpApp(tester);

    await tester.tap(find.byTooltip('Sobre e privacidade'));
    await tester.pumpAndSettle();

    expect(find.text('Sobre o e-look'), findsOneWidget);
    expect(find.text('Nada é coletado'), findsOneWidget);
    expect(find.textContaining('não coleta'), findsOneWidget);
    expect(find.text('O que fica só no seu aparelho'), findsOneWidget);
    expect(find.text('O que sai do aparelho'), findsOneWidget);

    await tester.tap(find.byType(BackButton));
    await tester.pumpAndSettle();
    expect(find.text('Proteção desativada'), findsOneWidget);
  });

  testWidgets('aba Sobre no menu inferior exibe desenvolvedor e contato', (
    tester,
  ) async {
    await pumpApp(tester);

    await tester.tap(find.text('Sobre'));
    await tester.pumpAndSettle();

    expect(find.text('Sobre o e-look'), findsOneWidget);
    expect(find.text('Nada é coletado'), findsOneWidget);
    expect(find.text('Gustavo Marcelo Costa'), findsOneWidget);
    expect(find.text('gustavo@espalha.ai'), findsOneWidget);
  });

  testWidgets('ativa e para a proteção com consentimento', (tester) async {
    await pumpApp(tester);

    await tester.tap(find.text('Ativar proteção'));
    await tester.pumpAndSettle();

    expect(api.calls, contains('requestNotificationPermission'));
    expect(api.calls, contains('startProtection'));
    expect(find.text('Proteção ativa'), findsOneWidget);
    expect(find.text('Parar proteção'), findsOneWidget);

    await tester.tap(find.text('Parar proteção'));
    await tester.pumpAndSettle();
    expect(api.calls, contains('stopProtection'));
    expect(find.text('Proteção desativada'), findsOneWidget);
  });

  testWidgets('parar mostra estado parando e ignora cliques repetidos', (
    tester,
  ) async {
    await pumpApp(tester);
    await tester.tap(find.text('Ativar proteção'));
    await tester.pumpAndSettle();
    expect(find.text('Proteção ativa'), findsOneWidget);

    api.stopGate = Completer<void>();
    await tester.tap(find.text('Parar proteção'));
    await tester.pump();
    await tester.pump();

    expect(find.text('Parando proteção…'), findsOneWidget);
    expect(find.text('Parando…'), findsOneWidget);
    final button = tester.widget<FilledButton>(
      find.widgetWithText(FilledButton, 'Parando…'),
    );
    expect(button.onPressed, isNull);

    await tester.tap(find.text('Parando…'), warnIfMissed: false);
    await tester.pump();
    expect(api.calls.where((call) => call == 'stopProtection').length, 1);

    api.stopGate!.complete();
    await tester.pumpAndSettle();
    expect(find.text('Proteção desativada'), findsOneWidget);
    expect(find.text('Ativar proteção'), findsOneWidget);
  });

  testWidgets('informa quando o consentimento VPN é negado', (tester) async {
    api.consentGranted = false;
    await pumpApp(tester);

    await tester.tap(find.text('Ativar proteção'));
    await tester.pumpAndSettle();

    expect(api.calls, isNot(contains('startProtection')));
    expect(find.textContaining('Permita a conexão VPN'), findsOneWidget);
  });

  testWidgets('navega para a aba de log e bloqueios', (tester) async {
    await pumpApp(tester);

    await tester.tap(find.text('Log / Bloqueados'));
    await tester.pumpAndSettle();

    expect(find.text('Log e bloqueios'), findsOneWidget);
    expect(find.textContaining('Log de requisições'), findsOneWidget);
    expect(find.text('Sites bloqueados'), findsOneWidget);
  });

  testWidgets('atalhos da Home abrem Log e Sites bloqueados', (tester) async {
    await pumpApp(tester);

    await tester.tap(find.widgetWithText(OutlinedButton, 'Bloqueados'));
    await tester.pumpAndSettle();
    expect(find.text('Adicionar domínio'), findsOneWidget);

    await tester.tap(find.text('Início'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(OutlinedButton, 'Log'));
    await tester.pumpAndSettle();
    expect(find.text('Todos'), findsOneWidget);
  });

  testWidgets('log lista consultas, filtra por ação e busca por texto', (
    tester,
  ) async {
    api.seedLog(
      domain: 'ads.example.com',
      action: DnsAction.blocked,
      appLabel: 'Navegador',
      packageName: 'com.android.chrome',
      matchedRuleId: 1,
      detail: 'ads.example.com',
    );
    api.seedLog(
      domain: 'example.com',
      action: DnsAction.allowed,
      appLabel: 'Sistema',
      packageName: 'com.android.systemui',
    );
    await pumpApp(tester);

    await tester.tap(find.text('Log / Bloqueados'));
    await tester.pumpAndSettle();

    expect(find.text('ads.example.com'), findsOneWidget);
    expect(find.text('example.com'), findsOneWidget);
    expect(find.text('BLOQUEADO'), findsOneWidget);
    expect(find.text('PERMITIDO'), findsOneWidget);
    expect(find.textContaining('Navegador'), findsOneWidget);

    await tester.tap(find.widgetWithText(ChoiceChip, 'Bloqueados'));
    await tester.pumpAndSettle();
    expect(find.text('ads.example.com'), findsOneWidget);
    expect(find.text('example.com'), findsNothing);

    await tester.tap(find.widgetWithText(ChoiceChip, 'Permitidos'));
    await tester.pumpAndSettle();
    expect(find.text('ads.example.com'), findsNothing);
    expect(find.text('example.com'), findsOneWidget);

    await tester.tap(find.widgetWithText(ChoiceChip, 'Todos'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField).first, 'ads');
    await tester.pump(const Duration(milliseconds: 350));
    await tester.pumpAndSettle();
    expect(find.text('ads.example.com'), findsOneWidget);
    expect(find.text('example.com'), findsNothing);
  });

  testWidgets('detalhe da consulta permite adicionar exceção', (tester) async {
    api.seedRule(domain: 'ads.example.com');
    api.seedLog(
      domain: 'ads.example.com',
      action: DnsAction.blocked,
      appLabel: 'Navegador',
      packageName: 'com.android.chrome',
      matchedRuleId: 1,
    );
    await pumpApp(tester);
    await tester.tap(find.text('Log / Bloqueados'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('ads.example.com'));
    await tester.pumpAndSettle();
    expect(find.text('Latência'), findsOneWidget);
    expect(find.text('com.android.chrome'), findsOneWidget);

    await tester.tap(find.text('Permitir domínio'));
    await tester.pumpAndSettle();

    expect(api.lastAddedDomain, 'ads.example.com');
    expect(
      api.domainRules.any((r) => r.domain == 'ads.example.com' && r.isAllowed),
      isTrue,
    );
    expect(find.textContaining('allowlist'), findsOneWidget);
  });

  testWidgets('log em tempo real adiciona novas consultas à lista', (
    tester,
  ) async {
    await pumpApp(tester);
    await tester.tap(find.text('Log / Bloqueados'));
    await tester.pumpAndSettle();
    expect(find.textContaining('Nenhuma consulta registrada'), findsOneWidget);

    api.emitLog(
      DnsLogEntryDto(
        id: 99,
        timestampMs: 1_700_000_000_000,
        domain: 'ao-vivo.example.com',
        qtype: 'AAAA',
        action: DnsAction.allowed,
        latencyMs: 12,
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('ao-vivo.example.com'), findsOneWidget);
    expect(find.text('PERMITIDO'), findsOneWidget);
  });

  testWidgets('sites bloqueados alterna regra, adiciona domínio e importa', (
    tester,
  ) async {
    api.seedRule(domain: 'doubleclick.net');
    api.seedRule(
      domain: 'example.com',
      source: DomainSource.user,
      isAllowed: true,
      category: 'user',
    );
    await pumpApp(tester);
    await tester.tap(find.text('Log / Bloqueados'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Sites bloqueados'));
    await tester.pumpAndSettle();

    expect(find.text('2 regras'), findsOneWidget);
    expect(find.text('doubleclick.net'), findsOneWidget);
    expect(find.text('example.com'), findsOneWidget);

    await tester.tap(find.byType(Switch).first);
    await tester.pumpAndSettle();
    expect(api.domainRules.first.enabled, isFalse);

    await tester.tap(find.text('Adicionar domínio'));
    await tester.pumpAndSettle();
    await tester.enterText(
      find
          .descendant(
            of: find.byType(AlertDialog),
            matching: find.byType(TextField),
          )
          .first,
      'meusite.com',
    );
    await tester.tap(find.widgetWithText(FilledButton, 'Adicionar'));
    await tester.pumpAndSettle();
    expect(api.lastAddedDomain, 'meusite.com');
    expect(find.text('meusite.com'), findsOneWidget);

    // Aguarda o SnackBar desaparecer para não cobrir o botão de importação.
    await tester.pump(const Duration(seconds: 5));
    await tester.pumpAndSettle();
    api.pickedFileContent = '0.0.0.0 importado.com\n';
    await tester.tap(find.text('Importar hosts'));
    await tester.pumpAndSettle();
    expect(api.calls, contains('pickHostsFile'));
    expect(find.textContaining('1 domínios importados'), findsOneWidget);
    expect(find.text('importado.com'), findsOneWidget);
  });

  testWidgets('configurações salva upstream, privacidade e boot', (
    tester,
  ) async {
    await pumpApp(tester);
    await tester.tap(find.text('Ajustes'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('UDP'));
    await tester.pumpAndSettle();
    final endpointField = tester.widget<TextField>(
      find.widgetWithText(TextField, 'Endereço do resolvedor'),
    );
    expect(endpointField.controller?.text, '1.1.1.1:53');

    await tester.tap(find.text('Registrar domínios permitidos'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Iniciar após reiniciar o celular'));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Salvar alterações'));
    await tester.pumpAndSettle();

    expect(api.calls, contains('setSettings'));
    expect(api.settings.upstreamType, UpstreamType.udp);
    expect(api.settings.upstreamEndpoint, '1.1.1.1:53');
    expect(api.settings.logAllowedQueries, isFalse);
    expect(api.settings.autoStartOnBoot, isTrue);
    expect(find.text('Configurações salvas.'), findsOneWidget);
  });

  testWidgets('atualiza a lista de bloqueios pelo StevenBlack', (tester) async {
    await pumpApp(tester);
    await tester.tap(find.text('Ajustes'));
    await tester.pumpAndSettle();

    final settingsScrollable = find
        .descendant(
          of: find.byType(ListView),
          matching: find.byType(Scrollable),
        )
        .first;
    await tester.scrollUntilVisible(
      find.text('Atualizar lista (StevenBlack)'),
      250,
      scrollable: settingsScrollable,
    );
    await tester.drag(find.byType(ListView), const Offset(0, -150));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Atualizar lista (StevenBlack)'));
    await tester.pumpAndSettle();

    expect(api.calls, contains('updateBlocklist'));
    expect(find.textContaining('Lista atualizada: 85.523'), findsOneWidget);
    expect(
      find.text('Fonte: StevenBlack/hosts (atualizada online)'),
      findsOneWidget,
    );
  });

  testWidgets('configurações solicita isenção da bateria', (tester) async {
    await pumpApp(tester);
    await tester.tap(find.text('Ajustes'));
    await tester.pumpAndSettle();

    await tester.tap(find.widgetWithText(TextButton, 'Solicitar'));
    await tester.pumpAndSettle();

    expect(api.batteryExempt, isTrue);
    expect(find.textContaining('isento da otimização'), findsOneWidget);
  });
}
