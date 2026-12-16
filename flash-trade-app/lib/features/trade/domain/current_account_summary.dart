class CurrentAccountSummary {
  const CurrentAccountSummary({
    required this.cashBalance,
    required this.buyingPower,
    this.lastUpdatedAt,
    this.syncStatus,
    this.isStale = false,
    this.sourceEnvironment,
  });

  final double? cashBalance;
  final double? buyingPower;
  final DateTime? lastUpdatedAt;
  final String? syncStatus;
  final bool isStale;
  final String? sourceEnvironment;

  factory CurrentAccountSummary.fromJson(Map<String, dynamic> json) =>
      CurrentAccountSummary(
        cashBalance: _optionalAmount(json, 'cashBalance'),
        buyingPower: _optionalAmount(json, 'buyingPower'),
        lastUpdatedAt: _optionalDateTime(json, 'lastUpdatedAt'),
        syncStatus: _optionalString(json, 'syncStatus'),
        isStale: _optionalBool(json, 'stale') ?? false,
        sourceEnvironment: _optionalString(json, 'sourceEnvironment'),
      );
}

double? _optionalAmount(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value == null) return null;
  if (value is! num || !value.toDouble().isFinite) {
    throw FormatException('Expected numeric field "$key"');
  }
  return value.toDouble();
}

DateTime? _optionalDateTime(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value == null) return null;
  if (value is! String) {
    throw FormatException('Expected a date-time string for "$key"');
  }
  final parsed = DateTime.tryParse(value);
  if (parsed == null) {
    throw FormatException('Expected a valid date-time string for "$key"');
  }
  return parsed;
}

String? _optionalString(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value == null) return null;
  if (value is! String) throw FormatException('Expected a string for "$key"');
  return value;
}

bool? _optionalBool(Map<String, dynamic> json, String key) {
  final value = json[key];
  if (value == null) return null;
  if (value is! bool) throw FormatException('Expected a boolean for "$key"');
  return value;
}
