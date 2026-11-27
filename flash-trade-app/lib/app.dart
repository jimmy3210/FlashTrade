import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:window_manager/window_manager.dart';
import 'core/constants/app_colors.dart';
import 'features/auth/presentation/login_screen.dart';
import 'features/auth/presentation/logout_action.dart';
import 'features/auth/presentation/splash_screen.dart';
import 'features/desktop/desktop_dashboard.dart';
import 'features/trade/presentation/quick_trade_prototype_screen.dart';
import 'features/trade/presentation/quick_trade_screen.dart';
import 'l10n/app_localizations.dart';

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
          builder: (_, _) => const QuickTradeScreen(),
        ),
        if (kDebugMode)
          GoRoute(
            path: '/home/quick-trade-prototype',
            builder: (_, _) => const QuickTradePrototypeScreen(),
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
        borderRadius: BorderRadius.all(Radius.circular(16)),
        side: BorderSide(color: AppColors.border),
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: AppColors.cardBg,
      contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
        borderSide: const BorderSide(color: AppColors.border),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
        borderSide: const BorderSide(color: AppColors.border),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
        borderSide: const BorderSide(color: AppColors.accent),
      ),
      errorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
        borderSide: const BorderSide(color: AppColors.loss),
      ),
      focusedErrorBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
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
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
      ),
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
    dialogTheme: const DialogThemeData(backgroundColor: AppColors.cardBg),
    tabBarTheme: const TabBarThemeData(
      indicatorColor: AppColors.accent,
      labelColor: AppColors.accent,
      unselectedLabelColor: AppColors.textSecondary,
    ),
    snackBarTheme: const SnackBarThemeData(
      backgroundColor: AppColors.cardBg,
      contentTextStyle: TextStyle(color: AppColors.textPrimary),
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
                            const SizedBox(width: 8),
                            _HeaderWindowButton(
                              icon: _isMaximized
                                  ? Icons.filter_none
                                  : Icons.crop_square,
                              tooltip: _isMaximized ? '恢复' : '最大化',
                              onPressed: _toggleMaximize,
                            ),
                            const SizedBox(width: 8),
                            _HeaderWindowButton(
                              icon: Icons.close,
                              tooltip: '关闭',
                              onPressed: windowManager.close,
                              iconColor: AppColors.loss,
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
class MainShell extends StatelessWidget {
  const MainShell({super.key, required this.location, required this.child});

  final String location;
  final Widget child;

  int get _currentIndex {
    if (location == '/home/quick-trade-prototype') return 2;
    if (location.startsWith('/home/quick-trade')) return 1;
    return 0;
  }

  void _onTap(BuildContext context, int index) {
    final routes = [
      '/home/dashboard',
      '/home/quick-trade',
      if (kDebugMode) '/home/quick-trade-prototype',
    ];
    context.go(routes[index]);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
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
      if (kDebugMode)
        const _NavDestination(
          icon: Icons.dashboard_customize_outlined,
          activeIcon: Icons.dashboard_customize,
          label: 'UI 原型',
        ),
    ];

    return LayoutBuilder(
      builder: (context, constraints) {
        if (constraints.maxWidth >= 800) {
          // 所有桌面页面共用同一个窗体头和侧栏。
          return _DesktopShell(location: location, child: child);
        } else {
          // ── モバイルレイアウト (iOS / Android) ──
          return Scaffold(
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
        }
      },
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
    return Scaffold(
      backgroundColor: AppColors.primaryBg,
      body: Column(
        children: [
          const _DesktopWindowHeader(),
          Expanded(
            child: Row(
              children: [
                Container(
                  width: 64,
                  margin: const EdgeInsets.all(5),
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
                          if (kDebugMode) ...[
                            const SizedBox(height: 12),
                            _DesktopNavButton(
                              icon: Icons.dashboard_customize_outlined,
                              label: 'UI 原型',
                              active: _isSelected(
                                '/home/quick-trade-prototype',
                              ),
                              onTap: () => GoRouter.of(
                                context,
                              ).go('/home/quick-trade-prototype'),
                            ),
                          ],
                        ],
                      ),
                      InkWell(
                        onTap: () async {
                          await logoutAndNavigate(context, ref);
                        },
                        borderRadius: BorderRadius.circular(14),
                        child: Container(
                          width: 44,
                          height: 44,
                          decoration: BoxDecoration(
                            color: AppColors.secondaryBg,
                            borderRadius: BorderRadius.circular(14),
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
                ),
                Expanded(
                  child: Padding(
                    padding: const EdgeInsets.fromLTRB(5, 12, 12, 12),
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
  const _DesktopWindowHeader();

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context);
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
            const SizedBox(width: 15),
            SizedBox(
              width: 220,
              height: 34,
              child: TextField(
                style: const TextStyle(
                  color: AppColors.textPrimary,
                  fontSize: 13,
                ),
                decoration: InputDecoration(
                  hintText: l10n.desktopSearchStocksHint,
                  hintStyle: const TextStyle(
                    color: AppColors.textSecondary,
                    fontSize: 13,
                  ),
                  prefixIcon: const Icon(
                    Icons.search,
                    size: 20,
                    color: AppColors.textSecondary,
                  ),
                  border: InputBorder.none,
                  contentPadding: const EdgeInsets.symmetric(
                    vertical: 6,
                    horizontal: 10,
                  ),
                ),
              ),
            ),
            const Spacer(),
            _HeaderStatus(label: l10n.desktopMarket, value: '—'),
            const _HeaderStatusDivider(),
            _HeaderStatus(label: l10n.desktopBuyingPower, value: '—'),
            const _HeaderStatusDivider(),
            _HeaderStatus(label: l10n.desktopCash, value: '—'),
            Flexible(
              child: Listener(
                onPointerDown: (_) => windowManager.startDragging(),
                child: const SizedBox(width: 200, height: 48),
              ),
            ),
            IconButton(
              onPressed: null,
              icon: const Icon(
                Icons.notifications_none,
                color: AppColors.textPrimary,
              ),
            ),
            const _HeaderStatusDivider(),
            IconButton(
              onPressed: null,
              icon: const Icon(Icons.settings, color: AppColors.textPrimary),
            ),
            const _HeaderStatusDivider(),
            const SizedBox(width: 15),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
              decoration: BoxDecoration(
                color: AppColors.secondaryBg,
                borderRadius: BorderRadius.circular(5),
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const CircleAvatar(
                    radius: 14,
                    backgroundColor: AppColors.accent,
                    child: Icon(
                      Icons.person,
                      size: 16,
                      color: AppColors.textPrimary,
                    ),
                  ),
                  const SizedBox(width: 5),
                  Text(
                    l10n.loginUsername,
                    style: const TextStyle(color: AppColors.textPrimary),
                  ),
                ],
              ),
            ),
            const SizedBox(width: 50),
          ],
        ),
      ),
    );
  }
}

class _HeaderStatus extends StatelessWidget {
  const _HeaderStatus({required this.label, required this.value});

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    return Column(
      mainAxisAlignment: MainAxisAlignment.center,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 10),
        ),
        const SizedBox(height: 2),
        Text(
          value,
          style: const TextStyle(
            color: AppColors.textPrimary,
            fontSize: 12,
            fontWeight: FontWeight.w600,
          ),
        ),
      ],
    );
  }
}

class _HeaderStatusDivider extends StatelessWidget {
  const _HeaderStatusDivider();

  @override
  Widget build(BuildContext context) {
    return Container(
      width: 1,
      height: 28,
      margin: const EdgeInsets.symmetric(horizontal: 12),
      color: AppColors.border,
    );
  }
}

class _HeaderWindowButton extends StatelessWidget {
  const _HeaderWindowButton({
    required this.icon,
    required this.tooltip,
    required this.onPressed,
    this.iconColor = AppColors.textSecondary,
  });

  final IconData icon;
  final String tooltip;
  final Future<void> Function() onPressed;
  final Color iconColor;

  @override
  Widget build(BuildContext context) {
    return Tooltip(
      message: tooltip,
      child: InkResponse(
        onTap: onPressed,
        radius: 20,
        borderRadius: BorderRadius.circular(5),
        splashColor: AppColors.accent.withValues(alpha: 0.15),
        child: SizedBox(
          width: 34,
          height: 34,
          child: Icon(icon, size: 18, color: iconColor),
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
        borderRadius: BorderRadius.circular(16),
        hoverColor: AppColors.accent.withAlpha(20),
        child: Container(
          width: 44,
          height: 44,
          decoration: BoxDecoration(
            color: active ? AppColors.accent.withAlpha(40) : Colors.transparent,
            borderRadius: BorderRadius.circular(16),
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
