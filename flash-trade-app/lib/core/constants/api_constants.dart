import 'package:flutter/foundation.dart';
import 'dart:io';

class ApiConstants {
  ApiConstants._();

  static String get baseUrl {
    if (kIsWeb) return 'http://localhost:8080';
    if (Platform.isAndroid) return 'http://10.0.2.2:8080';
    return 'http://localhost:8080';
  }

  static const String login = '/api/v1/auth/login';
  static const String logout = '/api/v1/auth/logout';
  static const String refresh = '/api/v1/auth/refresh';
  static const String changePassword = '/api/v1/auth/change-password';
  static const String traderProfile = '/api/v1/auth/profile';
  static const String notifications = '/api/v1/notifications';
  static const String positions = '/api/v1/portfolio/positions';
  static const String assetView = '/api/v1/portfolio/asset-view';
  static const String portfolioSyncStatus = '/api/v1/portfolio/sync-status';
  static const String dailyPnl = '/api/v1/analytics/pnl/daily';
  static const String pnlRange = '/api/v1/analytics/pnl/range';
  static const String pnlMonth = '/api/v1/analytics/pnl/month';
  static const String placeOrder = '/api/v1/trade/order';
  static const String currentAccount = '/api/v1/trade/current-account';
  static const String currentAccountSummary =
      '/api/v1/trade/current-account/summary';
  static const String currentOrderValidity =
      '/api/v1/trade/current-account/order-validity';
  static const String closeAllPositionsPreview =
      '/api/v1/trade/positions/close-all/preview';
  static const String closeAllPositionsCancelConflicts =
      '/api/v1/trade/positions/close-all/cancel-conflicts';
  static const String closeAllPositions = '/api/v1/trade/positions/close-all';
  static const String orders = '/api/v1/orders';
  static const String trades = '/api/v1/trades';
  static const String stockSearch = '/api/v1/stocks/search';
  static const String watchlist = '/api/v1/watchlist';
}
