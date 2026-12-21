import 'dart:math' as math;

import 'package:fl_chart/fl_chart.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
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

class PerformanceDialog extends ConsumerWidget {
  const PerformanceDialog({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context);
    final size = MediaQuery.sizeOf(context);
    final width = math.max(0.0, math.min(960.0, size.width - 24));
    final height = math.max(0.0, math.min(680.0, size.height - 24));
    final reports = List.generate(
      3,
      (monthsAgo) => ref.watch(performanceRangeProvider(monthsAgo)),
    );
    final hasError = reports.any((report) => report.hasError);
    final data = reports
        .map((report) => report.asData?.value)
        .whereType<PerformanceReport>()
        .toList();
    final isLoading = data.length != reports.length;
    final summaries = _summaries(data);
    final locale = Localizations.localeOf(context).toString();
    final monthFormat = DateFormat('yyyy-MM', locale);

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
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          l10n.performanceTitle,
                          style: const TextStyle(
                            color: AppColors.textPrimary,
                            fontSize: 20,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          _rangeLabel(summaries, monthFormat, l10n),
                          style: const TextStyle(
                            color: AppColors.textSecondary,
                            fontSize: 12,
                          ),
                        ),
                      ],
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
                  _periodChip(l10n),
                  const Spacer(),
                  IconButton(
                    tooltip: l10n.performanceRefresh,
                    onPressed: () => _refresh(ref),
                    icon: const Icon(Icons.refresh, size: 18),
                  ),
                  const SizedBox(width: 4),
                  OutlinedButton.icon(
                    onPressed: isLoading || hasError || summaries.isEmpty
                        ? null
                        : () => _copyReport(context, summaries, l10n),
                    icon: const Icon(Icons.content_copy, size: 14),
                    label: Text(l10n.performanceCopyReport),
                    style: OutlinedButton.styleFrom(
                      shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(4),
                      ),
                    ),
                  ),
                ],
              ),
              const Divider(height: 16, color: AppColors.border),
              Expanded(
                child: hasError
                    ? _errorState(context, ref, l10n)
                    : isLoading
                    ? const Center(
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : summaries.every((summary) => summary.latest == null)
                    ? _emptyState(l10n)
                    : _reportBody(context, summaries, monthFormat, l10n),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _periodChip(AppLocalizations l10n) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
      decoration: BoxDecoration(
        color: AppColors.inputBackground,
        border: Border.all(color: AppColors.border),
        borderRadius: BorderRadius.circular(4),
      ),
      child: Text(
        '${l10n.performancePeriod}: ${l10n.performanceRecentThreeMonths}',
        style: const TextStyle(color: AppColors.textSecondary, fontSize: 11),
      ),
    );
  }

  Widget _reportBody(
    BuildContext context,
    List<_MonthSummary> summaries,
    DateFormat monthFormat,
    AppLocalizations l10n,
  ) {
    final latest = summaries
        .map((summary) => summary.latest)
        .whereType<DailyPnlSnapshot>()
        .fold<DailyPnlSnapshot?>(
          null,
          (best, snapshot) =>
              best == null || snapshot.snapshotDate.isAfter(best.snapshotDate)
              ? snapshot
              : best,
        );
    if (latest == null) return _emptyState(l10n);
    final locale = Localizations.localeOf(context).toString();
    final numberFormat = NumberFormat('#,##0.00', locale);

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            Expanded(
              child: _metricCard(
                l10n.performanceLatestTotalPnl,
                latest.totalPnl,
                numberFormat,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _metricCard(
                l10n.performanceLatestRealizedPnl,
                latest.totalRealizedPnl,
                numberFormat,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: _metricCard(
                l10n.performanceMarketValue,
                latest.totalMarketValue,
                numberFormat,
                valueColor: AppColors.textPrimary,
              ),
            ),
          ],
        ),
        const SizedBox(height: 8),
        _chartPanel(summaries, monthFormat, numberFormat, l10n),
        const SizedBox(height: 8),
        Expanded(
          child: _monthlyTable(summaries, monthFormat, numberFormat, l10n),
        ),
        const SizedBox(height: 8),
        Row(
          children: [
            Expanded(
              child: Text(
                '${l10n.performanceSnapshotMetricsNote} '
                '${l10n.performanceLatestSnapshot}: '
                '${DateFormat.yMMMd(locale).format(latest.snapshotDate)}',
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(
                  color: AppColors.textSecondary,
                  fontSize: 9,
                ),
              ),
            ),
            FilledButton(
              onPressed: () => _copyReport(context, summaries, l10n),
              style: FilledButton.styleFrom(
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(4),
                ),
              ),
              child: Text(l10n.performanceCopyRecentData),
            ),
          ],
        ),
      ],
    );
  }

  Widget _metricCard(
    String title,
    double value,
    NumberFormat numberFormat, {
    Color? valueColor,
  }) {
    final color = valueColor ?? _pnlColor(value);
    return Container(
      height: 58,
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
      decoration: BoxDecoration(
        color: AppColors.inputBackground,
        border: Border.all(color: AppColors.border),
        borderRadius: BorderRadius.circular(5),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          Text(
            title,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 11,
            ),
          ),
          Text(
            '${value > 0 ? '+' : ''}${numberFormat.format(value)}',
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
              color: color,
              fontSize: 17,
              fontWeight: FontWeight.w600,
              fontFeatures: const [FontFeature.tabularFigures()],
            ),
          ),
        ],
      ),
    );
  }

  Widget _chartPanel(
    List<_MonthSummary> summaries,
    DateFormat monthFormat,
    NumberFormat numberFormat,
    AppLocalizations l10n,
  ) {
    final points = summaries
        .where((summary) => summary.latest != null)
        .toList();
    final values = points.map((summary) => summary.latest!.totalPnl).toList();
    final maxValue = values.isEmpty ? 0.0 : values.reduce(math.max);
    final minValue = values.isEmpty ? 0.0 : values.reduce(math.min);
    final bound = math.max(100.0, math.max(maxValue.abs(), minValue.abs()));
    final minY = math.min(0.0, minValue) - bound * 0.08;
    final maxY = math.max(0.0, maxValue) + bound * 0.08;
    final interval = math.max(1.0, (maxY - minY) / 3);

    return Container(
      height: 114,
      padding: const EdgeInsets.fromLTRB(10, 8, 12, 4),
      decoration: BoxDecoration(
        color: AppColors.inputBackground,
        border: Border.all(color: AppColors.border),
        borderRadius: BorderRadius.circular(5),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.performanceMonthlyTrend,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 12,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 6),
          Expanded(
            child: BarChart(
              BarChartData(
                minY: minY,
                maxY: maxY,
                alignment: BarChartAlignment.spaceAround,
                barGroups: [
                  for (var index = 0; index < points.length; index++)
                    BarChartGroupData(
                      x: index,
                      barRods: [
                        BarChartRodData(
                          toY: values[index],
                          color: _pnlColor(values[index]),
                          width: points.length == 1 ? 44 : 34,
                          borderRadius: BorderRadius.circular(2),
                        ),
                      ],
                    ),
                ],
                gridData: FlGridData(
                  drawVerticalLine: false,
                  horizontalInterval: interval,
                  getDrawingHorizontalLine: (_) => const FlLine(
                    color: AppColors.border,
                    strokeWidth: 1,
                    dashArray: [3, 3],
                  ),
                ),
                borderData: FlBorderData(show: false),
                titlesData: FlTitlesData(
                  topTitles: const AxisTitles(
                    sideTitles: SideTitles(showTitles: false),
                  ),
                  rightTitles: const AxisTitles(
                    sideTitles: SideTitles(showTitles: false),
                  ),
                  leftTitles: AxisTitles(
                    sideTitles: SideTitles(
                      showTitles: true,
                      reservedSize: 58,
                      interval: interval,
                      getTitlesWidget: (value, _) => Text(
                        NumberFormat.compact(
                          locale: numberFormat.locale,
                        ).format(value),
                        style: const TextStyle(
                          color: AppColors.textSecondary,
                          fontSize: 9,
                        ),
                      ),
                    ),
                  ),
                  bottomTitles: AxisTitles(
                    sideTitles: SideTitles(
                      showTitles: true,
                      reservedSize: 20,
                      getTitlesWidget: (value, _) {
                        final index = value.toInt();
                        if (index < 0 || index >= points.length) {
                          return const SizedBox.shrink();
                        }
                        return Padding(
                          padding: const EdgeInsets.only(top: 4),
                          child: Text(
                            monthFormat.format(points[index].month),
                            style: const TextStyle(
                              color: AppColors.textSecondary,
                              fontSize: 9,
                            ),
                          ),
                        );
                      },
                    ),
                  ),
                ),
                barTouchData: BarTouchData(
                  touchTooltipData: BarTouchTooltipData(
                    getTooltipItem: (group, _, rod, _) {
                      return BarTooltipItem(
                        numberFormat.format(rod.toY),
                        TextStyle(
                          color: _pnlColor(rod.toY),
                          fontSize: 10,
                          fontWeight: FontWeight.w600,
                        ),
                      );
                    },
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _monthlyTable(
    List<_MonthSummary> summaries,
    DateFormat monthFormat,
    NumberFormat numberFormat,
    AppLocalizations l10n,
  ) {
    final headers = [
      l10n.performanceMonth,
      l10n.performanceSnapshotDays,
      l10n.performanceMonthEndPnl,
      l10n.performanceMonthEndRealizedPnl,
      l10n.performanceMarketValue,
    ];
    const flexes = [2, 1, 2, 2, 2];

    return Container(
      decoration: BoxDecoration(
        border: Border.all(color: AppColors.border),
        borderRadius: BorderRadius.circular(5),
      ),
      child: Column(
        children: [
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 7),
            color: AppColors.inputBackground,
            child: Row(
              children: [
                for (var index = 0; index < headers.length; index++)
                  Expanded(
                    flex: flexes[index],
                    child: Text(
                      headers[index],
                      textAlign: index == 0 ? TextAlign.left : TextAlign.right,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: AppColors.textSecondary,
                        fontSize: 10,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
              ],
            ),
          ),
          Expanded(
            child: ListView.separated(
              itemCount: summaries.length,
              separatorBuilder: (_, _) =>
                  const Divider(height: 1, color: AppColors.border),
              itemBuilder: (context, index) {
                final summary = summaries[index];
                final snapshot = summary.latest;
                final cells = [
                  monthFormat.format(summary.month),
                  summary.snapshots.length.toString(),
                  snapshot == null
                      ? '—'
                      : _formattedPnl(snapshot.totalPnl, numberFormat),
                  snapshot == null
                      ? '—'
                      : _formattedPnl(snapshot.totalRealizedPnl, numberFormat),
                  snapshot == null
                      ? '—'
                      : numberFormat.format(snapshot.totalMarketValue),
                ];
                final colors = [
                  AppColors.textPrimary,
                  AppColors.textSecondary,
                  snapshot == null
                      ? AppColors.textSecondary
                      : _pnlColor(snapshot.totalPnl),
                  snapshot == null
                      ? AppColors.textSecondary
                      : _pnlColor(snapshot.totalRealizedPnl),
                  AppColors.textPrimary,
                ];

                return Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 8,
                    vertical: 6,
                  ),
                  child: Row(
                    children: [
                      for (
                        var cellIndex = 0;
                        cellIndex < cells.length;
                        cellIndex++
                      )
                        Expanded(
                          flex: flexes[cellIndex],
                          child: Text(
                            cells[cellIndex],
                            textAlign: cellIndex == 0
                                ? TextAlign.left
                                : TextAlign.right,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: TextStyle(
                              color: colors[cellIndex],
                              fontSize: 10,
                              fontFeatures: const [
                                FontFeature.tabularFigures(),
                              ],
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
    );
  }

  Widget _errorState(
    BuildContext context,
    WidgetRef ref,
    AppLocalizations l10n,
  ) {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(
            l10n.performanceLoadFailed,
            style: const TextStyle(color: AppColors.textSecondary),
          ),
          const SizedBox(height: 8),
          OutlinedButton.icon(
            onPressed: () => _refresh(ref),
            icon: const Icon(Icons.refresh, size: 16),
            label: Text(l10n.performanceRefresh),
          ),
        ],
      ),
    );
  }

  Widget _emptyState(AppLocalizations l10n) {
    return Center(
      child: Text(
        l10n.performanceEmpty,
        style: const TextStyle(color: AppColors.textSecondary),
      ),
    );
  }

  static List<_MonthSummary> _summaries(List<PerformanceReport> reports) {
    final summaries = reports.map((report) {
      final snapshots = [
        ...report.dailySnapshots,
      ]..sort((left, right) => left.snapshotDate.compareTo(right.snapshotDate));
      return _MonthSummary(
        month: DateTime(report.from.year, report.from.month),
        snapshots: List.unmodifiable(snapshots),
      );
    }).toList()..sort((left, right) => left.month.compareTo(right.month));
    return summaries;
  }

  static String _rangeLabel(
    List<_MonthSummary> summaries,
    DateFormat monthFormat,
    AppLocalizations l10n,
  ) {
    if (summaries.isEmpty) return l10n.performanceRecentThreeMonths;
    return '${l10n.performanceRecentThreeMonths} '
        '(${monthFormat.format(summaries.first.month)} - '
        '${monthFormat.format(summaries.last.month)})';
  }

  static Color _pnlColor(double value) => value < 0
      ? AppColors.loss
      : value > 0
      ? AppColors.gain
      : AppColors.textPrimary;

  static String _formattedPnl(double value, NumberFormat numberFormat) =>
      '${value > 0 ? '+' : ''}${numberFormat.format(value)}';

  static void _refresh(WidgetRef ref) {
    for (var monthsAgo = 0; monthsAgo < 3; monthsAgo++) {
      ref.invalidate(performanceRangeProvider(monthsAgo));
    }
  }

  static Future<void> _copyReport(
    BuildContext context,
    List<_MonthSummary> summaries,
    AppLocalizations l10n,
  ) async {
    final locale = Localizations.localeOf(context).toString();
    final monthFormat = DateFormat('yyyy-MM', locale);
    final lines = <String>[
      [
        l10n.performanceMonth,
        l10n.performanceSnapshotDays,
        l10n.performanceMonthEndPnl,
        l10n.performanceMonthEndRealizedPnl,
        l10n.performanceMarketValue,
      ].join(','),
      for (final summary in summaries)
        [
          monthFormat.format(summary.month),
          summary.snapshots.length,
          summary.latest?.totalPnl.toStringAsFixed(2) ?? '',
          summary.latest?.totalRealizedPnl.toStringAsFixed(2) ?? '',
          summary.latest?.totalMarketValue.toStringAsFixed(2) ?? '',
        ].join(','),
    ];

    await Clipboard.setData(ClipboardData(text: '\uFEFF${lines.join('\n')}'));
    if (!context.mounted) return;
    ScaffoldMessenger.maybeOf(
      context,
    )?.showSnackBar(SnackBar(content: Text(l10n.performanceReportCopied)));
  }
}

class _MonthSummary {
  const _MonthSummary({required this.month, required this.snapshots});

  final DateTime month;
  final List<DailyPnlSnapshot> snapshots;

  DailyPnlSnapshot? get latest => snapshots.isEmpty ? null : snapshots.last;
}
