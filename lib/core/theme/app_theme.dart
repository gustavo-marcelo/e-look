import 'package:material_ui/material_ui.dart';

/// Tema Material 3 do e-look, baseado em docs/paleta-cores.md.
abstract final class AppTheme {
  static const Color primary = Color(0xFF7C3AED); // Violeta Elétrico
  static const Color secondary = Color(0xFF2DD4BF); // Menta Neon
  static const Color background = Color(0xFF0F0A1F); // Obsidiana Roxa
  static const Color surface = Color(0xFF1E1633); // Ameixa Escura
  static const Color textPrimary = Color(0xFFFFFFFF); // Branco Puro
  static const Color textSecondary = Color(0xFFA79EB8); // Lavanda Acinzentado
  static const Color outline = Color(0x3DA79EB8); // Lavanda 24%
  static const Color error = Color(
    0xFFFF7177,
  ); // Token semântico de erro (dark)

  static ThemeData dark() {
    final colorScheme = ColorScheme.dark(
      primary: primary,
      onPrimary: textPrimary,
      primaryContainer: const Color(0xFF3B1E7A),
      onPrimaryContainer: textPrimary,
      secondary: secondary,
      onSecondary: background,
      secondaryContainer: const Color(0xFF134E4A),
      onSecondaryContainer: const Color(0xFFCCFBF1),
      surface: surface,
      onSurface: textPrimary,
      onSurfaceVariant: textSecondary,
      outline: outline,
      outlineVariant: outline,
      error: error,
      onError: background,
      surfaceTint: primary,
    );

    return _base(colorScheme, background);
  }

  static ThemeData light() {
    const lightBackground = Color(0xFFF7F4FD);
    final colorScheme = ColorScheme.light(
      primary: primary,
      onPrimary: textPrimary,
      primaryContainer: const Color(0xFFEDE4FF),
      onPrimaryContainer: const Color(0xFF2E1065),
      secondary: const Color(0xFF0F766E),
      onSecondary: textPrimary,
      secondaryContainer: const Color(0xFFCCFBF1),
      onSecondaryContainer: const Color(0xFF134E4A),
      surface: Colors.white,
      onSurface: background,
      onSurfaceVariant: const Color(0xFF5B5170),
      outline: const Color(0x665B5170),
      outlineVariant: const Color(0x335B5170),
      error: const Color(0xFFB3261E),
      onError: Colors.white,
      surfaceTint: primary,
    );

    return _base(colorScheme, lightBackground);
  }

  static ThemeData _base(ColorScheme colorScheme, Color scaffoldBackground) {
    return ThemeData(
      useMaterial3: true,
      colorScheme: colorScheme,
      scaffoldBackgroundColor: scaffoldBackground,
      appBarTheme: AppBarTheme(
        centerTitle: false,
        backgroundColor: scaffoldBackground,
        foregroundColor: colorScheme.onSurface,
        surfaceTintColor: Colors.transparent,
      ),
      navigationBarTheme: NavigationBarThemeData(
        backgroundColor: colorScheme.surface,
        indicatorColor: colorScheme.primaryContainer,
      ),
      cardTheme: CardThemeData(
        elevation: 0,
        color: colorScheme.surface,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
          side: BorderSide(color: colorScheme.outlineVariant),
        ),
      ),
      filledButtonTheme: FilledButtonThemeData(
        style: FilledButton.styleFrom(
          minimumSize: const Size.fromHeight(52),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(14),
          ),
        ),
      ),
    );
  }
}
