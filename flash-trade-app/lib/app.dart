import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:go_router/go_router.dart';
import 'package:window_manager/window_manager.dart';
import 'core/constants/app_colors.dart';
import 'core/network/read_retry.dart';
import 'core/theme/app_button_styles.dart';
import 'features/auth/presentation/login_screen.dart';
import 'features/auth/presentation/logout_action.dart';
import 'features/auth/presentation/splash_screen.dart';
import 'features/auth/providers/user_session_provider.dart';
import 'features/desktop/desktop_dashboard.dart';
import 'features/settings/presentation/settings_screen.dart';
import 'features/notifications/presentation/notification_screen.dart';
import 'features/notifications/providers/notification_provider.dart';
import 'features/performance/presentation/performance_dialog.dart';
import 'features/trade/domain/current_account_summary.dart';
import 'features/trade/domain/order_validity_window.dart';
import 'features/trade/presentation/quick_trade_workspace_screen.dart';
import 'features/trade/providers/trade_provider.dart';
import 'features/watchlist/providers/watchlist_provider.dart';
import 'l10n/app_localizations.dart';

const _windowControlButtonExtent = 34.0;
const _windowControlButtonGap = 8.0;
const _windowControlsReservedWidth =
    _windowControlButtonExtent * 3 + _windowControlButtonGap * 2 + 8;
// ─────────────────────────────────────────
// ルーター定義
// ─────────────────────────────────────────
final _router = GoRouter(
  initialLocation: '/splash',
  routes: [
    GoRoute(path: '/splash', builder: (_, _) => const SplashScreen()),
    GoRoute(path: '/login', builder: (_, _) => const LoginScreen()),
    ShellRoute(
      builder: (context, state, child) =>
          MainShell(location: state.uri.path, child: child),
      routes: [
        GoRoute(
          path: '/home/dashboard',
          builder: (_, _) => const DesktopDashboard(),
        ),
        GoRoute(
          path: '/home/quick-trade',
          builder: (_, _) => const QuickTradeWorkspaceScreen(),
        ),
      ],
    ),
  ],
);

