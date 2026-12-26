// ignore: unused_import
import 'package:intl/intl.dart' as intl;
import 'app_localizations.dart';

// ignore_for_file: type=lint

/// The translations for English (`en`).
class AppLocalizationsEn extends AppLocalizations {
  AppLocalizationsEn([String locale = 'en']) : super(locale);

  @override
  String get appName => 'FlashTrade';

  @override
  String get navHome => 'Home';

  @override
  String get navPortfolio => 'Portfolio';

  @override
  String get navTrade => 'Trade';

  @override
  String get navOrders => 'Orders';

  @override
  String get navPerformance => 'Performance';

  @override
  String get loginTitle => 'FlashTrade';

  @override
  String get loginSubtitle => 'Sign In';

  @override
  String get loginUsername => 'Login ID';

  @override
  String get loginPassword => 'Password';

  @override
  String get loginRememberUsername => 'Remember login ID';

  @override
  String get loginButton => 'Sign In';

  @override
  String get loginDemoHint =>
      'Local testing: use the seeded administrator username ft_x7pL2mK9 and the locally configured password. Demo autofill removed.';

  @override
  String get loginErrorEmpty => 'Please enter your login ID and password';

  @override
  String get loginErrorInvalid => 'Invalid login ID or password';

  @override
  String get loginErrorNetwork => 'Please check your network connection';

  @override
  String get loginErrorFailed => 'Login failed';

  @override
  String get homeTitle => 'FlashTrade';

  @override
  String get homeTotalAssets => 'Total Asset Value';

  @override
  String get homeDailyPnl => 'Unrealized P&L: ';

  @override
  String get homeTopPositions => 'Top 5 Positions';

  @override
  String get homeNoPosions => 'No positions';

  @override
  String get homeDailyChart => 'Daily P&L (History)';

  @override
  String get homeNoChartData => 'No P&L data';

  @override
  String get homeLogout => 'Logout';

  @override
  String get logoutServerRevocationUnconfirmed =>
      'Local credentials were cleared, but server session revocation could not be confirmed.';

  @override
  String get homeRefresh => 'Refresh';

  @override
  String get networkUnavailable =>
      'No network connection. Connect to a network and try again.';

  @override
  String get serverConnectionFailed =>
      'The server is still unreachable. Check your network or contact your administrator.';

  @override
  String get serverConnecting => 'Connecting to server…';

  @override
  String get marketStreamReconnecting =>
      'The live market feed is disconnected and reconnecting; other features remain available.';

  @override
  String get settingsTitle => 'Settings';

  @override
  String get settingsClose => 'Close settings';

  @override
  String get settingsChangePasswordTitle => 'Change password';

  @override
  String get settingsPasswordLengthHint =>
      'Password must be at least 12 and at most 100 characters; 12 to 36 is recommended. Do not use your username or login ID as the password; do not include the full identifier if it is at least 4 characters long.';

  @override
  String get settingsPasswordContainsIdentity =>
      'Do not use your username or login ID as the password; do not include the full identifier if it is at least 4 characters long.';

  @override
  String get settingsPasswordAdvice =>
      '• Include at least one uppercase letter, one lowercase letter, one number, and one symbol.\n• 12 to 36 characters is recommended.\n• Do not use your username or login ID as the password; if it is at least 4 characters, do not include the full identifier.\n• Avoid names, birthdays, phone numbers, and other personal information.';

  @override
  String get settingsCurrentPassword => 'Current password';

  @override
  String get settingsNewPassword => 'New password';

  @override
  String get settingsConfirmPassword => 'Confirm new password';

  @override
  String get settingsCurrentPasswordRequired => 'Enter your current password.';

  @override
  String get settingsNewPasswordRequired => 'Enter a new password.';

  @override
  String get settingsConfirmPasswordRequired => 'Re-enter your new password.';

  @override
  String get settingsPasswordsDoNotMatch => 'The new passwords do not match.';

