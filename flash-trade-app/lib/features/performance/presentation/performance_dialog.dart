import 'dart:math' as math;
import 'dart:convert';
import 'dart:typed_data';

import 'package:fl_chart/fl_chart.dart';
import 'package:file_saver/file_saver.dart';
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
  int _queryMonths = 3;
  bool _dateRangeMode = false;
  DateTimeRange? _dateRange;
  DateTimeRange? _draftRange;
  bool _showDailyTable = false;

  @override
  Widget build(BuildContext context) {
    final ref = this.ref;
    final l10n = AppLocalizations.of(context);
    final size = MediaQuery.sizeOf(context);
    final width = math.min(720.0, math.max(320.0, size.width - 48));
    final height = math.min(560.0, math.max(420.0, size.height - 80));
    final reports = _dateRangeMode && _dateRange != null
        ? [
            ref.watch(
              performanceDateRangeProvider((
                from: _dateRange!.start,
                to: _dateRange!.end,
              )),
            ),
          ]
        : List.generate(
            _queryMonths,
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
                    child: Row(
                      children: [
                        Text(
                          l10n.performanceTitle,
                          style: const TextStyle(
                            color: AppColors.textPrimary,
                            fontSize: 15,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                        const SizedBox(width: 12),
                        Text(
                          _dateRangeMode && _dateRange != null
                              ? '${DateFormat.yMMMd(locale).format(_dateRange!.start)} - ${DateFormat.yMMMd(locale).format(_dateRange!.end)}'
                              : _queryMonths == 1
                              ? l10n.performanceRecentOneMonth
                              : _queryMonths == 2
                              ? l10n.performanceRecentTwoMonths
                              : l10n.performanceRecentThreeMonths,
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
                    iconSize: 20,
                    constraints: const BoxConstraints.tightFor(
                      width: 36,
                      height: 36,
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              SizedBox(
                height: 30,
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    for (final months in [1, 2, 3])
                      Padding(
                        padding: const EdgeInsets.only(right: 6),
                        child: OutlinedButton(
                          onPressed: () => setState(() {
                            _queryMonths = months;
                            _dateRangeMode = false;
                            _draftRange = null;
                          }),
                          style: OutlinedButton.styleFrom(
                            fixedSize: const Size.fromHeight(30),
                            padding: const EdgeInsets.symmetric(horizontal: 8),
                          ),
                          child: Text(
                            months == 1
                                ? l10n.performanceRecentOneMonth
                                : months == 2
                                ? l10n.performanceRecentTwoMonths
                                : l10n.performanceRecentThreeMonths,
                            style: const TextStyle(fontSize: 11),
                          ),
                        ),
                      ),
                    OutlinedButton(
                      onPressed: () => _onQuerySelection(ref, 0),
                      style: OutlinedButton.styleFrom(
                        fixedSize: const Size.fromHeight(30),
                        padding: const EdgeInsets.symmetric(horizontal: 8),
                      ),
                      child: Text(
                        l10n.performanceDateRange,
                        style: const TextStyle(fontSize: 11),
                      ),
                    ),
                    if (_dateRangeMode || _draftRange != null) ...[
                      const SizedBox(width: 8),
                      _dateField(
                        label: DateFormat('yyyy-MM-dd').format(
                          (_draftRange ?? _dateRange)?.start ?? DateTime.now(),
                        ),
                        onTap: () =>
                            _openRangeCalendarPopup(editingStart: true),
                      ),
                      const SizedBox(width: 6),
                      _dateField(
                        label: DateFormat('yyyy-MM-dd').format(
                          (_draftRange ?? _dateRange)?.end ?? DateTime.now(),
                        ),
                        onTap: () =>
                            _openRangeCalendarPopup(editingStart: false),
                      ),
                      const SizedBox(width: 6),
                      FilledButton(
                        onPressed: _draftRange == null
                            ? null
                            : () => setState(() {
                                _dateRange = _draftRange;
                                _dateRangeMode = true;
                              }),
                        style: FilledButton.styleFrom(
                          fixedSize: const Size.fromHeight(30),
                          padding: const EdgeInsets.symmetric(horizontal: 8),
                        ),
                        child: Text(
                          l10n.performanceQuery,
                          style: const TextStyle(fontSize: 11),
                        ),
                      ),
                      const SizedBox(width: 6),
                      OutlinedButton(
                        onPressed: () => setState(() {
                          _draftRange = null;
                          _dateRange = null;
                          _dateRangeMode = false;
                          _queryMonths = 3;
                        }),
                        style: OutlinedButton.styleFrom(
                          fixedSize: const Size.fromHeight(30),
                          padding: const EdgeInsets.symmetric(horizontal: 8),
                        ),
                        child: Text(
                          l10n.performanceReset,
                          style: const TextStyle(fontSize: 11),
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              const Divider(height: 16, color: AppColors.border),
              Expanded(
                child: hasError
                    ? _errorState(l10n)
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

  Future<void> _onQuerySelection(WidgetRef ref, int selection) async {
    if (selection == 0) {
      final now = DateTime.now();
      final monthStart = DateTime(now.year, now.month, 1);
      final initial =
          _draftRange ??
          _dateRange ??
          DateTimeRange(start: monthStart, end: now);
      setState(() {
        _draftRange = initial;
      });
      await _openRangeCalendarPopup(editingStart: true);
      return;
    }
    setState(() {
      _queryMonths = selection;
      _dateRangeMode = false;
    });
  }

  Widget _dateField({required String label, required VoidCallback onTap}) {
    return InkWell(
      onTap: onTap,
      child: Container(
        height: 30,
        padding: const EdgeInsets.symmetric(horizontal: 8),
        alignment: Alignment.centerLeft,
        decoration: BoxDecoration(
          color: AppColors.inputBackground,
          border: Border.all(color: AppColors.border),
          borderRadius: BorderRadius.circular(4),
        ),
        child: Text(label, style: const TextStyle(fontSize: 11)),
      ),
    );
  }

  Future<void> _openRangeCalendarPopup({required bool editingStart}) async {
    final now = DateTime.now();
    final initial =
        _draftRange ??
        _dateRange ??
        DateTimeRange(start: DateTime(now.year, now.month, 1), end: now);
    final range = await showDialog<DateTimeRange>(
      context: context,
      barrierDismissible: true,
      builder: (dialogContext) => _RangeCalendarDialog(
        initialRange: initial,
        editingStart: editingStart,
      ),
    );
    if (range == null || !mounted) return;
    setState(() => _draftRange = range);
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
          child: _performanceTable(summaries, monthFormat, numberFormat, l10n),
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
              onPressed: () => _downloadCsv(context, summaries, l10n),
              style: FilledButton.styleFrom(
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(4),
                ),
              ),
              child: Text(l10n.performanceDownloadRecentData),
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
    if (_showDailyTable) {
      return _dailyChartPanel(summaries, numberFormat, l10n);
    }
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

  Widget _dailyChartPanel(
    List<_MonthSummary> summaries,
    NumberFormat numberFormat,
    AppLocalizations l10n,
  ) {
    final snapshots = [for (final summary in summaries) ...summary.snapshots]
      ..sort((left, right) => left.snapshotDate.compareTo(right.snapshotDate));
    final values = snapshots.map((snapshot) => snapshot.totalPnl).toList();
    final maxValue = values.isEmpty ? 0.0 : values.reduce(math.max);
    final minValue = values.isEmpty ? 0.0 : values.reduce(math.min);
    final bound = math.max(100.0, math.max(maxValue.abs(), minValue.abs()));
    final minY = math.min(0.0, minValue) - bound * 0.08;
    final maxY = math.max(0.0, maxValue) + bound * 0.08;
    final interval = math.max(1.0, (maxY - minY) / 3);
    final labelInterval = snapshots.length <= 6
        ? 1
        : (snapshots.length / 5).ceil();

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
            l10n.performanceDailyTrend,
            style: const TextStyle(
              color: AppColors.textPrimary,
              fontSize: 12,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 6),
          Expanded(
            child: LineChart(
              LineChartData(
                minY: minY,
                maxY: maxY,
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
                        if (index < 0 ||
                            index >= snapshots.length ||
                            (index % labelInterval != 0 &&
                                index != snapshots.length - 1)) {
                          return const SizedBox.shrink();
                        }
                        return Padding(
                          padding: const EdgeInsets.only(top: 4),
                          child: Text(
                            DateFormat(
                              'MM-dd',
                            ).format(snapshots[index].snapshotDate),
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
                lineTouchData: const LineTouchData(enabled: false),
                lineBarsData: [
                  LineChartBarData(
                    spots: [
                      for (var index = 0; index < snapshots.length; index++)
                        FlSpot(index.toDouble(), snapshots[index].totalPnl),
                    ],
                    isCurved: false,
                    color: AppColors.gain,
                    barWidth: 2,
                    dotData: FlDotData(show: snapshots.length <= 20),
                  ),
                ],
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

    return Column(
      children: [
        Container(
          height: 20,
          padding: const EdgeInsets.symmetric(horizontal: 8),
          alignment: Alignment.center,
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
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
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
                            fontFeatures: const [FontFeature.tabularFigures()],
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
    );
  }

  Widget _performanceTable(
    List<_MonthSummary> summaries,
    DateFormat monthFormat,
    NumberFormat numberFormat,
    AppLocalizations l10n,
  ) {
    return Container(
      decoration: BoxDecoration(
        border: Border.all(color: AppColors.border),
        borderRadius: BorderRadius.circular(5),
      ),
      child: Column(
        children: [
          Container(
            height: 30,
            padding: const EdgeInsets.symmetric(horizontal: 6),
            color: AppColors.inputBackground,
            child: Row(
              children: [
                _tableTab(
                  label: l10n.performanceMonth,
                  active: !_showDailyTable,
                  onTap: () => setState(() => _showDailyTable = false),
                ),
                const SizedBox(width: 4),
                _tableTab(
                  label: l10n.performanceDaily,
                  active: _showDailyTable,
                  onTap: () => setState(() => _showDailyTable = true),
                ),
              ],
            ),
          ),
          const Divider(height: 1, color: AppColors.border),
          Expanded(
            child: _showDailyTable
                ? _dailyTable(summaries, numberFormat, l10n)
                : _monthlyTable(summaries, monthFormat, numberFormat, l10n),
          ),
        ],
      ),
    );
  }

  Widget _tableTab({
    required String label,
    required bool active,
    required VoidCallback onTap,
  }) {
    return InkWell(
      onTap: onTap,
      child: Container(
        height: 24,
        padding: const EdgeInsets.symmetric(horizontal: 8),
        alignment: Alignment.center,
        decoration: BoxDecoration(
          color: active ? AppColors.border : Colors.transparent,
          borderRadius: BorderRadius.circular(4),
        ),
        child: Text(
          label,
          style: TextStyle(
            color: active ? AppColors.textPrimary : AppColors.textSecondary,
            fontSize: 10,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
    );
  }

  Widget _dailyTable(
    List<_MonthSummary> summaries,
    NumberFormat numberFormat,
    AppLocalizations l10n,
  ) {
    final snapshots = [for (final summary in summaries) ...summary.snapshots]
      ..sort((left, right) => left.snapshotDate.compareTo(right.snapshotDate));
    if (snapshots.isEmpty) {
      return Center(
        child: Text(
          l10n.performanceEmpty,
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 11),
        ),
      );
    }
    const flexes = [2, 2, 2, 2];
    final headers = [
      l10n.performanceDate,
      l10n.performanceTotalPnl,
      l10n.performanceRealizedPnl,
      l10n.performanceMarketValue,
    ];

    return Column(
      children: [
        Container(
          height: 20,
          padding: const EdgeInsets.symmetric(horizontal: 8),
          alignment: Alignment.center,
          color: AppColors.inputBackground,
          child: Row(
            children: [
              for (var index = 0; index < headers.length; index++)
                Expanded(
                  flex: flexes[index],
                  child: Text(
                    headers[index],
                    textAlign: index == 0 ? TextAlign.left : TextAlign.right,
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
            itemCount: snapshots.length,
            separatorBuilder: (_, _) =>
                const Divider(height: 1, color: AppColors.border),
            itemBuilder: (_, index) {
              final snapshot = snapshots[index];
              final cells = [
                DateFormat('yyyy-MM-dd').format(snapshot.snapshotDate),
                _formattedPnl(snapshot.totalPnl, numberFormat),
                _formattedPnl(snapshot.totalRealizedPnl, numberFormat),
                numberFormat.format(snapshot.totalMarketValue),
              ];
              final colors = [
                AppColors.textPrimary,
                _pnlColor(snapshot.totalPnl),
                _pnlColor(snapshot.totalRealizedPnl),
                AppColors.textPrimary,
              ];
              return Padding(
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
                child: Row(
                  children: [
                    for (var i = 0; i < cells.length; i++)
                      Expanded(
                        flex: flexes[i],
                        child: Text(
                          cells[i],
                          textAlign: i == 0 ? TextAlign.left : TextAlign.right,
                          style: TextStyle(
                            color: colors[i],
                            fontSize: 10,
                            fontFeatures: const [FontFeature.tabularFigures()],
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
    );
  }

  Widget _errorState(AppLocalizations l10n) {
    return Center(
      child: Text(
        l10n.performanceLoadFailed,
        style: const TextStyle(color: AppColors.textSecondary),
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
    final grouped = <String, List<DailyPnlSnapshot>>{};
    for (final report in reports) {
      for (final snapshot in report.dailySnapshots) {
        final key =
            '${snapshot.snapshotDate.year}-${snapshot.snapshotDate.month.toString().padLeft(2, '0')}';
        grouped.putIfAbsent(key, () => []).add(snapshot);
      }
    }
    final summaries = grouped.entries.map((entry) {
      final snapshots = [
        ...entry.value,
      ]..sort((left, right) => left.snapshotDate.compareTo(right.snapshotDate));
      final parts = entry.key.split('-');
      return _MonthSummary(
        month: DateTime(int.parse(parts[0]), int.parse(parts[1])),
        snapshots: List.unmodifiable(snapshots),
      );
    }).toList()..sort((left, right) => left.month.compareTo(right.month));
    return summaries;
  }

  static Color _pnlColor(double value) => value < 0
      ? AppColors.loss
      : value > 0
      ? AppColors.gain
      : AppColors.textPrimary;

  static String _formattedPnl(double value, NumberFormat numberFormat) =>
      '${value > 0 ? '+' : ''}${numberFormat.format(value)}';

  static Future<void> _downloadCsv(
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

    final bytes = Uint8List.fromList(
      utf8.encode('\uFEFF${lines.join('\r\n')}'),
    );
    await FileSaver.instance.saveFile(
      name:
          'flashtrade-performance-${DateTime.now().toIso8601String().substring(0, 10)}',
      bytes: bytes,
      ext: 'csv',
      mimeType: MimeType.csv,
    );
    if (!context.mounted) return;
    ScaffoldMessenger.maybeOf(
      context,
    )?.showSnackBar(SnackBar(content: Text(l10n.performanceReportDownloaded)));
  }
}

class _RangeCalendarDialog extends StatefulWidget {
  const _RangeCalendarDialog({
    required this.initialRange,
    required this.editingStart,
  });

  final DateTimeRange initialRange;
  final bool editingStart;

  @override
  State<_RangeCalendarDialog> createState() => _RangeCalendarDialogState();
}

class _RangeCalendarDialogState extends State<_RangeCalendarDialog> {
  late DateTimeRange range;
  late DateTime month;
  late bool editingStart;

  @override
  void initState() {
    super.initState();
    range = widget.initialRange;
    editingStart = widget.editingStart;
    month = DateTime(
      widget.initialRange.start.year,
      widget.initialRange.start.month,
    );
  }

  @override
  Widget build(BuildContext context) {
    final secondMonth = DateTime(month.year, month.month + 1);
    return Dialog(
      backgroundColor: AppColors.cardBg,
      insetPadding: const EdgeInsets.all(24),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(5),
        side: const BorderSide(color: AppColors.border),
      ),
      child: SizedBox(
        width: 620,
        height: 280,
        child: Padding(
          padding: const EdgeInsets.all(10),
          child: Column(
            children: [
              SizedBox(
                height: 32,
                child: Row(
                  children: [
                    IconButton(
                      onPressed: () => setState(() {
                        month = DateTime(month.year, month.month - 1);
                      }),
                      icon: const Icon(Icons.chevron_left),
                      padding: EdgeInsets.zero,
                    ),
                    Expanded(
                      child: Text(
                        editingStart ? '选择开始日期' : '选择结束日期',
                        textAlign: TextAlign.center,
                        style: const TextStyle(
                          color: AppColors.textPrimary,
                          fontSize: 13,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                    IconButton(
                      onPressed: () => setState(() {
                        month = DateTime(month.year, month.month + 1);
                      }),
                      icon: const Icon(Icons.chevron_right),
                      padding: EdgeInsets.zero,
                    ),
                  ],
                ),
              ),
              Expanded(
                child: Row(
                  children: [
                    Expanded(child: _month(month)),
                    const SizedBox(width: 12),
                    Expanded(child: _month(secondMonth)),
                  ],
                ),
              ),
              SizedBox(
                height: 34,
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.end,
                  children: [
                    TextButton(
                      onPressed: () => Navigator.of(context).pop(),
                      child: const Text('取消'),
                    ),
                    const SizedBox(width: 8),
                    FilledButton(
                      onPressed: () => Navigator.of(context).pop(range),
                      child: const Text('确定'),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _month(DateTime month) {
    final now = DateTime.now();
    final earliest = DateTime(now.year - 5);
    final days = DateTime(month.year, month.month + 1, 0).day;
    final offset = DateTime(month.year, month.month, 1).weekday - 1;
    const weekdays = ['一', '二', '三', '四', '五', '六', '日'];
    return Column(
      children: [
        Text(
          DateFormat('yyyy年MM月').format(month),
          style: const TextStyle(
            color: AppColors.textPrimary,
            fontSize: 12,
            fontWeight: FontWeight.w600,
          ),
        ),
        const SizedBox(height: 6),
        Row(
          children: [
            for (final label in weekdays)
              Expanded(
                child: Text(
                  label,
                  textAlign: TextAlign.center,
                  style: const TextStyle(
                    color: AppColors.textSecondary,
                    fontSize: 10,
                  ),
                ),
              ),
          ],
        ),
        const SizedBox(height: 4),
        Expanded(
          child: GridView.builder(
            physics: const NeverScrollableScrollPhysics(),
            gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: 7,
              mainAxisSpacing: 2,
              crossAxisSpacing: 2,
              childAspectRatio: 1.8,
            ),
            itemCount: 42,
            itemBuilder: (_, index) {
              final dayOffset = index - offset;
              if (dayOffset < 0 || dayOffset >= days) {
                return const SizedBox.shrink();
              }
              final date = DateTime(month.year, month.month, dayOffset + 1);
              final disabled =
                  date.isBefore(earliest) ||
                  date.isAfter(DateTime(now.year, now.month, now.day));
              final start =
                  date.year == range.start.year &&
                  date.month == range.start.month &&
                  date.day == range.start.day;
              final end =
                  date.year == range.end.year &&
                  date.month == range.end.month &&
                  date.day == range.end.day;
              final inRange =
                  !date.isBefore(range.start) && !date.isAfter(range.end);
              return InkWell(
                onTap: disabled ? null : () => _select(date),
                child: Container(
                  alignment: Alignment.center,
                  decoration: BoxDecoration(
                    color: start || end
                        ? AppColors.gain
                        : inRange
                        ? AppColors.gain.withValues(alpha: 0.18)
                        : Colors.transparent,
                    borderRadius: BorderRadius.circular(3),
                  ),
                  child: Text(
                    '${dayOffset + 1}',
                    style: TextStyle(
                      color: disabled
                          ? AppColors.textSecondary.withValues(alpha: 0.35)
                          : start || end
                          ? Colors.white
                          : AppColors.textPrimary,
                      fontSize: 10,
                    ),
                  ),
                ),
              );
            },
          ),
        ),
      ],
    );
  }

  void _select(DateTime date) {
    setState(() {
      if (editingStart) {
        range = DateTimeRange(
          start: date,
          end: date.isAfter(range.end) ? date : range.end,
        );
        editingStart = false;
      } else {
        range = DateTimeRange(
          start: date.isBefore(range.start) ? date : range.start,
          end: date.isBefore(range.start) ? range.start : date,
        );
        editingStart = true;
      }
    });
  }
}

class _MonthSummary {
  const _MonthSummary({required this.month, required this.snapshots});

  final DateTime month;
  final List<DailyPnlSnapshot> snapshots;

  DailyPnlSnapshot? get latest => snapshots.isEmpty ? null : snapshots.last;
}
