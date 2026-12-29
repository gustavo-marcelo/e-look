import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:e_look/app.dart';

void main() {
  testWidgets('exibe a tela inicial e a navegação principal', (tester) async {
    await tester.pumpWidget(const ProviderScope(child: ElookApp()));
    await tester.pumpAndSettle();

    expect(find.text('e-look'), findsOneWidget);
    expect(find.text('Proteção desativada'), findsOneWidget);
    expect(find.text('Ativar proteção'), findsOneWidget);
    expect(find.text('Início'), findsOneWidget);
    expect(find.text('Log / Bloqueados'), findsOneWidget);
    expect(find.text('Ajustes'), findsOneWidget);
  });

  testWidgets('navega para a aba de log e bloqueios', (tester) async {
    await tester.pumpWidget(const ProviderScope(child: ElookApp()));
    await tester.pumpAndSettle();

    await tester.tap(find.text('Log / Bloqueados'));
    await tester.pumpAndSettle();

    expect(find.text('Log e bloqueios'), findsOneWidget);
    expect(find.textContaining('Log de requisições'), findsOneWidget);
  });
}