  @override
  String get settingsPasswordUnchanged =>
      'The new password must differ from the current password.';

  @override
  String get settingsCurrentPasswordIncorrect =>
      'The current password is incorrect.';

  @override
  String get settingsPasswordChangeSuccess => 'Password updated.';

  @override
  String get settingsPasswordChangeFailed =>
      'Password change failed. Check your input and try again.';

  @override
  String get settingsPasswordChangeUnconfirmed =>
      'We couldn\'t confirm whether your password changed. Try signing in with the new password.';

  @override
  String get settingsSavePassword => 'Save new password';

  @override
  String get settingsShowPasswords => 'Show passwords';

  @override
  String get settingsHidePasswords => 'Hide passwords';

  @override
  String get settingsDisplayNameTitle => 'User information';

  @override
  String get settingsBasicProfile => 'Basic Profile';

  @override
  String get settingsDisplayName => 'Username';

  @override
  String get settingsDisplayNameRequired => 'Enter a username.';

  @override
  String get settingsDisplayNameTooLong =>
      'Username must be at most 50 characters.';

  @override
  String get settingsSaveDisplayName => 'Save username';

  @override
  String get settingsDisplayNameSuccess => 'Username updated.';

  @override
  String get settingsDisplayNameFailed =>
      'Could not update the username. Try again.';

  @override
  String get settingsProfileLoadFailed =>
      'Could not load your profile. Check your connection and retry.';

  @override
  String get settingsProfileSubtitle =>
      'Manage your account details and session security';

  @override
  String get settingsAccountId => 'Account ID';

  @override
  String get settingsTraderAccount => 'Trading account';

  @override
  String get settingsSessionTitle => 'Session and security';

  @override
  String get settingsSessionDescription =>
      'View the current session status or sign out.';

  @override
  String get settingsCurrentSession => 'Current session';

  @override
  String get settingsSessionActive => 'Signed in';

  @override
  String get settingsLogoutCurrentSession => 'Sign out';

  @override
  String get settingsProfileLoading => 'Loading account information…';

  @override
  String get settingsProfileRetry => 'Retry';

  @override
  String get notificationsTitle => 'Notifications';

  @override
  String get notificationsRecentHint =>
      'Only notifications from the last 7 days are shown.';

  @override
  String get notificationsEmpty => 'No notifications in the last 7 days.';

  @override
  String get notificationsLoadFailed =>
      'Could not load notifications. Check your connection and retry.';

  @override
  String get notificationsRetry => 'Retry';

  @override
  String get notificationsRefresh => 'Refresh notifications';

  @override
  String get notificationsClose => 'Close notifications';

  @override
  String get notificationsRead => 'Read';

  @override
  String get notificationsUnread => 'Unread';

  @override
  String get notificationsMarkRead => 'Mark as read';

  @override
  String get notificationsMarkAllRead => 'Mark all as read';

  @override
  String get notificationsActionFailed =>
      'Could not update notification status. Refresh and check again.';

  @override
  String get notificationsBrokerUnavailableTitle =>
      'A service is temporarily unavailable';

  @override
  String get notificationsBrokerUnavailableContent =>
      'Some account services are temporarily unavailable. If a trade result is unconfirmed, check the order status and do not resubmit. We will notify you when service is restored.';

  @override
  String get notificationsBrokerRecoveredTitle => 'Service has been restored';

  @override
  String get notificationsBrokerRecoveredContent =>
      'The affected services are available again. If a trade result was unconfirmed, check the order status before continuing.';

  @override
  String get portfolioTitle => 'Portfolio';

  @override
  String get portfolioTotalValue => 'Total Value';

  @override
  String get portfolioUnrealizedPnl => 'Unrealized P&L';

  @override
  String get portfolioCount => 'Positions';

  @override
  String get portfolioAvg => 'Avg Cost';

  @override
  String get portfolioEmpty => 'No positions';

  @override
  String get performanceTitle => 'Performance Overview';

