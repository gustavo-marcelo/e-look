import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/bridge/elook_api.g.dart';
import '../../core/formatting.dart';
import 'domains_controller.dart';
import 'log_controller.dart';

class LogBlocosScreen extends StatelessWidget {
  const LogBlocosScreen({super.key, required this.tabController});

  final TabController tabController;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Log e bloqueios'),
        bottom: TabBar(
          controller: tabController,
          tabs: const [
            Tab(
              icon: Icon(Icons.receipt_long_outlined),
              text: 'Log de requisições',
            ),
            Tab(icon: Icon(Icons.block_outlined), text: 'Sites bloqueados'),
          ],
        ),
      ),
      body: TabBarView(
        controller: tabController,
        children: const [_LogTab(), _BlockedTab()],
      ),
    );
  }
}

class _LogTab extends ConsumerStatefulWidget {
  const _LogTab();

  @override
  ConsumerState<_LogTab> createState() => _LogTabState();
}

class _LogTabState extends ConsumerState<_LogTab> {
  final _searchController = TextEditingController();
  Timer? _debounce;

  @override
  void dispose() {
    _debounce?.cancel();
    _searchController.dispose();
    super.dispose();
  }

  void _onSearchChanged(String value) {
    _debounce?.cancel();
    _debounce = Timer(const Duration(milliseconds: 300), () {
      ref.read(logFilterProvider.notifier).setQuery(value);
    });
  }

  Future<void> _refresh() async {
    ref.invalidate(logEntriesProvider);
    await ref.read(logEntriesProvider.future);
  }

