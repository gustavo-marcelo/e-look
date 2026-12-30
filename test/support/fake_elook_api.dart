import 'dart:async';

import 'package:e_look/core/bridge/elook_bridge.dart';
import 'package:e_look/presentation/settings/settings_controller.dart';
import 'package:flutter/services.dart' show PlatformException;

/// Implementação em memória do contrato nativo para testes de widget.
class FakeElookApi extends ElookHostApi {
  FakeElookApi();

  final statusController = StreamController<VpnStatus>.broadcast();
  final logController = StreamController<DnsLogEntryDto>.broadcast();

  VpnStatus status = VpnStatus(
    state: ProtectionState.off,
    upstreamLabel: 'DoH (https://1.1.1.1/dns-query)',
    blockedToday: 0,
    queriesToday: 0,
    privateDnsWarning: false,
  );

  AppSettingsDto settings = defaultSettings();
  final List<DnsLogEntryDto> logEntries = [];
  final List<DomainRuleDto> domainRules = [];
  final List<String> calls = [];

  bool consentGranted = true;
  bool notificationGranted = true;
  bool batteryExempt = false;
  Completer<void>? stopGate;
  String? pickedFileContent;
  String? lastAddedDomain;
  String? lastAddedCategory;
  BlocklistInfo blocklistInfo = BlocklistInfo(
    domains: 85522,
    source: 'embedded',
  );
  bool blocklistUpdateFails = false;

  int _nextRuleId = 1;
  int _nextLogId = 1;

  void emitStatus(VpnStatus value) {
    status = value;
    statusController.add(value);
  }

  void emitLog(DnsLogEntryDto entry) {
    logEntries.insert(0, entry);
    logController.add(entry);
  }

  DomainRuleDto seedRule({
    required String domain,
    DomainSource source = DomainSource.builtin,
    bool isAllowed = false,
    bool enabled = true,
    DomainMatchType matchType = DomainMatchType.subdomain,
    String category = 'stevenblack',
  }) {
    final rule = DomainRuleDto(
      id: _nextRuleId++,
      domain: domain,
      matchType: matchType,
      category: category,
      source: source,
      isAllowed: isAllowed,
      enabled: enabled,
      createdAtMs: 1000,
      updatedAtMs: 1000,
    );
    domainRules.add(rule);
    return rule;
  }

  DnsLogEntryDto seedLog({
    String domain = 'ads.example.com',
    DnsAction action = DnsAction.blocked,
    String? appLabel,
    String? packageName,
    int latencyMs = 4,
    int? matchedRuleId,
    String? detail,
  }) {
    final entry = DnsLogEntryDto(
      id: _nextLogId++,
      timestampMs: 1_700_000_000_000 + _nextLogId * 1000,
      domain: domain,
      qtype: 'A',
      action: action,
      uid: packageName == null ? null : 10123,
      packageName: packageName,
      appLabel: appLabel,
      matchedRuleId: matchedRuleId,
      latencyMs: latencyMs,
      detail: detail,
    );
    logEntries.insert(0, entry);
    return entry;
  }

  Future<void> dispose() async {
    await statusController.close();
    await logController.close();
  }

  @override
  Future<VpnStatus> getStatus() async => status;

  @override
  Future<bool> prepareProtection() async => consentGranted;

  @override
  Future<void> startProtection() async {
    calls.add('startProtection');
    emitStatus(
      VpnStatus(
        state: ProtectionState.active,
        upstreamLabel: status.upstreamLabel,
        blockedToday: status.blockedToday,
        queriesToday: status.queriesToday,
        privateDnsWarning: status.privateDnsWarning,
      ),
    );
  }