// ─────────────────────────────────────────
// アプリルート
// ─────────────────────────────────────────
class FlashTradeApp extends StatelessWidget {
  const FlashTradeApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp.router(
      title: 'FlashTrade',
      debugShowCheckedModeBanner: false,
      theme: _buildDarkTheme(),
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      locale: const Locale('zh'),
      routerConfig: _router,
      builder: (context, child) =>
          _WindowControlsOverlay(child: child ?? const SizedBox.shrink()),
    );
  }

  ThemeData _buildDarkTheme() => ThemeData(
    useMaterial3: true,
    brightness: Brightness.dark,
    scaffoldBackgroundColor: AppColors.primaryBg,
    colorScheme: const ColorScheme.dark(
      primary: AppColors.accent,
      secondary: AppColors.accent,
      surface: AppColors.cardBg,
      error: AppColors.loss,
      onPrimary: AppColors.textPrimary,
      onSurface: AppColors.textPrimary,
    ),
    appBarTheme: const AppBarTheme(
      backgroundColor: AppColors.primaryBg,
      foregroundColor: AppColors.textPrimary,
      elevation: 0,
      surfaceTintColor: Colors.transparent,
      titleTextStyle: TextStyle(
        color: AppColors.textPrimary,
        fontSize: 18,
        fontWeight: FontWeight.w600,
      ),
      iconTheme: IconThemeData(color: AppColors.textPrimary),
      actionsIconTheme: IconThemeData(color: AppColors.textSecondary),
    ),
    cardTheme: const CardThemeData(
      color: AppColors.cardBg,
      elevation: 2,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.all(Radius.circular(5)),
        side: BorderSide(color: AppColors.border),
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: AppColors.inputBackground,
      contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(4),
        borderSide: const BorderSide(color: AppColors.inputBorder),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(4),
        borderSide: const BorderSide(color: AppColors.inputBorder),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(4),
        borderSide: const BorderSide(color: AppColors.accent, width: 1.5),
      ),
      disabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(4),
        borderSide: const BorderSide(color: AppColors.disabledInputBorder),
      ),
      errorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(4),
        borderSide: const BorderSide(color: AppColors.loss),
      ),
      focusedErrorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(4),
        borderSide: const BorderSide(color: AppColors.loss),
      ),
      hintStyle: const TextStyle(color: AppColors.textSecondary),
      labelStyle: const TextStyle(color: AppColors.textSecondary),
    ),
    elevatedButtonTheme: ElevatedButtonThemeData(
      style: ElevatedButton.styleFrom(
        backgroundColor: AppColors.accent,
        foregroundColor: AppColors.textPrimary,
        padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 14),
        elevation: 0,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(4)),
      ).copyWith(overlayColor: appButtonInteractionOverlay),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(4)),
      ).copyWith(overlayColor: appButtonInteractionOverlay),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(4)),
      ).copyWith(overlayColor: appButtonInteractionOverlay),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(4)),
      ).copyWith(overlayColor: appButtonInteractionOverlay),
    ),
    iconButtonTheme: IconButtonThemeData(
      style: IconButton.styleFrom(
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(4)),
      ).copyWith(overlayColor: appButtonInteractionOverlay),
    ),
    popupMenuTheme: PopupMenuThemeData(
      color: AppColors.cardBg,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(5)),
    ),
    bottomNavigationBarTheme: const BottomNavigationBarThemeData(
      backgroundColor: AppColors.cardBg,
      selectedItemColor: AppColors.accent,
      unselectedItemColor: AppColors.textSecondary,
      type: BottomNavigationBarType.fixed,
      elevation: 0,
    ),
    navigationRailTheme: const NavigationRailThemeData(
      backgroundColor: AppColors.cardBg,
      selectedIconTheme: IconThemeData(color: AppColors.accent),
      unselectedIconTheme: IconThemeData(color: AppColors.textSecondary),
      selectedLabelTextStyle: TextStyle(color: AppColors.accent),
      unselectedLabelTextStyle: TextStyle(color: AppColors.textSecondary),
    ),
    dividerColor: AppColors.border,
    cardColor: AppColors.cardBg,
    dialogTheme: DialogThemeData(
      backgroundColor: AppColors.cardBg,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(5)),
    ),
    tabBarTheme: const TabBarThemeData(
      indicatorColor: AppColors.accent,
      labelColor: AppColors.accent,
      unselectedLabelColor: AppColors.textSecondary,
    ),
    snackBarTheme: const SnackBarThemeData(
      backgroundColor: AppColors.cardBg,
      contentTextStyle: TextStyle(color: AppColors.textPrimary),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.all(Radius.circular(5)),
      ),
    ),
  );
}

class _WindowControlsOverlay extends StatefulWidget {
  const _WindowControlsOverlay({required this.child});

  final Widget child;

  @override
  State<_WindowControlsOverlay> createState() => _WindowControlsOverlayState();
}