  Future<void> _confirmClear() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Limpar log?'),
        content: const Text('Todos os registros de consultas serão apagados.'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Limpar'),
          ),
        ],
      ),
    );
    if (confirmed != true) return;
    await ref.read(logEntriesProvider.notifier).clear();
    if (!mounted) return;
    ScaffoldMessenger.of(
      context,
    ).showSnackBar(const SnackBar(content: Text('Log limpo.')));
  }

  @override
  Widget build(BuildContext context) {
    final spec = ref.watch(logFilterProvider);
    final entriesAsync = ref.watch(logEntriesProvider);
    final theme = Theme.of(context);

    return Center(
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 1040),
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
              child: TextField(
                controller: _searchController,
                onChanged: _onSearchChanged,
                textInputAction: TextInputAction.search,
                decoration: InputDecoration(
                  hintText: 'Buscar domínio ou app',
                  prefixIcon: const Icon(Icons.search),
                  suffixIcon: spec.query.isEmpty
                      ? null
                      : IconButton(
                          tooltip: 'Limpar busca',
                          icon: const Icon(Icons.close),
                          onPressed: () {
                            _searchController.clear();
                            ref.read(logFilterProvider.notifier).setQuery('');
                          },
                        ),
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(14),
                  ),
                ),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 10, 8, 4),
              child: Row(
                children: [
                  Expanded(
                    child: Wrap(
                      spacing: 8,
                      children: [
                        ChoiceChip(
                          label: const Text('Todos'),
                          selected: spec.action == LogActionFilter.all,
                          onSelected: (_) => ref
                              .read(logFilterProvider.notifier)
                              .setAction(LogActionFilter.all),
                        ),
                        ChoiceChip(
                          label: const Text('Bloqueados'),
                          selected: spec.action == LogActionFilter.blocked,
                          onSelected: (_) => ref
                              .read(logFilterProvider.notifier)
                              .setAction(LogActionFilter.blocked),
                        ),
                        ChoiceChip(
                          label: const Text('Permitidos'),
                          selected: spec.action == LogActionFilter.allowed,
                          onSelected: (_) => ref
                              .read(logFilterProvider.notifier)
                              .setAction(LogActionFilter.allowed),
                        ),
                      ],
                    ),
                  ),
                  IconButton(
                    tooltip: spec.paused ? 'Retomar atualização' : 'Pausar',
                    icon: Icon(
                      spec.paused
                          ? Icons.play_arrow
                          : Icons.pause_circle_outline,
                    ),
                    onPressed: () => ref
                        .read(logFilterProvider.notifier)
                        .setPaused(!spec.paused),
                  ),
                  IconButton(
                    tooltip: 'Limpar log',
                    icon: const Icon(Icons.delete_sweep_outlined),
                    onPressed: _confirmClear,
                  ),
                ],
              ),
            ),
            if (spec.packageName != null || spec.paused)
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 0, 16, 6),
                child: Row(
                  children: [
                    if (spec.paused) const _PausedBadge(),
                    if (spec.paused && spec.packageName != null)
                      const SizedBox(width: 8),
                    if (spec.packageName != null)
                      InputChip(
                        label: Text('App: ${spec.packageName}'),
                        onDeleted: () => ref
                            .read(logFilterProvider.notifier)
                            .setPackage(null),
                      ),
                  ],
                ),
              ),
            Expanded(
              child: entriesAsync.when(
                loading: () => const Center(child: CircularProgressIndicator()),
                error: (error, _) => _ErrorState(
                  message: 'Não foi possível carregar o log: $error',
                  onRetry: _refresh,
                ),
                data: (entries) {
                  if (entries.isEmpty) {
                    return RefreshIndicator(
                      onRefresh: _refresh,
                      child: ListView(
                        physics: const AlwaysScrollableScrollPhysics(),
                        children: [
                          SizedBox(
                            height: MediaQuery.of(context).size.height * 0.2,
                          ),
                          Icon(
                            Icons.receipt_long_outlined,
                            size: 48,
                            color: theme.colorScheme.outline,
                          ),
                          const SizedBox(height: 12),
                          Text(
                            spec.action == LogActionFilter.all &&
                                    spec.query.isEmpty &&
                                    spec.packageName == null
                                ? 'Nenhuma consulta registrada ainda.\nAtive a proteção para começar a registrar.'
                                : 'Nenhum resultado para os filtros atuais.',
                            textAlign: TextAlign.center,
                            style: theme.textTheme.bodyLarge?.copyWith(
                              color: theme.colorScheme.onSurfaceVariant,
                            ),
                          ),
                        ],
                      ),
                    );
                  }
                  return RefreshIndicator(
                    onRefresh: _refresh,
                    child: ListView.separated(
                      physics: const AlwaysScrollableScrollPhysics(),
                      padding: const EdgeInsets.fromLTRB(12, 4, 12, 24),
                      itemCount: entries.length,
                      separatorBuilder: (_, _) => const Divider(height: 1),
                      itemBuilder: (context, index) {
                        final entry = entries[index];
                        return _LogEntryTile(
                          entry: entry,
                          onTap: () => _showEntryDetail(entry),
                        );
                      },
                    ),
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _showEntryDetail(DnsLogEntryDto entry) async {
    await showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      isScrollControlled: true,
      builder: (sheetContext) {
        final theme = Theme.of(sheetContext);
        return SafeArea(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 20, 20),
            child: SingleChildScrollView(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Row(
                    children: [
                      _ActionBadge(action: entry.action),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Text(
                          formatDateTime(entry.timestampMs),
                          style: theme.textTheme.bodySmall?.copyWith(
                            color: theme.colorScheme.onSurfaceVariant,
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 12),
                  SelectableText(
                    entry.domain,
                    style: theme.textTheme.titleLarge,
                  ),
                  const SizedBox(height: 16),
                  _DetailRow(label: 'Tipo', value: entry.qtype),
                  _DetailRow(
                    label: 'App',
                    value: appDisplayName(
                      appLabel: entry.appLabel,
                      packageName: entry.packageName,
                    ),
                  ),
                  if (entry.packageName != null)
                    _DetailRow(label: 'Pacote', value: entry.packageName!),
                  if (entry.uid != null)
                    _DetailRow(label: 'UID', value: '${entry.uid}'),
                  _DetailRow(label: 'Latência', value: '${entry.latencyMs} ms'),
                  if (entry.matchedRuleId != null)
                    _DetailRow(
                      label: 'Regra',
                      value: '#${entry.matchedRuleId}',
                    ),
                  if (entry.detail != null && entry.detail!.isNotEmpty)
                    _DetailRow(label: 'Detalhe', value: entry.detail!),
                  const SizedBox(height: 16),
                  Wrap(
                    spacing: 8,
                    runSpacing: 8,
                    children: [
                      if (entry.action == DnsAction.blocked)
                        FilledButton.tonalIcon(
                          onPressed: () {
                            Navigator.pop(sheetContext);
                            _addException(entry.domain);
                          },
                          icon: const Icon(Icons.lock_open),
                          label: const Text('Permitir domínio'),
                        ),
                      if (entry.action != DnsAction.blocked)
                        FilledButton.tonalIcon(
                          onPressed: () {
                            Navigator.pop(sheetContext);
                            _blockDomain(entry.domain);
                          },
                          icon: const Icon(Icons.block),
                          label: const Text('Bloquear domínio'),
                        ),
                      if (entry.packageName != null)
                        OutlinedButton.icon(
                          onPressed: () {
                            Navigator.pop(sheetContext);
                            ref
                                .read(logFilterProvider.notifier)
                                .setPackage(entry.packageName);
                          },
                          icon: const Icon(Icons.filter_list),
                          label: const Text('Filtrar por este app'),
                        ),
                      OutlinedButton.icon(
                        onPressed: () async {
                          await Clipboard.setData(
                            ClipboardData(text: entry.domain),
                          );
                          if (sheetContext.mounted) {
                            ScaffoldMessenger.of(sheetContext).showSnackBar(
                              const SnackBar(content: Text('Domínio copiado.')),
                            );
                          }
                        },
                        icon: const Icon(Icons.copy),
                        label: const Text('Copiar domínio'),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );
  }

  Future<void> _addException(String domain) async {
    try {
      await ref
          .read(domainPageProvider.notifier)
          .addRuleFromQuery(domain: domain, isAllowed: true);
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('$domain adicionado à allowlist.')),
      );
    } on Object catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Não foi possível permitir: $error')),
      );
    }
  }

  Future<void> _blockDomain(String domain) async {
    try {
      await ref
          .read(domainPageProvider.notifier)
          .addRuleFromQuery(domain: domain, isAllowed: false);
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text('$domain será bloqueado nas próximas consultas.'),
        ),
      );
    } on Object catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Não foi possível bloquear: $error')),
      );
    }
  }
}

class _PausedBadge extends StatelessWidget {
  const _PausedBadge();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
      decoration: BoxDecoration(
        color: theme.colorScheme.primaryContainer,
        borderRadius: BorderRadius.circular(20),
      ),
      child: Text(
        'Pausado',
        style: theme.textTheme.labelSmall?.copyWith(
          color: theme.colorScheme.onPrimaryContainer,
        ),
      ),
    );
  }
}

