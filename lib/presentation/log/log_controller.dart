import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/bridge/elook_bridge.dart';
import '../home/vpn_controller.dart';

enum LogActionFilter { all, blocked, allowed }

class LogFilterSpec {
  const LogFilterSpec({
    this.action = LogActionFilter.all,
    this.query = '',
    this.packageName,
    this.paused = false,
  });

  final LogActionFilter action;
  final String query;
  final String? packageName;
  final bool paused;

  LogFilterSpec copyWith({
    LogActionFilter? action,
    String? query,
    String? packageName,
    bool clearPackage = false,
    bool? paused,
  }) {
    return LogFilterSpec(
      action: action ?? this.action,
      query: query ?? this.query,
      packageName: clearPackage ? null : (packageName ?? this.packageName),
      paused: paused ?? this.paused,
    );
  }
}

class LogFilterNotifier extends Notifier<LogFilterSpec> {
  @override
  LogFilterSpec build() => const LogFilterSpec();

  void setAction(LogActionFilter action) =>
      state = state.copyWith(action: action);

  void setQuery(String query) => state = state.copyWith(query: query);

  void setPackage(String? packageName) => state = packageName == null
      ? state.copyWith(clearPackage: true)
      : state.copyWith(packageName: packageName);

  void setPaused(bool paused) => state = state.copyWith(paused: paused);
}

final logFilterProvider = NotifierProvider<LogFilterNotifier, LogFilterSpec>(
  LogFilterNotifier.new,
);

bool matchesLogFilter(DnsLogEntryDto entry, LogFilterSpec spec) {
  final matchesAction = switch (spec.action) {
    LogActionFilter.all => true,
    LogActionFilter.blocked => entry.action == DnsAction.blocked,
    LogActionFilter.allowed => entry.action == DnsAction.allowed,
  };
  if (!matchesAction) return false;
  if (spec.packageName != null && entry.packageName != spec.packageName) {
    return false;
  }
  final query = spec.query.trim().toLowerCase();
  if (query.isEmpty) return true;
  return entry.domain.toLowerCase().contains(query) ||
      (entry.appLabel?.toLowerCase().contains(query) ?? false) ||
      (entry.packageName?.toLowerCase().contains(query) ?? false);
}

DnsAction? actionToApi(LogActionFilter filter) => switch (filter) {
  LogActionFilter.all => null,
  LogActionFilter.blocked => DnsAction.blocked,
  LogActionFilter.allowed => DnsAction.allowed,
};

final logEntriesProvider =
    AsyncNotifierProvider<LogEntriesNotifier, List<DnsLogEntryDto>>(
      LogEntriesNotifier.new,
    );

class LogEntriesNotifier extends AsyncNotifier<List<DnsLogEntryDto>> {
  static const pageSize = 200;

  StreamSubscription<DnsLogEntryDto>? _subscription;
  int _lastStatsInvalidateMs = 0;

  @override
  Future<List<DnsLogEntryDto>> build() async {
    final spec = ref.watch(logFilterProvider);
    _subscription?.cancel();
    _subscription = ElookBridge.logs.listen((entry) {
      if (!matchesLogFilter(entry, ref.read(logFilterProvider))) return;
      if (ref.read(logFilterProvider).paused) return;
      final current = state.value;
      if (current == null) return;
      state = AsyncData([entry, ...current].take(pageSize).toList());
      _notifyStatsChanged();
    }, onError: (_) {});
    ref.onDispose(() {
      _subscription?.cancel();
      _subscription = null;
    });

    try {
      return await ElookBridge.api.getLogs(
        LogFilter(
          limit: pageSize,
          action: actionToApi(spec.action),
          query: spec.query.trim().isEmpty ? null : spec.query.trim(),
          packageName: spec.packageName,
        ),
      );
    } on Object {
      return const [];
    }
  }

  void _notifyStatsChanged() {
    final now = DateTime.now().millisecondsSinceEpoch;
    if (now - _lastStatsInvalidateMs < 1500) return;
    _lastStatsInvalidateMs = now;
    ref.invalidate(logStatsProvider);
  }

  Future<void> clear() async {
    try {
      await ElookBridge.api.clearLogs();
    } on Object {
      // Sem canal nativo: limpa apenas o estado local.
    }
    state = const AsyncData([]);
    ref.invalidate(logStatsProvider);
  }
}
