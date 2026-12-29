/// Constantes gerais do e-look.
abstract final class AppConstants {
  static const String appName = 'e-look';

  /// Resolvedores sugeridos na configuração (Fase 3).
  static const Map<String, String> upstreamPresets = {
    'Cloudflare (DoH)': 'https://1.1.1.1/dns-query',
    'Quad9 (DoH)': 'https://dns.quad9.net:5053/dns-query',
    'Google (DoH)': 'https://dns.google/dns-query',
  };

  static const int defaultLogRetentionDays = 7;
  static const int defaultMaxLogEntries = 5000;
}