class _LogEntryTile extends StatelessWidget {
  const _LogEntryTile({required this.entry, required this.onTap});

  final DnsLogEntryDto entry;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final icon = switch (entry.action) {
      DnsAction.blocked => Icons.block,
      DnsAction.allowed => Icons.check_circle_outline,
      DnsAction.error => Icons.error_outline,
    };
    final color = switch (entry.action) {
      DnsAction.blocked => theme.colorScheme.error,
      DnsAction.allowed => theme.colorScheme.secondary,
      DnsAction.error => theme.colorScheme.primary,
    };

    return ListTile(
      onTap: onTap,
      contentPadding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2),
      leading: Icon(icon, color: color),
      title: Text(
        entry.domain,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: theme.textTheme.bodyLarge,
      ),
      subtitle: Text(
        '${formatTime(entry.timestampMs)} · ${appDisplayName(appLabel: entry.appLabel, packageName: entry.packageName)}',
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: theme.textTheme.bodySmall?.copyWith(
          color: theme.colorScheme.onSurfaceVariant,
        ),
      ),
      trailing: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          _ActionBadge(action: entry.action),
          const SizedBox(height: 2),
          Text(
            '${entry.latencyMs} ms',
            style: theme.textTheme.labelSmall?.copyWith(
              color: theme.colorScheme.onSurfaceVariant,
            ),
          ),
        ],
      ),
    );
  }
}

class _ActionBadge extends StatelessWidget {
  const _ActionBadge({required this.action});

  final DnsAction action;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final (background, foreground) = switch (action) {
      DnsAction.blocked => (
        theme.colorScheme.error.withValues(alpha: 0.16),
        theme.colorScheme.error,
      ),
      DnsAction.allowed => (
        theme.colorScheme.secondary.withValues(alpha: 0.16),
        theme.colorScheme.secondary,
      ),
      DnsAction.error => (
        theme.colorScheme.primary.withValues(alpha: 0.20),
        theme.colorScheme.primaryContainer,
      ),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Text(
        actionLabel(action),
        style: theme.textTheme.labelSmall?.copyWith(
          color: foreground,
          fontWeight: FontWeight.w700,
        ),
      ),
    );
  }
}

class _DetailRow extends StatelessWidget {
  const _DetailRow({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(
            width: 92,
            child: Text(
              label,
              style: theme.textTheme.bodySmall?.copyWith(
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ),
          ),
          Expanded(child: Text(value, style: theme.textTheme.bodyMedium)),
        ],
      ),
    );
  }
}