  @override
  Future<void> stopProtection() async {
    calls.add('stopProtection');
    emitStatus(
      VpnStatus(
        state: ProtectionState.stopping,
        upstreamLabel: status.upstreamLabel,
        blockedToday: status.blockedToday,
        queriesToday: status.queriesToday,
        privateDnsWarning: status.privateDnsWarning,
      ),
    );
    if (stopGate != null) await stopGate!.future;
    emitStatus(
      VpnStatus(
        state: ProtectionState.off,
        upstreamLabel: status.upstreamLabel,
        blockedToday: status.blockedToday,
        queriesToday: status.queriesToday,
        privateDnsWarning: status.privateDnsWarning,
      ),
    );
  }

  @override
  Future<List<DnsLogEntryDto>> getLogs(LogFilter filter) async {
    var result = logEntries.toList();
    if (filter.action != null) {
      result = result.where((e) => e.action == filter.action).toList();
    }
    final query = filter.query?.toLowerCase().trim() ?? '';
    if (query.isNotEmpty) {
      result = result
          .where(
            (e) =>
                e.domain.toLowerCase().contains(query) ||
                (e.appLabel?.toLowerCase().contains(query) ?? false) ||
                (e.packageName?.toLowerCase().contains(query) ?? false),
          )
          .toList();
    }
    if (filter.packageName != null) {
      result = result
          .where((e) => e.packageName == filter.packageName)
          .toList();
    }
    final start = filter.offset.toInt();
    final end = (start + filter.limit.toInt()).clamp(0, result.length);
    if (start >= result.length) return const [];
    return result.sublist(start, end);
  }

  @override
  Future<LogStats> getLogStats() async {
    final blocked = logEntries
        .where((e) => e.action == DnsAction.blocked)
        .length;
    return LogStats(
      queriesToday: logEntries.length,
      blockedToday: blocked,
      totalEntries: logEntries.length,
    );
  }

  @override
  Future<void> clearLogs() async {
    logEntries.clear();
  }

  @override
  Future<DomainPage> getDomains(DomainQuery query) async {
    var result = domainRules.toList();
    final search = query.query?.toLowerCase().trim() ?? '';
    if (search.isNotEmpty) {
      result = result.where((r) => r.domain.contains(search)).toList();
    }
    if (query.source != null) {
      result = result.where((r) => r.source == query.source).toList();
    }
    if (query.isAllowed != null) {
      result = result.where((r) => r.isAllowed == query.isAllowed).toList();
    }
    if (query.onlyEnabled) {
      result = result.where((r) => r.enabled).toList();
    }
    final all = domainRules;
    final start = query.offset.toInt();
    final end = (start + query.limit.toInt()).clamp(0, result.length);
    final items = start >= result.length
        ? <DomainRuleDto>[]
        : result.sublist(start, end);
    return DomainPage(
      items: items,
      total: result.length,
      blockedCount: all.where((r) => !r.isAllowed).length,
      allowedCount: all.where((r) => r.isAllowed).length,
      builtinCount: all.where((r) => r.source == DomainSource.builtin).length,
      userCount: all.where((r) => r.source == DomainSource.user).length,
      importedCount: all.where((r) => r.source == DomainSource.imported).length,
    );
  }

  @override
  Future<void> addDomain(
    String domain,
    DomainMatchType matchType,
    String category,
    bool isAllowed,
  ) async {
    final normalized = domain.trim().toLowerCase();
    if (normalized.isEmpty || !normalized.contains('.')) {
      throw PlatformException(
        code: 'INVALID_DOMAIN',
        message: 'Domínio inválido',
      );
    }
    lastAddedDomain = normalized;
    lastAddedCategory = category;
    final existingIndex = domainRules.indexWhere(
      (r) => r.domain == normalized && r.isAllowed == isAllowed,
    );
    if (existingIndex >= 0) {
      final existing = domainRules[existingIndex];
      domainRules[existingIndex] = DomainRuleDto(
        id: existing.id,
        domain: normalized,
        matchType: matchType,
        category: category,
        source: DomainSource.user,
        isAllowed: isAllowed,
        enabled: true,
        createdAtMs: existing.createdAtMs,
        updatedAtMs: existing.updatedAtMs + 1,
      );
    } else {
      seedRule(
        domain: normalized,
        source: DomainSource.user,
        isAllowed: isAllowed,
        matchType: matchType,
        category: category,
      );
    }
  }