  @override
  String get performanceMonth => 'Month';

  @override
  String get performanceDaily => 'Daily';

  @override
  String get performanceDate => 'Date';

  @override
  String get performanceTotalPnl => 'Total P&L';

  @override
  String get performanceRealizedPnl => 'Realized P&L';

  @override
  String get performanceMarketValue => 'Account Market Value';

  @override
  String get performanceEmpty =>
      'No performance data for the last three months.';

  @override
  String get performanceLoadFailed =>
      'Unable to load performance data. Please try again.';

  @override
  String get performanceRefresh => 'Refresh performance';

  @override
  String get performanceRecentThreeMonths => 'Last 3 months';

  @override
  String get performanceRecentOneMonth => 'Last 1 Month';

  @override
  String get performanceRecentTwoMonths => 'Last 2 Months';

  @override
  String get performanceDateRange => 'By date range';

  @override
  String get performanceQuery => 'Query';

  @override
  String get performanceReset => 'Reset';

  @override
  String get performancePeriod => 'Period';

  @override
  String get performanceLatestTotalPnl => 'Latest Total P&L';

  @override
  String get performanceLatestRealizedPnl => 'Latest Realized P&L';

  @override
  String get performanceMonthlyTrend => 'Month-end Total P&L Trend';

  @override
  String get performanceDailyTrend => 'Daily Total P&L Trend';

  @override
  String get performanceSnapshotDays => 'Snapshot Days';

  @override
  String get performanceMonthEndPnl => 'Period-end Total P&L';

  @override
  String get performanceMonthEndRealizedPnl => 'Period-end Realized P&L';

  @override
  String get performanceDownloadReport => 'Download CSV';

  @override
  String get performanceReportDownloaded => 'Performance CSV downloaded.';

  @override
  String get performanceDownloadRecentData => 'Download Last 3 Months CSV';

  @override
  String get performanceLatestSnapshot => 'Latest snapshot';

  @override
  String get performanceSnapshotMetricsNote =>
      'Monthly values show each month\'s last account snapshot.';

  @override
  String get tradeTitle => 'Place Order';

  @override
  String get tradeSymbol => 'Symbol';

  @override
  String get tradeSymbolHint => 'e.g. AAPL';

  @override
  String get tradeSide => 'Side';

  @override
  String get tradeBuy => 'Buy';

  @override
  String get tradeSell => 'Sell';

  @override
  String get tradeOrderType => 'Order Type';

  @override
  String get tradeMarket => 'Market';

  @override
  String get tradeLimit => 'Limit';

  @override
  String get tradeQuantity => 'Quantity (shares)';

  @override
  String get tradeQuantityHint => 'e.g. 100';

  @override
  String get tradePrice => 'Price (¥)';

  @override
  String get tradePriceHint => 'e.g. 150.00';

  @override
  String get tradeSubmitBuy => 'Confirm Buy';

  @override
  String get tradeSubmitSell => 'Confirm Sell';

  @override
  String tradeConfirmTitle(String side) {
    return 'Confirm $side Order';
  }

  @override
  String tradeConfirmBodyMarket(String side, String symbol, String qty) {
    return '$side $qty shares of $symbol at market price?';
  }

  @override
  String tradeConfirmBodyLimit(
    String side,
    String symbol,
    String qty,
    String price,
  ) {
    return '$side $qty shares of $symbol at ¥$price?';
  }

  @override
  String get tradeSuccess => 'Order placed successfully';

  @override
  String get tradeFailed => 'Order failed';

  @override
  String get tradeCancel => 'Cancel';

  @override
  String get tradeValidSymbolEmpty => 'Please enter a symbol';

  @override
  String get tradeValidSymbolFormat => '1–5 uppercase letters only';

  @override
  String get tradeValidQtyEmpty => 'Please enter quantity';

  @override
  String get tradeValidQtyMin => 'Must be a positive integer';

  @override
  String get tradeValidPriceEmpty => 'Please enter price';