class _WindowControlsOverlayState extends State<_WindowControlsOverlay>
    with WindowListener {
  static const _desktopPlatforms = {
    TargetPlatform.windows,
    TargetPlatform.macOS,
    TargetPlatform.linux,
  };

  bool _isMaximized = false;

  bool get _isDesktop =>
      !kIsWeb && _desktopPlatforms.contains(defaultTargetPlatform);

  @override
  void initState() {
    super.initState();
    if (_isDesktop) {
      windowManager.addListener(this);
      _loadWindowState();
    }
  }

  @override
  void dispose() {
    if (_isDesktop) windowManager.removeListener(this);
    super.dispose();
  }

  Future<void> _loadWindowState() async {
    final maximized = await windowManager.isMaximized();
    if (!mounted) return;
    setState(() => _isMaximized = maximized);
  }

  Future<void> _toggleMaximize() async {
    final maximize = !_isMaximized;
    if (maximize) {
      await windowManager.maximize();
    } else {
      await windowManager.unmaximize();
    }
    if (!mounted) return;
    setState(() => _isMaximized = maximize);
  }

  @override
  void onWindowMaximize() {
    if (mounted) setState(() => _isMaximized = true);
  }

  @override
  void onWindowUnmaximize() {
    if (mounted) setState(() => _isMaximized = false);
  }

  @override
  Widget build(BuildContext context) {
    if (!_isDesktop) return widget.child;
    return Stack(
      fit: StackFit.expand,
      children: [
        widget.child,
        Positioned(
          top: 0,
          right: 0,
          child: SizedBox(
            width: 220,
            height: 110,
            child: Overlay(
              initialEntries: [
                OverlayEntry(
                  builder: (context) => Align(
                    alignment: Alignment.topRight,
                    child: Padding(
                      padding: const EdgeInsets.only(top: 7),
                      child: Material(
                        color: Colors.transparent,
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            _HeaderWindowButton(
                              icon: Icons.remove,
                              tooltip: '最小化',
                              onPressed: windowManager.minimize,
                            ),
                            const SizedBox(width: _windowControlButtonGap),
                            _HeaderWindowButton(
                              icon: _isMaximized
                                  ? Icons.filter_none
                                  : Icons.crop_square,
                              tooltip: _isMaximized ? '恢复' : '最大化',
                              onPressed: _toggleMaximize,
                            ),
                            const SizedBox(width: _windowControlButtonGap),
                            _HeaderWindowButton(
                              icon: Icons.close,
                              tooltip: '关闭',
                              onPressed: windowManager.close,
                              isDestructive: true,
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}

// ─────────────────────────────────────────
// メインシェル（ナビゲーション共通）
// レスポンシブ: 幅 >= 800px → NavigationRail
//              幅  < 800px → BottomNavigationBar
// ─────────────────────────────────────────
class MainShell extends ConsumerWidget {
  const MainShell({super.key, required this.location, required this.child});

  final String location;
  final Widget child;

  int get _currentIndex {
    if (location.startsWith('/home/quick-trade')) return 1;
    return 0;
  }

  void _onTap(BuildContext context, int index) {
    if (index == 2) {
      showPerformanceDialog(context);
      return;
    }
    final routes = ['/home/dashboard', '/home/quick-trade'];
    context.go(routes[index]);
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context);
    final connectionNotice = ref.watch(connectionNoticeProvider);
    final destinations = [
      _NavDestination(
        icon: Icons.home_outlined,
        activeIcon: Icons.home,
        label: l10n.navHome,
      ),
      _NavDestination(
        icon: Icons.bolt_outlined,
        activeIcon: Icons.bolt,
        label: '快速交易',
      ),
      _NavDestination(
        icon: Icons.query_stats_outlined,
        activeIcon: Icons.query_stats,
        label: l10n.navPerformance,
      ),
    ];

    return LayoutBuilder(
      builder: (context, constraints) {
        final shell = constraints.maxWidth >= 800
            ? _DesktopShell(location: location, child: child)
            : Scaffold(
                backgroundColor: AppColors.primaryBg,
                body: child,
                bottomNavigationBar: BottomNavigationBar(
                  currentIndex: _currentIndex,
                  onTap: (i) => _onTap(context, i),
                  items: destinations
                      .map(
                        (d) => BottomNavigationBarItem(
                          icon: Icon(d.icon),
                          activeIcon: Icon(d.activeIcon),
                          label: d.label,
                        ),
                      )
                      .toList(),
                ),
              );
        if (connectionNotice == null) return shell;

        return Stack(
          fit: StackFit.expand,
          children: [
            shell,
            Positioned(
              left: 12,
              right: 12,
              bottom: constraints.maxWidth >= 800 ? 12 : 72,
              child: IgnorePointer(
                child: SafeArea(
                  top: false,
                  child: Align(
                    alignment: Alignment.bottomLeft,
                    child: _ConnectionStatusBanner(notice: connectionNotice),
                  ),
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}

class _ConnectionStatusBanner extends StatelessWidget {
  const _ConnectionStatusBanner({required this.notice});

  final ConnectionNotice notice;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final isOffline = notice == ConnectionNotice.networkUnavailable;
    final message = isOffline
        ? l10n.networkUnavailable
        : l10n.serverConnectionFailed;
    return Semantics(
      liveRegion: true,
      child: Container(
        constraints: const BoxConstraints(maxWidth: 560),
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 9),
        decoration: BoxDecoration(
          color: AppColors.cardBg,
          border: Border.all(color: AppColors.warning),
          borderRadius: BorderRadius.circular(4),
          boxShadow: const [
            BoxShadow(
              color: Color(0x66000000),
              blurRadius: 8,
              offset: Offset(0, 2),
            ),
          ],
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(
              isOffline ? Icons.wifi_off : Icons.cloud_off_outlined,
              color: AppColors.warning,
              size: 18,
            ),
            const SizedBox(width: 8),
            Flexible(
              child: Text(
                message,
                style: const TextStyle(
                  color: AppColors.textPrimary,
                  fontSize: 12,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _DesktopShell extends ConsumerWidget {
  const _DesktopShell({required this.location, required this.child});

  final String location;
  final Widget child;

  bool _isSelected(String route) => location == route;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l10n = AppLocalizations.of(context);
    final notificationInbox = ref.watch(notificationInboxProvider);
    final username = ref.watch(activeUsernameProvider);
    ref.watch(currentAccountSummaryUpdatesProvider);
    final accountSummary = ref.watch(currentAccountSummaryProvider);
    final marketWindow = ref.watch(currentOrderValidityWindowProvider);
    ref.watch(currentAccountBoundProvider);
    return Scaffold(
      backgroundColor: AppColors.primaryBg,
      body: Column(
        children: [
          _DesktopWindowHeader(
            unreadNotificationCount:
                notificationInbox.asData?.value.unreadCount ?? 0,
            username: username,
            accountSummary: accountSummary,
            marketWindow: marketWindow,
            onNotifications: () => showNotificationDialog(context),
            onRefresh: () {
              ref
                ..invalidate(currentAccountBoundProvider)
                ..invalidate(currentAccountSummaryProvider)
                ..invalidate(currentOrderValidityWindowProvider)
                ..invalidate(watchlistProvider);
            },
          ),
          Expanded(
            child: Row(
              children: [
                Container(
                  width: 64,
                  margin: const EdgeInsets.all(1),
                  padding: const EdgeInsets.symmetric(vertical: 16),
                  decoration: BoxDecoration(
                    color: AppColors.cardBg,
                    borderRadius: BorderRadius.circular(5),
                    border: Border.all(color: AppColors.border),
                    boxShadow: [
                      BoxShadow(
                        color: Colors.black.withAlpha(60),
                        blurRadius: 10,
                        offset: const Offset(0, 4),
                      ),
                    ],
                  ),
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      Column(
                        children: [
                          _DesktopNavButton(
                            icon: Icons.home,
                            label: l10n.navHome,
                            active: _isSelected('/home/dashboard'),
                            onTap: () =>
                                GoRouter.of(context).go('/home/dashboard'),
                          ),
                          const SizedBox(height: 12),
                          _DesktopNavButton(
                            icon: Icons.bolt_outlined,
                            label: '快速交易',
                            active: _isSelected('/home/quick-trade'),
                            onTap: () =>
                                GoRouter.of(context).go('/home/quick-trade'),
                          ),
                          const SizedBox(height: 12),
                          _DesktopNavButton(
                            icon: Icons.query_stats_outlined,
                            label: l10n.navPerformance,
                            active: false,
                            onTap: () => showPerformanceDialog(context),
                          ),
                        ],
                      ),
                      Column(
                        children: [
                          IconButton(
                            tooltip: l10n.settingsTitle,
                            onPressed: () => showSettingsDialog(
                              context,
                              onLogout: () async {
                                Navigator.of(
                                  context,
                                  rootNavigator: true,
                                ).pop();
                                await logoutAndNavigate(context, ref);
                              },
                            ),
                            constraints: const BoxConstraints.tightFor(
                              width: 44,
                              height: 44,
                            ),
                            padding: EdgeInsets.zero,
                            icon: const Icon(
                              Icons.settings,
                              color: AppColors.textSecondary,
                              size: 22,
                            ),
                          ),
                          const SizedBox(height: 8),
                          InkWell(
                            onTap: () async {
                              await logoutAndNavigate(context, ref);
                            },
                            borderRadius: BorderRadius.circular(5),
                            child: Container(
                              width: 44,
                              height: 44,
                              decoration: BoxDecoration(
                                color: AppColors.secondaryBg,
                                borderRadius: BorderRadius.circular(5),
                              ),
                              child: const Icon(
                                Icons.logout,
                                color: AppColors.textSecondary,
                                size: 22,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
                Expanded(
                  child: Padding(
                    padding: const EdgeInsets.all(1),
                    child: child,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _DesktopWindowHeader extends StatelessWidget {
  const _DesktopWindowHeader({
    required this.unreadNotificationCount,
    required this.username,
    required this.accountSummary,
    required this.marketWindow,
    required this.onNotifications,
    required this.onRefresh,
  });

  final int unreadNotificationCount;
  final String? username;
  final AsyncValue<CurrentAccountSummary> accountSummary;
  final AsyncValue<OrderValidityWindow> marketWindow;
  final VoidCallback onNotifications;
  final VoidCallback onRefresh;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
    final numberFormat = NumberFormat(
      '#,##0.00',
      Localizations.localeOf(context).toString(),
    );
    String? accountValue(double? value) =>
        value == null ? null : numberFormat.format(value);

    final marketStatus = marketWindow.when(
      data: (window) => switch (window) {
        OrderValidityWindow.day => (
          value: l10n.desktopMarketUnknown,
          color: AppColors.textSecondary,
        ),
        OrderValidityWindow.regular => (
          value: l10n.desktopMarketOpen,
          color: AppColors.gain,
        ),
        OrderValidityWindow.preMarket => (
          value: l10n.desktopMarketPreMarket,
          color: AppColors.warning,
        ),
        OrderValidityWindow.postMarket => (
          value: l10n.desktopMarketAfterHours,
          color: AppColors.warning,
        ),
        OrderValidityWindow.overnight => (
          value: l10n.desktopMarketOvernight,
          color: AppColors.warning,
        ),
        OrderValidityWindow.unavailable => (
          value: l10n.desktopMarketClosed,
          color: AppColors.textSecondary,
        ),
      },
      loading: () => (value: null, color: AppColors.textSecondary),
      error: (error, _) => (value: null, color: AppColors.textSecondary),
    );
    final accountSummaryTooltip = accountSummary.when(
      data: (summary) {
        final sourceLabel = switch (summary.sourceEnvironment) {
          'MOCK' => '模拟数据（非真实券商余额）',
          'SANDBOX' => '券商沙盒账户数据',
          'LIVE' => '券商生产账户数据',
          _ => null,
        };
        final updateLabel = summary.lastUpdatedAt == null
            ? null
            : '最近同步 ${DateFormat('HH:mm:ss').format(summary.lastUpdatedAt!)}';
        final lines = [
          if (summary.isStale && summary.lastUpdatedAt != null)
            '数据延迟，显示最近一次成功同步',
          if (updateLabel != null) updateLabel,
          if (sourceLabel != null) sourceLabel,
        ];
        return lines.isEmpty ? null : lines.join('\n');
      },
      loading: () => null,
      error: (error, _) => null,
    );
    return Material(
      color: AppColors.cardBg,
      child: Container(
        width: double.infinity,
        height: 48,
        padding: const EdgeInsets.only(left: 14, right: 0),
        decoration: BoxDecoration(
          color: AppColors.cardBg,
          borderRadius: BorderRadius.circular(5),
          border: Border.all(color: AppColors.border, width: 1),
        ),
        child: Row(
          children: [
            Listener(
              onPointerDown: (_) => windowManager.startDragging(),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  SizedBox(
                    width: 24,
                    height: 24,
                    child: Image.asset(
                      'assets/icons/ft_icon.png',
                      fit: BoxFit.contain,
                    ),
                  ),
                  const SizedBox(width: 8),
                  Text(
                    l10n.appName,
                    style: const TextStyle(
                      color: AppColors.textPrimary,
                      fontWeight: FontWeight.bold,
                      fontSize: 18,
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 15),
            Expanded(
              child: Listener(
                key: const Key('desktop-window-drag-area'),
                behavior: HitTestBehavior.opaque,
                onPointerDown: (_) => windowManager.startDragging(),
                child: const SizedBox.expand(),
              ),
            ),
            Listener(
              onPointerDown: (_) => windowManager.startDragging(),
              child: Container(
                key: const ValueKey('desktop-header-status'),
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2),
                decoration: BoxDecoration(
                  color: AppColors.secondaryBg.withValues(alpha: 0.55),
                  borderRadius: BorderRadius.circular(4),
                  border: Border.all(color: AppColors.border),
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    _HeaderStatus(
                      cardKey: const ValueKey('desktop-header-market'),
                      label: l10n.desktopMarket,
                      labelColor: AppColors.market,
                      value: marketStatus.value,
                      valueColor: marketStatus.color,
                      cardColor: AppColors.market,
                    ),
                    const SizedBox(width: 4),
                    _HeaderStatus(
                      cardKey: const ValueKey('desktop-header-buying-power'),
                      label: l10n.desktopBuyingPower,
                      labelColor: AppColors.accent,
                      cardColor: AppColors.accent,
                      value: accountSummary.when(
                        data: (summary) => accountValue(summary.buyingPower),
                        loading: () => null,
                        error: (error, _) => null,
                      ),
                      valueColor: AppColors.accent,
                      tooltip: accountSummaryTooltip,
                    ),
                    const SizedBox(width: 4),
                    _HeaderStatus(
                      cardKey: const ValueKey('desktop-header-cash'),
                      label: l10n.desktopCash,
                      labelColor: AppColors.gain,
                      cardColor: AppColors.gain,
                      value: accountSummary.when(
                        data: (summary) => accountValue(summary.cashBalance),
                        loading: () => null,
                        error: (error, _) => null,
                      ),
                      valueColor: AppColors.gain,
                      tooltip: accountSummaryTooltip,
                    ),
                  ],
                ),
              ),
            ),
            Flexible(
              child: Listener(
                behavior: HitTestBehavior.opaque,
                onPointerDown: (_) => windowManager.startDragging(),
                child: const SizedBox(width: 200, height: 48),
              ),
            ),
            IconButton(
              tooltip: l10n.notificationsTitle,
              onPressed: onNotifications,
              constraints: const BoxConstraints.tightFor(
                width: _windowControlButtonExtent,
                height: _windowControlButtonExtent,
              ),
              padding: EdgeInsets.zero,
              icon: Badge(
                backgroundColor: AppColors.notificationBadge,
                isLabelVisible: unreadNotificationCount > 0,
                label: Text(
                  unreadNotificationCount > 99
                      ? '99+'
                      : '$unreadNotificationCount',
                ),
                child: const Icon(
                  Icons.notifications_outlined,
                  color: AppColors.textPrimary,
                ),
              ),
            ),
            const _HeaderStatusDivider(horizontalMargin: 6),
            IconButton(
              tooltip: l10n.homeRefresh,
              onPressed: onRefresh,
              constraints: const BoxConstraints.tightFor(
                width: _windowControlButtonExtent,
                height: _windowControlButtonExtent,
              ),
              padding: EdgeInsets.zero,
              icon: const Icon(Icons.refresh, color: AppColors.textPrimary),
            ),
            const _HeaderStatusDivider(horizontalMargin: 6),
            const SizedBox(width: 8),
            Tooltip(
              message: username?.isNotEmpty == true
                  ? username!
                  : l10n.settingsTitle,
              child: Container(
                key: const ValueKey('desktop-username-badge'),
                height: 34,
                padding: const EdgeInsets.symmetric(horizontal: 9),
                decoration: BoxDecoration(
                  color: AppColors.accent.withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(5),
                  border: Border.all(
                    color: AppColors.accent.withValues(alpha: 0.45),
                  ),
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    const _FlashMascotIcon(
                      key: ValueKey('desktop-user-mascot'),
                    ),
                    if (username?.isNotEmpty == true) ...[
                      const SizedBox(width: 8),
                      ConstrainedBox(
                        constraints: const BoxConstraints(maxWidth: 140),
                        child: Text(
                          username!,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            color: AppColors.textPrimary,
                            fontSize: 13,
                            fontWeight: FontWeight.w500,
                          ),
                        ),
                      ),
                    ],
                  ],
                ),
              ),
            ),
            const SizedBox(width: _windowControlsReservedWidth),
          ],
        ),
      ),
    );
  }
}

class _HeaderStatus extends StatelessWidget {
  const _HeaderStatus({
    this.cardKey,
    required this.label,
    required this.value,
    this.labelColor = AppColors.textSecondary,
    this.valueColor = AppColors.textPrimary,
    this.cardColor = AppColors.secondaryBg,
    this.tooltip,
  });

  final Key? cardKey;
  final String label;
  final String? value;
  final Color labelColor;
  final Color valueColor;
  final Color cardColor;
  final String? tooltip;

  @override
  Widget build(BuildContext context) {
    final status = Container(
      key: cardKey,
      width: 112,
      padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2),
      decoration: BoxDecoration(
        color: cardColor.withValues(alpha: 0.1),
        borderRadius: BorderRadius.circular(4),
        border: Border.all(color: cardColor.withValues(alpha: 0.35)),
      ),
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  label,
                  maxLines: 1,
                  softWrap: false,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    color: labelColor,
                    fontSize: 12,
                    height: 1.1,
                  ),
                ),
              ),
            ],
          ),
          if (value != null) ...[
            const SizedBox(height: 2),
            FittedBox(
              fit: BoxFit.scaleDown,
              alignment: Alignment.centerLeft,
              child: Text(
                value!,
                maxLines: 1,
                softWrap: false,
                style: TextStyle(
                  color: valueColor,
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  height: 1.1,
                ),
              ),
            ),
          ],
        ],
      ),
    );
    return tooltip == null ? status : Tooltip(message: tooltip!, child: status);
  }
}

class _HeaderStatusDivider extends StatelessWidget {
  const _HeaderStatusDivider({this.horizontalMargin = 12});

  final double horizontalMargin;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: 1,
      height: 28,
      margin: EdgeInsets.symmetric(horizontal: horizontalMargin),
      color: AppColors.border,
    );
  }
}

class _FlashMascotIcon extends StatelessWidget {
  const _FlashMascotIcon({super.key});

  @override
  Widget build(BuildContext context) => const SizedBox(
    width: 24,
    height: 24,
    child: CustomPaint(painter: _FlashMascotPainter()),
  );
}

class _FlashMascotPainter extends CustomPainter {
  const _FlashMascotPainter();

  @override
  void paint(Canvas canvas, Size size) {
    canvas.save();
    canvas.scale(size.width / 24, size.height / 24);

    final earPaint = Paint()..color = AppColors.accent;
    canvas.drawRRect(
      RRect.fromRectAndRadius(
        const Rect.fromLTRB(1, 11, 5, 16),
        const Radius.circular(2),
      ),
      earPaint,
    );
    canvas.drawRRect(
      RRect.fromRectAndRadius(
        const Rect.fromLTRB(19, 11, 23, 16),
        const Radius.circular(2),
      ),
      earPaint,
    );

    final head = RRect.fromRectAndRadius(
      const Rect.fromLTRB(3, 5, 21, 22),
      const Radius.circular(6),
    );
    canvas.drawRRect(head, Paint()..color = AppColors.accent);
    canvas.drawRRect(
      head,
      Paint()
        ..color = AppColors.textPrimary.withValues(alpha: 0.35)
        ..style = PaintingStyle.stroke
        ..strokeWidth = 0.7,
    );

    final lightning = Path()
      ..moveTo(11, 1)
      ..lineTo(15, 1)
      ..lineTo(13.4, 5)
      ..lineTo(16, 5)
      ..lineTo(10, 10)
      ..lineTo(11.6, 6.4)
      ..lineTo(9.2, 6.4)
      ..close();
    canvas.drawPath(lightning, Paint()..color = const Color(0xFF8EEBFF));

    final face = RRect.fromRectAndRadius(
      const Rect.fromLTRB(5.5, 9.5, 18.5, 20),
      const Radius.circular(4.5),
    );
    canvas.drawRRect(face, Paint()..color = AppColors.textPrimary);

    final eyePaint = Paint()..color = const Color(0xFF15345B);
    canvas.drawCircle(const Offset(9.5, 13.2), 0.85, eyePaint);
    canvas.drawCircle(const Offset(14.5, 13.2), 0.85, eyePaint);

    final smile = Path()
      ..moveTo(9.5, 16)
      ..quadraticBezierTo(12, 18, 14.5, 16);
    canvas.drawPath(
      smile,
      Paint()
        ..color = const Color(0xFF15345B)
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1
        ..strokeCap = StrokeCap.round,
    );
    canvas.restore();
  }

  @override
  bool shouldRepaint(covariant _FlashMascotPainter oldDelegate) => false;
}

class _HeaderWindowButton extends StatefulWidget {
  const _HeaderWindowButton({
    required this.icon,
    required this.tooltip,
    required this.onPressed,
    this.isDestructive = false,
  });

  final IconData icon;
  final String tooltip;
  final Future<void> Function() onPressed;
  final bool isDestructive;

  @override
  State<_HeaderWindowButton> createState() => _HeaderWindowButtonState();
}

class _HeaderWindowButtonState extends State<_HeaderWindowButton> {
  bool _isHovered = false;

  @override
  Widget build(BuildContext context) {
    final backgroundColor = _isHovered
        ? widget.isDestructive
              ? AppColors.loss
              : AppColors.secondaryBg
        : Colors.transparent;

    return Tooltip(
      message: widget.tooltip,
      child: InkWell(
        onTap: widget.onPressed,
        onHover: (isHovered) {
          if (_isHovered != isHovered) {
            setState(() => _isHovered = isHovered);
          }
        },
        borderRadius: BorderRadius.circular(4),
        hoverColor: Colors.transparent,
        focusColor: AppColors.secondaryBg,
        splashColor: (widget.isDestructive ? AppColors.loss : AppColors.accent)
            .withValues(alpha: 0.15),
        child: AnimatedContainer(
          key: ValueKey('window-control-${widget.tooltip}'),
          duration: const Duration(milliseconds: 100),
          width: _windowControlButtonExtent,
          height: _windowControlButtonExtent,
          decoration: BoxDecoration(
            color: backgroundColor,
            borderRadius: BorderRadius.circular(4),
          ),
          alignment: Alignment.center,
          child: Icon(
            widget.icon,
            size: 18,
            color: _isHovered && widget.isDestructive
                ? AppColors.textPrimary
                : AppColors.textSecondary,
          ),
        ),
      ),
    );
  }
}

class _DesktopNavButton extends StatelessWidget {
  const _DesktopNavButton({
    required this.icon,
    required this.label,
    required this.onTap,
    required this.active,
  });

  final IconData icon;
  final String label;
  final VoidCallback onTap;
  final bool active;

  @override
  Widget build(BuildContext context) {
    return Tooltip(
      message: label,
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(5),
        hoverColor: AppColors.accent.withAlpha(20),
        child: Container(
          width: 44,
          height: 44,
          decoration: BoxDecoration(
            color: active ? AppColors.accent.withAlpha(40) : Colors.transparent,
            borderRadius: BorderRadius.circular(5),
          ),
          alignment: Alignment.center,
          child: Icon(
            icon,
            size: 22,
            color: active ? AppColors.accent : AppColors.textSecondary,
          ),
        ),
      ),
    );
  }
}

class _NavDestination {
  const _NavDestination({
    required this.icon,
    required this.activeIcon,
    required this.label,
  });
  final IconData icon;
  final IconData activeIcon;
  final String label;
}