  @override
  Future<void> removeDomain(int id) async {
    domainRules.removeWhere((r) => r.id == id);
  }

  @override
  Future<void> setDomainEnabled(int id, bool enabled) async {
    final index = domainRules.indexWhere((r) => r.id == id);
    if (index < 0) return;
    final rule = domainRules[index];
    domainRules[index] = DomainRuleDto(
      id: rule.id,
      domain: rule.domain,
      matchType: rule.matchType,
      category: rule.category,
      source: rule.source,
      isAllowed: rule.isAllowed,
      enabled: enabled,
      createdAtMs: rule.createdAtMs,
      updatedAtMs: rule.updatedAtMs + 1,
    );
  }

  @override
  Future<int> importHosts(String content) async {
    var count = 0;
    for (final rawLine in content.split('\n')) {
      final line = rawLine.split('#').first.trim();
      if (line.isEmpty) continue;
      final parts = line.split(RegExp(r'\s+'));
      if (parts.length < 2 || parts.first != '0.0.0.0') continue;
      final domain = parts[1].toLowerCase();
      if (domainRules.any((r) => r.domain == domain && !r.isAllowed)) continue;
      seedRule(
        domain: domain,
        source: DomainSource.imported,
        category: 'imported',
      );
      count++;
    }
    return count;
  }

  @override
  Future<String?> pickHostsFile() async {
    calls.add('pickHostsFile');
    return pickedFileContent;
  }

  @override
  Future<BlocklistInfo> getBlocklistInfo() async => blocklistInfo;

  @override
  Future<BlocklistInfo> updateBlocklist() async {
    calls.add('updateBlocklist');
    if (blocklistUpdateFails) {
      throw PlatformException(
        code: 'BLOCKLIST_UPDATE_FAILED',
        message: 'Sem conexão com a internet',
      );
    }
    blocklistInfo = BlocklistInfo(
      domains: 85523,
      source: 'online',
      updatedAtMs: 1767100000000,
    );
    return blocklistInfo;
  }

  @override
  Future<bool> requestNotificationPermission() async {
    calls.add('requestNotificationPermission');
    return notificationGranted;
  }

  @override
  Future<AppSettingsDto> getSettings() async {
    return AppSettingsDto(
      upstreamType: settings.upstreamType,
      upstreamEndpoint: settings.upstreamEndpoint,
      logAllowedQueries: settings.logAllowedQueries,
      logRetentionDays: settings.logRetentionDays,
      maxLogEntries: settings.maxLogEntries,
      autoStartOnBoot: settings.autoStartOnBoot,
      batteryOptimizationExempt: batteryExempt,
    );
  }

  @override
  Future<void> setSettings(AppSettingsDto value) async {
    calls.add('setSettings');
    settings = value;
    status = VpnStatus(
      state: status.state,
      upstreamLabel: _labelFor(value),
      blockedToday: status.blockedToday,
      queriesToday: status.queriesToday,
      privateDnsWarning: status.privateDnsWarning,
    );
  }

  String _labelFor(AppSettingsDto value) {
    return switch (value.upstreamType) {
      UpstreamType.doh => 'DoH (${value.upstreamEndpoint})',
      UpstreamType.dot => 'DoT (${value.upstreamEndpoint})',
      UpstreamType.udp => 'UDP (${value.upstreamEndpoint})',
    };
  }

  @override
  Future<bool> requestBatteryOptimizationExemption() async {
    calls.add('requestBatteryOptimizationExemption');
    batteryExempt = true;
    return true;
  }

  @override
  Future<bool> isBatteryOptimizationExempt() async => batteryExempt;

  @override
  Stream<VpnStatus> watchStatus() => statusController.stream;

  @override
  Stream<DnsLogEntryDto> watchLogs() => logController.stream;
}