  @override
  String get tradeValidPriceMin => 'Must be greater than 0';

  @override
  String get ordersTitle => 'Order History';

  @override
  String get ordersTabOrders => 'Orders';

  @override
  String get ordersTabTrades => 'Trades';

  @override
  String get ordersFilterAll => 'All';

  @override
  String get ordersFilterPending => 'Pending';

  @override
  String get ordersFilterFilled => 'Filled';

  @override
  String get ordersEmpty => 'No orders';

  @override
  String get tradesEmpty => 'No trades';

  @override
  String get ordersCancelTitle => 'Cancel Order';

  @override
  String get ordersCancelBody => 'Are you sure you want to cancel this order?';

  @override
  String get ordersCancelYes => 'Yes, Cancel';

  @override
  String get ordersCancelNo => 'No';

  @override
  String get ordersCancelSuccess => 'Order cancelled';

  @override
  String get ordersCancelFailed => 'Cancel failed';

  @override
  String get ordersFee => 'Fee';

  @override
  String get ordersBuy => 'Buy';

  @override
  String get ordersSell => 'Sell';

  @override
  String get statusPending => 'Pending';

  @override
  String get statusFilled => 'Filled';

  @override
  String get statusCancelled => 'Cancelled';

  @override
  String get statusUnknown => 'Unknown';

  @override
  String get orderTypeMarket => 'Market';

  @override
  String get orderTypeLimit => 'Limit';

  @override
  String get desktopAssetOverview => 'Asset Overview';

  @override
  String get desktopPositions => 'Positions';

  @override
  String get closeAllPositionsButton => 'Close All';

  @override
  String get closeAllPositionsHelpTitle => 'About Close All';

  @override
  String get closeAllPositionsHelpContent =>
      'Unfilled orders for the symbols being closed are canceled as part of Close All. Review the close plan before confirming.';

  @override
  String get closeAllPositionsPreviewTitle => 'Review Close Plan';

  @override
  String get closeAllPositionsWarning =>
      'This plan is based on current positions. Confirming submits each order as market DAY. Acceptance does not mean filled; do not resubmit if a result is unconfirmed.';

  @override
  String closeAllPositionsConfirm(int count) {
    return 'Submit $count close orders';
  }

  @override
  String get closeAllPositionsCancel => 'Cancel';

  @override
  String get closeAllPositionsDismiss => 'Close';

  @override
  String get closeAllPositionsEffectClose => 'Close';

  @override
  String get closeAllPositionsEmpty =>
      'There are no positions available to close';

  @override
  String get closeAllPositionsLoading => 'Working…';

  @override
  String get closeAllPositionsResultTitle => 'Close Order Submission Results';

  @override
  String get closeAllPositionsStatusAccepted => 'Accepted (fill not confirmed)';

  @override
  String get closeAllPositionsStatusUnknown => 'Waiting for confirmation';

  @override
  String get closeAllPositionsStatusNotSubmitted => 'Not submitted';

  @override
  String get closeAllPositionsStatusRejected => 'Not submitted / rejected';

  @override
  String get closeAllPositionsPreviewFailed =>
      'Could not obtain a complete close preview. No orders were submitted.';

  @override
  String get closeAllPositionsExecutionUnknown =>
      'Submission result is unconfirmed. Do not resubmit.';

  @override
  String closeAllPositionsOrderLine(
    String symbol,
    String positionEffect,
    String side,
    int quantity,
    String orderType,
    String timeInForce,
  ) {
    return '$symbol · $positionEffect $side $quantity · $orderType / $timeInForce';
  }

  @override
  String get desktopDailyPnl => 'Daily P&L';

  @override
  String get desktopOrderPanel => 'Orders / Trades';

  @override
  String get desktopRefreshAll => 'Refresh All';

  @override
  String get desktopPlaceOrder => 'Place Order';

  @override
  String desktopTapToFill(String symbol) {
    return 'Trade $symbol';
  }

