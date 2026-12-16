import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../../core/constants/app_colors.dart';
import '../../../l10n/app_localizations.dart';
import '../domain/models.dart';
import '../providers/performance_provider.dart';

Future<void> showPerformanceDialog(BuildContext context) {
  return showDialog<void>(
    context: context,
    builder: (_) => const PerformanceDialog(),
  );
}

class PerformanceDialog extends ConsumerStatefulWidget {
  const PerformanceDialog({super.key});

  @override
  ConsumerState<PerformanceDialog> createState() => _PerformanceDialogState();
}

class _PerformanceDialogState extends ConsumerState<PerformanceDialog> {
  int _selectedMonthsAgo = 0;

  List<DateTime> _availableMonths(DateTime currentMonth) {
    return List.generate(
      3,
      (index) => DateTime(currentMonth.year, currentMonth.month - index),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final size = MediaQuery.sizeOf(context);
    final width = math.max(0.0, math.min(960.0, size.width - 24));
    final height = math.max(0.0, math.min(680.0, size.height - 24));
    final latestReport = ref.watch(performanceRangeProvider(0)).asData?.value;
    final currentMonth = latestReport == null
        ? DateTime.now()
        : DateTime(latestReport.from.year, latestReport.from.month);

    return Dialog(
      backgroundColor: AppColors.cardBg,
      insetPadding: const EdgeInsets.all(12),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(5),
        side: const BorderSide(color: AppColors.border),
      ),
      child: SizedBox(
        width: width,
        height: height,
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            children: [
              Row(
                children: [
                  Expanded(
                    child: Text(
                      l10n.performanceTitle,
                      style: const TextStyle(
                        color: AppColors.textPrimary,
                        fontSize: 20,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                  IconButton(
                    tooltip: l10n.settingsClose,
                    onPressed: () => Navigator.of(context).pop(),
                    icon: const Icon(Icons.close),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              Row(
                children: [
                  Text(
                    l10n.performanceMonth,
                    style: const TextStyle(color: AppColors.textSecondary),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Container(
                      height: 42,
                      padding: const EdgeInsets.symmetric(horizontal: 10),
                      decoration: BoxDecoration(
                        border: Border.all(color: AppColors.border),
                        borderRadius: BorderRadius.circular(5),
                      ),
                      child: DropdownButtonHideUnderline(
                        child: DropdownButton<int>(
                          value: _selectedMonthsAgo,
                          isExpanded: true,
                          dropdownColor: AppColors.cardBg,
                          borderRadius: BorderRadius.circular(5),
                          items: _availableMonths(currentMonth)
                              .asMap()
                              .entries
                              .map(
                                (entry) => DropdownMenuItem(
                                  value: entry.key,
                                  child: Text(
                                    DateFormat.yMMMM(
                                      Localizations.localeOf(
                                        context,
                                      ).toString(),
                                    ).format(entry.value),
                                  ),
                                ),
                              )
                              .toList(),
                          onChanged: (monthsAgo) {
                            if (monthsAgo != null) {
                              setState(() => _selectedMonthsAgo = monthsAgo);
                            }
                          },
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                  IconButton(
                    tooltip: l10n.performanceRefresh,
                    onPressed: () => ref.invalidate(
                      performanceRangeProvider(_selectedMonthsAgo),
                    ),
                    icon: const Icon(Icons.refresh),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              const Divider(height: 1, color: AppColors.border),
              const SizedBox(height: 8),
              Expanded(child: _buildReport(context, l10n)),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildReport(BuildContext context, AppLocalizations l10n) {
    return ref
        .watch(performanceRangeProvider(_selectedMonthsAgo))
        .when(
          loading: () => const SizedBox.shrink(),
          error: (_, _) => const SizedBox.shrink(),
          data: (report) => _buildData(context, l10n, report),
        );
  }

  Widget _buildData(
    BuildContext context,
    AppLocalizations l10n,
    PerformanceReport report,
  ) {
    if (report.dailySnapshots.isEmpty) return const SizedBox.shrink();

    final locale = Localizations.localeOf(context).toString();
    final numberFormat = NumberFormat('#,##0.00', locale);
    final dateFormat = DateFormat.yMMMd(locale);

    return Scrollbar(
      child: SingleChildScrollView(
        child: SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          child: DataTable(
            headingRowHeight: 40,
            dataRowMinHeight: 42,
            dataRowMaxHeight: 50,
            horizontalMargin: 12,
            columnSpacing: 24,
            columns: [
              DataColumn(label: Text(l10n.performanceDate)),
              DataColumn(label: Text(l10n.performanceTotalPnl), numeric: true),
              DataColumn(
                label: Text(l10n.performanceRealizedPnl),
                numeric: true,
              ),
              DataColumn(
                label: Text(l10n.performanceMarketValue),
                numeric: true,
              ),
            ],
            rows: report.dailySnapshots
                .map(
                  (snapshot) => DataRow(
                    cells: [
                      DataCell(Text(dateFormat.format(snapshot.snapshotDate))),
                      DataCell(_pnlValue(snapshot.totalPnl, numberFormat)),
                      DataCell(
                        _pnlValue(snapshot.totalRealizedPnl, numberFormat),
                      ),
                      DataCell(
                        Text(numberFormat.format(snapshot.totalMarketValue)),
                      ),
                    ],
                  ),
                )
                .toList(),
          ),
        ),
      ),
    );
  }

  Widget _pnlValue(double value, NumberFormat numberFormat) {
    final sign = value > 0 ? '+' : '';
    final color = value < 0
        ? AppColors.loss
        : value > 0
        ? AppColors.gain
        : AppColors.textPrimary;
    return Text(
      '$sign${numberFormat.format(value)}',
      style: TextStyle(color: color),
    );
  }
}
