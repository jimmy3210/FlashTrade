class PerformanceReport {
  const PerformanceReport({
    required this.from,
    required this.to,
    required this.dailySnapshots,
  });

  final DateTime from;
  final DateTime to;
  final List<DailyPnlSnapshot> dailySnapshots;

  factory PerformanceReport.fromJson(Map<String, dynamic> json) {
    final from = json['from'];
    final to = json['to'];
    final snapshots = json['data'];
    if (from is! String || to is! String || snapshots is! List) {
      throw const FormatException('Invalid performance response');
    }

    return PerformanceReport(
      from: DateTime.parse(from),
      to: DateTime.parse(to),
      dailySnapshots: List.unmodifiable(
        snapshots.map(
          (snapshot) =>
              DailyPnlSnapshot.fromJson(snapshot as Map<String, dynamic>),
        ),
      ),
    );
  }
}

class DailyPnlSnapshot {
  const DailyPnlSnapshot({
    required this.snapshotDate,
    required this.totalPnl,
    required this.totalRealizedPnl,
    required this.totalMarketValue,
  });

  final DateTime snapshotDate;
  final double totalPnl;
  final double totalRealizedPnl;
  final double totalMarketValue;

  factory DailyPnlSnapshot.fromJson(Map<String, dynamic> json) {
    final snapshotDate = json['snapshotDate'];
    final totalPnl = json['totalPnl'];
    final totalRealizedPnl = json['totalRealizedPnl'];
    final totalMarketValue = json['totalMarketValue'];
    if (snapshotDate is! String ||
        totalPnl is! num ||
        totalRealizedPnl is! num ||
        totalMarketValue is! num) {
      throw const FormatException('Invalid daily performance record');
    }

    return DailyPnlSnapshot(
      snapshotDate: DateTime.parse(snapshotDate),
      totalPnl: totalPnl.toDouble(),
      totalRealizedPnl: totalRealizedPnl.toDouble(),
      totalMarketValue: totalMarketValue.toDouble(),
    );
  }
}