  @override
  String get desktopSearchStocksHint => 'Search Stocks';

  @override
  String get desktopMarket => 'Market';

  @override
  String get desktopBuyingPower => 'Buying Power';

  @override
  String get desktopCash => 'Cash';

  @override
  String get desktopMarketPreMarket => 'Pre-market';

  @override
  String get desktopMarketOpen => 'Open';

  @override
  String get desktopMarketAfterHours => 'After hours';

  @override
  String get desktopMarketOvernight => 'Overnight';

  @override
  String get desktopMarketClosed => 'Closed';

  @override
  String get desktopMarketUnknown => 'Unknown';

  @override
  String get desktopAccountNotBound => 'Not bound';

  @override
  String get desktopHeaderDataUnavailable => 'Unavailable';

  @override
  String get desktopWatchList => 'Watchlist';

  @override
  String get desktopSearchWatchListHint => 'Search Watchlist';

  @override
  String get desktopEditWatchlist => 'Edit';

  @override
  String get desktopLast => 'Last';

  @override
  String get desktopChangePercent => 'Change %';

  @override
  String get desktopBid => 'Bid';

  @override
  String get desktopAsk => 'Ask';

  @override
  String get desktopSpread => 'Spread';

  @override
  String get desktopVolume => 'Volume';

  @override
  String get desktopAvg10D => '10D Avg';

  @override
  String get desktopPrevClose => 'Prev Close';

  @override
  String get desktopPriceChartPlaceholder => 'Price Chart';

  @override
  String get desktopAddToWatchlist => 'Add to watchlist';

  @override
  String get desktopAlreadyInWatchlist => 'Already in watchlist';

  @override
  String get desktopDayRange => 'Day Range';

  @override
  String get desktop52WRange => '52W Range';

  @override
  String get desktopOrderEntry => 'Order Entry';

  @override
  String get desktopQty => 'Qty';

  @override
  String get desktopTif => 'TIF';

  @override
  String get desktopEstimatedAmount => 'Est. Amount';

  @override
  String get desktopPreviewSell => 'Preview Sell';

  @override
  String get desktopPreviewBuy => 'Preview Buy';

  @override
  String get desktopTotalMarketValue => 'Total Market Value';

  @override
  String get desktopMarketValue => 'Market Value';

  @override
  String get desktopOrders => 'Orders';

  @override
  String get desktopOrderTabWorking => 'Working';

  @override
  String get desktopOrderTabFilled => 'Filled';

  @override
  String get desktopOrderTabCancelled => 'Cancelled';

  @override
  String get desktopViewAllOrders => 'View All Orders';

  @override
  String get desktopAccountSummary => 'Account Summary';

  @override
  String get desktopNetLiquidation => 'Net Liquidation';

  @override
  String get desktopCashBalance => 'Cash Balance';

  @override
  String get desktopYtdPnl => 'YTD P&L';

  @override
  String desktopDataAsOf(String time) {
    return 'Data as of $time';
  }

  @override
  String get desktopConnected => 'Connected';

  @override
  String get desktopIndexDataUnavailable => 'No index market data';

  @override
  String get errorLoadFailed => 'Failed to load data';

  @override
  String get portfolioSnapshotSyncRunning =>
      'Syncing in the background; showing the latest saved snapshot';

  @override
  String get portfolioSnapshotSyncFailed =>
      'Sync failed; showing the latest saved snapshot';

  @override
  String portfolioSnapshotSyncFailedAt(Object time) {
    return 'Sync failed; showing the last successful snapshot from $time';
  }

  @override
  String get portfolioSnapshotNotSynced => 'Waiting for the first account sync';

  @override
  String portfolioSnapshotUpdatedAt(String time) {
    return 'Snapshot updated: $time';
  }

  @override
  String get errorRetry => 'Retry';

  @override
  String get btnConfirm => 'Confirm';

  @override
  String get btnCancel => 'Cancel';
}
