import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'core/theme/app_theme.dart';
import 'presentation/about/about_screen.dart';
import 'presentation/home/home_screen.dart';
import 'presentation/log/log_blocos_screen.dart';
import 'presentation/settings/settings_screen.dart';

class ElookApp extends StatefulWidget {
  const ElookApp({super.key});

  @override
  State<ElookApp> createState() => _ElookAppState();
}

class _ElookAppState extends State<ElookApp>
    with SingleTickerProviderStateMixin {
  int _selectedIndex = 0;
  late final TabController _logTabController;

  @override
  void initState() {
    super.initState();
    _logTabController = TabController(length: 2, vsync: this);
  }

  @override
  void dispose() {
    _logTabController.dispose();
    super.dispose();
  }

  void _openLogTab(int tabIndex) {
    setState(() {
      _selectedIndex = 1;
      _logTabController.index = tabIndex;
    });
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'e-look',
      debugShowCheckedModeBanner: false,
      theme: AppTheme.light(),
      darkTheme: AppTheme.dark(),
      // Identidade visual oficial é dark-first (docs/paleta-cores.md).
      themeMode: ThemeMode.dark,
      localizationsDelegates: const [
        GlobalMaterialLocalizations.delegate,
        GlobalWidgetsLocalizations.delegate,
        GlobalCupertinoLocalizations.delegate,
      ],
      supportedLocales: const [Locale('pt', 'BR')],
      home: Scaffold(
        body: IndexedStack(
          index: _selectedIndex,
          children: [
            HomeScreen(
              onOpenLog: () => _openLogTab(0),
              onOpenBlocked: () => _openLogTab(1),
            ),
            LogBlocosScreen(tabController: _logTabController),
            const SettingsScreen(),
            const AboutScreen(),
          ],
        ),
        bottomNavigationBar: NavigationBar(
          selectedIndex: _selectedIndex,
          onDestinationSelected: (index) =>
              setState(() => _selectedIndex = index),
          destinations: const [
            NavigationDestination(
              icon: Icon(Icons.shield_outlined),
              selectedIcon: Icon(Icons.shield),
              label: 'Início',
            ),
            NavigationDestination(
              icon: Icon(Icons.list_alt_outlined),
              selectedIcon: Icon(Icons.list_alt),
              label: 'Log / Bloqueados',
            ),
            NavigationDestination(
              icon: Icon(Icons.settings_outlined),
              selectedIcon: Icon(Icons.settings),
              label: 'Ajustes',
            ),
            NavigationDestination(
              icon: Icon(Icons.info_outline),
              selectedIcon: Icon(Icons.info),
              label: 'Sobre',
            ),
          ],
        ),
      ),
    );
  }
}