class _BlockedTab extends ConsumerStatefulWidget {
  const _BlockedTab();

  @override
  ConsumerState<_BlockedTab> createState() => _BlockedTabState();
}

class _BlockedTabState extends ConsumerState<_BlockedTab> {
  final _searchController = TextEditingController();
  Timer? _debounce;
  bool _importing = false;

  @override
  void dispose() {
    _debounce?.cancel();
    _searchController.dispose();
    super.dispose();
  }

  void _onSearchChanged(String value) {
    _debounce?.cancel();
    _debounce = Timer(const Duration(milliseconds: 300), () {
      ref.read(domainFilterProvider.notifier).setQuery(value);
    });
  }

  Future<void> _refresh() async {
    ref.invalidate(domainPageProvider);
    await ref.read(domainPageProvider.future);
  }

  Future<void> _importHosts() async {
    if (_importing) return;
    setState(() => _importing = true);
    try {
      final count = await ref
          .read(domainPageProvider.notifier)
          .importFromFile();
      if (!mounted) return;
      final message = count == null
          ? 'Importação cancelada.'
          : count == 0
          ? 'Nenhum domínio novo importado (todos já existiam ou eram inválidos).'
          : '$count domínios importados.';
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text(message)));
    } on Object catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text('Falha ao importar: $error')));
    } finally {
      if (mounted) setState(() => _importing = false);
    }
  }

  Future<void> _showAddDialog() async {
    final request = await showDialog<NewDomainRequest>(
      context: context,
      builder: (_) => const _AddDomainDialog(),
    );
    if (request == null) return;
    try {
      await ref
          .read(domainPageProvider.notifier)
          .addDomain(
            domain: request.domain,
            matchType: request.matchType,
            category: request.category.isEmpty ? 'user' : request.category,
            isAllowed: request.isAllowed,
          );
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            request.isAllowed
                ? '${request.domain} será permitido.'
                : '${request.domain} será bloqueado nas próximas consultas.',
          ),
        ),
      );
    } on Object catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Não foi possível adicionar: $error')),
      );
    }
  }

  Future<void> _confirmRemove(DomainRuleDto rule) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: const Text('Remover domínio?'),
        content: Text('A regra "${rule.domain}" será removida.'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext, false),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(dialogContext, true),
            child: const Text('Remover'),
          ),
        ],
      ),
    );
    if (confirmed != true) return;
    try {
      await ref.read(domainPageProvider.notifier).removeDomain(rule.id);
    } on Object catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Não foi possível remover: $error')),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final spec = ref.watch(domainFilterProvider);
    final pageAsync = ref.watch(domainPageProvider);
    final theme = Theme.of(context);
    final numberFormat = NumberFormat.decimalPattern('pt_BR');

    return Center(
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 1040),
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
              child: TextField(
                controller: _searchController,
                onChanged: _onSearchChanged,
                textInputAction: TextInputAction.search,
                decoration: InputDecoration(
                  hintText: 'Buscar domínio',
                  prefixIcon: const Icon(Icons.search),
                  suffixIcon: spec.query.isEmpty
                      ? null
                      : IconButton(
                          tooltip: 'Limpar busca',
                          icon: const Icon(Icons.close),
                          onPressed: () {
                            _searchController.clear();
                            ref
                                .read(domainFilterProvider.notifier)
                                .setQuery('');
                          },
                        ),
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(14),
                  ),
                ),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
              child: Wrap(
                spacing: 8,
                runSpacing: 4,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  ChoiceChip(
                    label: const Text('Todos'),
                    selected: spec.isAllowed == null,
                    onSelected: (_) => ref
                        .read(domainFilterProvider.notifier)
                        .setIsAllowed(null),
                  ),
                  ChoiceChip(
                    label: const Text('Bloqueados'),
                    selected: spec.isAllowed == false,
                    onSelected: (_) => ref
                        .read(domainFilterProvider.notifier)
                        .setIsAllowed(false),
                  ),
                  ChoiceChip(
                    label: const Text('Permitidos'),
                    selected: spec.isAllowed == true,
                    onSelected: (_) => ref
                        .read(domainFilterProvider.notifier)
                        .setIsAllowed(true),
                  ),
                  DropdownButton<DomainSource?>(
                    value: spec.source,
                    underline: const SizedBox.shrink(),
                    items: [
                      const DropdownMenuItem<DomainSource?>(
                        value: null,
                        child: Text('Todas as origens'),
                      ),
                      for (final source in DomainSource.values)
                        DropdownMenuItem<DomainSource?>(
                          value: source,
                          child: Text(sourceLabel(source)),
                        ),
                    ],
                    onChanged: (value) => ref
                        .read(domainFilterProvider.notifier)
                        .setSource(value),
                  ),
                ],
              ),
            ),
            Expanded(
              child: pageAsync.when(
                loading: () => const Center(child: CircularProgressIndicator()),
                error: (error, _) => _ErrorState(
                  message: 'Não foi possível carregar a lista: $error',
                  onRetry: _refresh,
                ),
                data: (page) {
                  return RefreshIndicator(
                    onRefresh: _refresh,
                    child: ListView(
                      physics: const AlwaysScrollableScrollPhysics(),
                      padding: const EdgeInsets.fromLTRB(16, 8, 16, 24),
                      children: [
                        Card(
                          child: Padding(
                            padding: const EdgeInsets.all(14),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  '${numberFormat.format(page.total)} regras',
                                  style: theme.textTheme.titleMedium,
                                ),
                                const SizedBox(height: 6),
                                Text(
                                  '${numberFormat.format(page.blockedCount)} bloqueios · '
                                  '${numberFormat.format(page.allowedCount)} exceções\n'
                                  'Embutidas: ${numberFormat.format(page.builtinCount)} · '
                                  'Usuária: ${numberFormat.format(page.userCount)} · '
                                  'Importadas: ${numberFormat.format(page.importedCount)}',
                                  style: theme.textTheme.bodySmall?.copyWith(
                                    color: theme.colorScheme.onSurfaceVariant,
                                  ),
                                ),
                                const SizedBox(height: 12),
                                Wrap(
                                  spacing: 8,
                                  runSpacing: 8,
                                  children: [
                                    FilledButton.tonalIcon(
                                      onPressed: _showAddDialog,
                                      icon: const Icon(Icons.add),
                                      label: const Text('Adicionar domínio'),
                                    ),
                                    OutlinedButton.icon(
                                      onPressed: _importing
                                          ? null
                                          : _importHosts,
                                      icon: _importing
                                          ? const SizedBox(
                                              width: 16,
                                              height: 16,
                                              child: CircularProgressIndicator(
                                                strokeWidth: 2,
                                              ),
                                            )
                                          : const Icon(Icons.upload_file),
                                      label: const Text('Importar hosts'),
                                    ),
                                  ],
                                ),
                              ],
                            ),
                          ),
                        ),
                        const SizedBox(height: 8),
                        if (page.items.isEmpty)
                          Padding(
                            padding: const EdgeInsets.symmetric(vertical: 40),
                            child: Column(
                              children: [
                                Icon(
                                  Icons.travel_explore,
                                  size: 48,
                                  color: theme.colorScheme.outline,
                                ),
                                const SizedBox(height: 12),
                                Text(
                                  'Nenhum domínio encontrado para os filtros atuais.',
                                  textAlign: TextAlign.center,
                                  style: theme.textTheme.bodyLarge?.copyWith(
                                    color: theme.colorScheme.onSurfaceVariant,
                                  ),
                                ),
                              ],
                            ),
                          )
                        else
                          for (final rule in page.items)
                            _DomainTile(
                              rule: rule,
                              onToggle: (enabled) => ref
                                  .read(domainPageProvider.notifier)
                                  .setEnabled(rule, enabled),
                              onRemove: () => _confirmRemove(rule),
                            ),
                        if (page.hasMore)
                          Padding(
                            padding: const EdgeInsets.only(top: 12),
                            child: Center(
                              child: page.loadingMore
                                  ? const CircularProgressIndicator()
                                  : OutlinedButton.icon(
                                      onPressed: () => ref
                                          .read(domainPageProvider.notifier)
                                          .loadMore(),
                                      icon: const Icon(Icons.expand_more),
                                      label: Text(
                                        'Carregar mais (${numberFormat.format(page.items.length)} de ${numberFormat.format(page.total)})',
                                      ),
                                    ),
                            ),
                          ),
                      ],
                    ),
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class NewDomainRequest {
  const NewDomainRequest({
    required this.domain,
    required this.matchType,
    required this.category,
    required this.isAllowed,
  });

  final String domain;
  final DomainMatchType matchType;
  final String category;
  final bool isAllowed;
}

class _AddDomainDialog extends StatefulWidget {
  const _AddDomainDialog();

  @override
  State<_AddDomainDialog> createState() => _AddDomainDialogState();
}

class _AddDomainDialogState extends State<_AddDomainDialog> {
  final _domainController = TextEditingController();
  final _categoryController = TextEditingController();
  DomainMatchType _matchType = DomainMatchType.subdomain;
  bool _isAllowed = false;
  String? _validationError;

  @override
  void dispose() {
    _domainController.dispose();
    _categoryController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Adicionar domínio'),
      content: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            TextField(
              controller: _domainController,
              autofocus: true,
              keyboardType: TextInputType.url,
              decoration: InputDecoration(
                labelText: 'Domínio',
                hintText: 'exemplo.com',
                errorText: _validationError,
              ),
            ),
            const SizedBox(height: 12),
            DropdownButtonFormField<DomainMatchType>(
              initialValue: _matchType,
              decoration: const InputDecoration(labelText: 'Correspondência'),
              items: [
                for (final type in DomainMatchType.values)
                  DropdownMenuItem(
                    value: type,
                    child: Text(matchTypeLabel(type)),
                  ),
              ],
              onChanged: (value) {
                if (value != null) {
                  setState(() => _matchType = value);
                }
              },
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _categoryController,
              decoration: const InputDecoration(
                labelText: 'Categoria (opcional)',
                hintText: 'ex.: user',
              ),
            ),
            const SizedBox(height: 8),
            SwitchListTile(
              contentPadding: EdgeInsets.zero,
              title: const Text('Permitir (exceção)'),
              subtitle: const Text(
                'Desligado: o domínio e subdomínios serão bloqueados.',
              ),
              value: _isAllowed,
              onChanged: (value) => setState(() => _isAllowed = value),
            ),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancelar'),
        ),
        FilledButton(
          onPressed: () {
            final domain = _domainController.text.trim();
            if (domain.isEmpty) {
              setState(() => _validationError = 'Informe um domínio.');
              return;
            }
            Navigator.pop(
              context,
              NewDomainRequest(
                domain: domain,
                matchType: _matchType,
                category: _categoryController.text.trim(),
                isAllowed: _isAllowed,
              ),
            );
          },
          child: const Text('Adicionar'),
        ),
      ],
    );
  }
}

