// Copyright (c) 2026 e-look.
// Contrato tipado entre a UI Flutter e o módulo nativo Android.
// Regenerar com: dart run pigeon --input pigeons/elook_api.dart

import 'package:pigeon/pigeon.dart';

@ConfigurePigeon(
  PigeonOptions(
    dartOut: 'lib/core/bridge/elook_api.g.dart',
    dartOptions: DartOptions(),
    kotlinOut: 'android/app/src/main/kotlin/ai/espalha/elook/ElookApi.g.kt',
    kotlinOptions: KotlinOptions(package: 'ai.espalha.elook'),
    dartPackageName: 'e_look',
  ),
)
/// Estado atual da proteção VPN/DNS.
enum ProtectionState { off, starting, active, stopping, revoked, error }

/// Decisão tomada para uma consulta DNS.
enum DnsAction { blocked, allowed, error }

/// Tipo de casamento de uma regra de domínio.
enum DomainMatchType { exact, subdomain, wildcard }

/// Origem de uma regra de domínio.
enum DomainSource { builtin, user, imported }

/// Protocolo usado para encaminhar consultas permitidas.
enum UpstreamType { doh, dot, udp }

class VpnStatus {
  VpnStatus({
    required this.state,
    required this.upstreamLabel,
    required this.blockedToday,
    required this.queriesToday,
    required this.privateDnsWarning,
    this.errorMessage,
  });

  ProtectionState state;
  String upstreamLabel;
  int blockedToday;
  int queriesToday;
  bool privateDnsWarning;
  String? errorMessage;
}

class DnsLogEntryDto {
  DnsLogEntryDto({
    required this.id,
    required this.timestampMs,
    required this.domain,
    required this.qtype,
    required this.action,
    required this.latencyMs,
    this.uid,
    this.packageName,
    this.appLabel,
    this.matchedRuleId,
    this.detail,
  });

  int id;
  int timestampMs;
  String domain;
  String qtype;
  DnsAction action;
  int? uid;
  String? packageName;
  String? appLabel;
  int? matchedRuleId;
  int latencyMs;
  String? detail;
}

class LogFilter {
  LogFilter({
    required this.limit,
    this.offset = 0,
    this.action,
    this.query,
    this.packageName,
  });

  int limit;
  int offset;
  DnsAction? action;
  String? query;
  String? packageName;
}

class LogStats {
  LogStats({
    required this.queriesToday,
    required this.blockedToday,
    required this.totalEntries,
  });

  int queriesToday;
  int blockedToday;
  int totalEntries;
}

class DomainRuleDto {
  DomainRuleDto({
    required this.id,
    required this.domain,
    required this.matchType,
    required this.category,
    required this.source,
    required this.isAllowed,
    required this.enabled,
    required this.createdAtMs,
    required this.updatedAtMs,
  });

  int id;
  String domain;
  DomainMatchType matchType;
  String category;
  DomainSource source;
  bool isAllowed;
  bool enabled;
  int createdAtMs;
  int updatedAtMs;
}

/// Filtro e paginação da lista de domínios (a lista embutida tem ~85 mil regras).
class DomainQuery {
  DomainQuery({
    required this.limit,
    this.offset = 0,
    this.query,
    this.source,
    this.isAllowed,
    this.onlyEnabled = false,
  });

  int limit;
  int offset;
  String? query;
  DomainSource? source;
  bool? isAllowed;
  bool onlyEnabled;
}

class DomainPage {
  DomainPage({
    required this.items,
    required this.total,
    required this.blockedCount,
    required this.allowedCount,
    required this.builtinCount,
    required this.userCount,
    required this.importedCount,
  });

  List<DomainRuleDto> items;
  int total;
  int blockedCount;
  int allowedCount;
  int builtinCount;
  int userCount;
  int importedCount;
}

class AppSettingsDto {
  AppSettingsDto({
    required this.upstreamType,
    required this.upstreamEndpoint,
    required this.logAllowedQueries,
    required this.logRetentionDays,
    required this.maxLogEntries,
    required this.autoStartOnBoot,
    required this.batteryOptimizationExempt,
  });

  UpstreamType upstreamType;
  String upstreamEndpoint;
  bool logAllowedQueries;
  int logRetentionDays;
  int maxLogEntries;
  bool autoStartOnBoot;
  bool batteryOptimizationExempt;
}

/// Informações da lista de bloqueios ativa no banco local.
class BlocklistInfo {
  BlocklistInfo({
    required this.domains,
    required this.source,
    this.updatedAtMs,
  });

  /// Quantidade de domínios bloqueados da lista base (embutida ou atualizada).
  int domains;

  /// `embedded` (lista do APK) ou `online` (atualizada pelo StevenBlack).
  String source;

  /// Momento da última atualização online, se houver.
  int? updatedAtMs;
}

@HostApi()
abstract class ElookHostApi {
  /// Consulta o estado do serviço VPN e contadores do dia.
  @async
  VpnStatus getStatus();

  /// Abre o diálogo de consentimento do Android (`VpnService.prepare()`).
  /// Retorna `true` se o usuário concedeu permissão.
  @async
  bool prepareProtection();

  /// Inicia o `VpnService` em modo DNS-only.
  @async
  void startProtection();

  /// Encerra a proteção e restaura o DNS anterior do sistema.
  @async
  void stopProtection();

  /// Retorna as consultas DNS registradas, mais recentes primeiro.
  @async
  List<DnsLogEntryDto> getLogs(LogFilter filter);

  /// Contadores para o painel inicial.
  @async
  LogStats getLogStats();

  /// Apaga todos os registros de log.
  @async
  void clearLogs();

  /// Lista paginada de regras de domínio (bloqueios e exceções).
  @async
  DomainPage getDomains(DomainQuery query);

  /// Adiciona uma regra de domínio criada pelo usuário.
  @async
  void addDomain(
    String domain,
    DomainMatchType matchType,
    String category,
    bool isAllowed,
  );

  /// Remove uma regra criada pelo usuário ou importada.
  @async
  void removeDomain(int id);

  /// Ativa ou desativa uma regra sem reiniciar a VPN.
  @async
  void setDomainEnabled(int id, bool enabled);

  /// Importa domínios em formato `hosts`; retorna a quantidade importada.
  @async
  int importHosts(String content);

  /// Informações da lista de bloqueios ativa (embutida ou atualizada online).
  @async
  BlocklistInfo getBlocklistInfo();

  /// Baixa a lista atual do StevenBlack/hosts por HTTPS e substitui as regras
  /// da lista base no banco local, aplicando a mudança sem reiniciar a VPN.
  @async
  BlocklistInfo updateBlocklist();

  /// Abre o seletor de arquivos do Android (SAF) e devolve o conteúdo textual
  /// do arquivo escolhido, ou `null` se o usuário cancelar.
  @async
  String? pickHostsFile();

  /// Solicita permissão de notificação (Android 13+) para a notificação persistente.
  @async
  bool requestNotificationPermission();

  /// Preferências do aplicativo.
  @async
  AppSettingsDto getSettings();

  /// Atualiza preferências do aplicativo.
  @async
  void setSettings(AppSettingsDto settings);

  /// Solicita ao sistema isenção da otimização de bateria.
  @async
  bool requestBatteryOptimizationExemption();

  /// Informa se o app está isento da otimização de bateria.
  @async
  bool isBatteryOptimizationExempt();

  /// Emite mudanças de estado da proteção.
  Stream<VpnStatus> watchStatus();

  /// Emite novos registros de consulta DNS.
  Stream<DnsLogEntryDto> watchLogs();
}
