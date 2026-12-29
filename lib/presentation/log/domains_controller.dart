import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/bridge/elook_bridge.dart';
import '../home/vpn_controller.dart';

class DomainFilterSpec {
  const DomainFilterSpec({this.query = '', this.source, this.isAllowed});

  final String query;
  final DomainSource? source;
  final bool? isAllowed;

  DomainFilterSpec copyWith({
    String? query,
    DomainSource? source,
    bool? isAllowed,
    bool clearSource = false,
    bool clearAllowed = false,
  }) {
    return DomainFilterSpec(
      query: query ?? this.query,
      source: clearSource ? null : (source ?? this.source),
      isAllowed: clearAllowed ? null : (isAllowed ?? this.isAllowed),
    );
  }
}

class DomainFilterNotifier extends Notifier<DomainFilterSpec> {
  @override
  DomainFilterSpec build() => const DomainFilterSpec();

  void setQuery(String query) => state = state.copyWith(query: query);

  void setSource(DomainSource? source) => state = source == null
      ? state.copyWith(clearSource: true)
      : state.copyWith(source: source);

  void setIsAllowed(bool? isAllowed) => state = isAllowed == null
      ? state.copyWith(clearAllowed: true)
      : state.copyWith(isAllowed: isAllowed);
}

final domainFilterProvider =
    NotifierProvider<DomainFilterNotifier, DomainFilterSpec>(
      DomainFilterNotifier.new,
    );

class DomainPageState {
  const DomainPageState({
    required this.items,
    required this.total,
    required this.blockedCount,
    required this.allowedCount,
    required this.builtinCount,
    required this.userCount,
    required this.importedCount,
    this.loadingMore = false,
  });

  final List<DomainRuleDto> items;
  final int total;
  final int blockedCount;
  final int allowedCount;
  final int builtinCount;
  final int userCount;
  final int importedCount;
  final bool loadingMore;

  bool get hasMore => items.length < total;

  DomainPageState copyWith({
    List<DomainRuleDto>? items,
    int? total,
    int? blockedCount,
    int? allowedCount,
    int? builtinCount,
    int? userCount,
    int? importedCount,
    bool? loadingMore,
  }) {
    return DomainPageState(
      items: items ?? this.items,
      total: total ?? this.total,
      blockedCount: blockedCount ?? this.blockedCount,
      allowedCount: allowedCount ?? this.allowedCount,
      builtinCount: builtinCount ?? this.builtinCount,
      userCount: userCount ?? this.userCount,
      importedCount: importedCount ?? this.importedCount,
      loadingMore: loadingMore ?? this.loadingMore,
    );
  }
}

final domainPageProvider =
    AsyncNotifierProvider<DomainPageNotifier, DomainPageState>(
      DomainPageNotifier.new,
    );

class DomainPageNotifier extends AsyncNotifier<DomainPageState> {
  static const pageSize = 50;

  @override
  Future<DomainPageState> build() async {
    final spec = ref.watch(domainFilterProvider);
    try {
      final page = await ElookBridge.api.getDomains(
        DomainQuery(
          limit: pageSize,
          offset: 0,
          query: spec.query.trim().isEmpty ? null : spec.query.trim(),
          source: spec.source,
          isAllowed: spec.isAllowed,
        ),
      );
      return _fromPage(page, loadingMore: false);
    } on Object {
      return const DomainPageState(
        items: [],
        total: 0,
        blockedCount: 0,
        allowedCount: 0,
        builtinCount: 0,
        userCount: 0,
        importedCount: 0,
      );
    }
  }

  DomainPageState _fromPage(DomainPage page, {required bool loadingMore}) {
    return DomainPageState(
      items: page.items,
      total: page.total.toInt(),
      blockedCount: page.blockedCount.toInt(),
      allowedCount: page.allowedCount.toInt(),
      builtinCount: page.builtinCount.toInt(),
      userCount: page.userCount.toInt(),
      importedCount: page.importedCount.toInt(),
      loadingMore: loadingMore,
    );
  }

  Future<void> loadMore() async {
    final current = state.value;
    if (current == null || current.loadingMore || !current.hasMore) return;
    state = AsyncData(current.copyWith(loadingMore: true));
    final spec = ref.read(domainFilterProvider);
    try {
      final page = await ElookBridge.api.getDomains(
        DomainQuery(
          limit: pageSize,
          offset: current.items.length,
          query: spec.query.trim().isEmpty ? null : spec.query.trim(),
          source: spec.source,
          isAllowed: spec.isAllowed,
        ),
      );
      state = AsyncData(
        current.copyWith(
          items: [...current.items, ...page.items],
          total: page.total.toInt(),
          blockedCount: page.blockedCount.toInt(),
          allowedCount: page.allowedCount.toInt(),
          builtinCount: page.builtinCount.toInt(),
          userCount: page.userCount.toInt(),
          importedCount: page.importedCount.toInt(),
          loadingMore: false,
        ),
      );
    } on Object {
      state = AsyncData(current.copyWith(loadingMore: false));
    }
  }

  Future<void> reload() async {
    ref.invalidateSelf();
    await future;
  }

  Future<void> addDomain({
    required String domain,
    required DomainMatchType matchType,
    required String category,
    required bool isAllowed,
  }) async {
    await ElookBridge.api.addDomain(domain, matchType, category, isAllowed);
    ref.invalidate(domainSummaryProvider);
    ref.invalidateSelf();
    await future;
  }

  Future<void> removeDomain(int id) async {
    await ElookBridge.api.removeDomain(id);
    ref.invalidate(domainSummaryProvider);
    ref.invalidateSelf();
    await future;
  }

  Future<void> setEnabled(DomainRuleDto rule, bool enabled) async {
    final current = state.value;
    if (current != null) {
      state = AsyncData(
        current.copyWith(
          items: [
            for (final item in current.items)
              if (item.id == rule.id)
                DomainRuleDto(
                  id: item.id,
                  domain: item.domain,
                  matchType: item.matchType,
                  category: item.category,
                  source: item.source,
                  isAllowed: item.isAllowed,
                  enabled: enabled,
                  createdAtMs: item.createdAtMs,
                  updatedAtMs: item.updatedAtMs,
                )
              else
                item,
          ],
        ),
      );
    }
    try {
      await ElookBridge.api.setDomainEnabled(rule.id, enabled);
    } on Object {
      // Reverte em caso de falha.
      ref.invalidateSelf();
    }
  }

  /// Abre o seletor de arquivos (SAF) e importa o conteúdo escolhido.
  /// Retorna a quantidade importada ou null se o usuário cancelar.
  Future<int?> importFromFile() async {
    final content = await ElookBridge.api.pickHostsFile();
    if (content == null || content.trim().isEmpty) return null;
    final imported = (await ElookBridge.api.importHosts(content)).toInt();
    ref.invalidate(domainSummaryProvider);
    ref.invalidateSelf();
    await future;
    return imported;
  }

  Future<void> addRuleFromQuery({
    required String domain,
    required bool isAllowed,
  }) async {
    await addDomain(
      domain: domain,
      matchType: DomainMatchType.subdomain,
      category: 'user',
      isAllowed: isAllowed,
    );
  }
}