class _DomainTile extends StatelessWidget {
  const _DomainTile({
    required this.rule,
    required this.onToggle,
    required this.onRemove,
  });

  final DomainRuleDto rule;
  final ValueChanged<bool> onToggle;
  final VoidCallback onRemove;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final removable =
        rule.source == DomainSource.user ||
        rule.source == DomainSource.imported;
    final subtitleParts = <String>[
      sourceLabel(rule.source),
      if (rule.category.isNotEmpty) rule.category,
      matchTypeLabel(rule.matchType),
    ];

    return Card(
      margin: const EdgeInsets.only(bottom: 8),
      child: ListTile(
        leading: Icon(
          rule.isAllowed ? Icons.lock_open : Icons.block,
          color: rule.isAllowed
              ? theme.colorScheme.secondary
              : theme.colorScheme.error,
        ),
        title: Text(rule.domain, maxLines: 1, overflow: TextOverflow.ellipsis),
        subtitle: Text(
          subtitleParts.join(' · '),
          maxLines: 2,
          overflow: TextOverflow.ellipsis,
          style: theme.textTheme.bodySmall?.copyWith(
            color: theme.colorScheme.onSurfaceVariant,
          ),
        ),
        trailing: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Switch(value: rule.enabled, onChanged: onToggle),
            if (removable)
              IconButton(
                tooltip: 'Remover regra',
                icon: const Icon(Icons.delete_outline),
                onPressed: onRemove,
              ),
          ],
        ),
      ),
    );
  }
}

class _ErrorState extends StatelessWidget {
  const _ErrorState({required this.message, required this.onRetry});

  final String message;
  final Future<void> Function() onRetry;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(32),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(Icons.error_outline, size: 48, color: theme.colorScheme.error),
            const SizedBox(height: 12),
            Text(
              message,
              textAlign: TextAlign.center,
              style: theme.textTheme.bodyMedium,
            ),
            const SizedBox(height: 16),
            OutlinedButton(
              onPressed: onRetry,
              child: const Text('Tentar novamente'),
            ),
          ],
        ),
      ),
    );
  }
}
