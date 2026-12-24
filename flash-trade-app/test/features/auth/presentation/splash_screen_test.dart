import 'package:flash_trade_app/features/auth/domain/auth_state.dart';
import 'package:flash_trade_app/features/auth/presentation/splash_screen.dart';
import 'package:flash_trade_app/features/auth/providers/auth_provider.dart';
import 'package:flash_trade_app/features/auth/providers/user_session_provider.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('splash restores the active username before opening the app', (
    tester,
  ) async {
    const storageChannel = MethodChannel(
      'plugins.it_nomads.com/flutter_secure_storage',
    );
    final storedValues = <String, String>{
      'flash_trade_access_token': 'existing-access-token',
      'flash_trade_active_username': 'existing-trader',
    };
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      storageChannel,
      (call) async {
        final arguments = call.arguments as Map<dynamic, dynamic>;
        final key = arguments['key'] as String;
        switch (call.method) {
          case 'read':
            return storedValues[key];
          case 'write':
            storedValues[key] = arguments['value'] as String;
            return null;
          case 'delete':
            storedValues.remove(key);
            return null;
          default:
            throw UnsupportedError('Unexpected storage call: ${call.method}');
        }
      },
    );
    addTearDown(
      () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        storageChannel,
        null,
      ),
    );

    final container = ProviderContainer();
    addTearDown(container.dispose);
    final router = GoRouter(
      initialLocation: '/splash',
      routes: [
        GoRoute(path: '/splash', builder: (_, _) => const SplashScreen()),
        GoRoute(
          path: '/home/quick-trade',
          builder: (_, _) => Consumer(
            builder: (_, ref, _) =>
                Text(ref.watch(activeUsernameProvider) ?? 'missing-username'),
          ),
        ),
        GoRoute(path: '/login', builder: (_, _) => const Text('login')),
      ],
    );
    addTearDown(router.dispose);

    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: MaterialApp.router(routerConfig: router),
      ),
    );
    await tester.pump(const Duration(milliseconds: 1500));
    await tester.pumpAndSettle();

    expect(find.text('existing-trader'), findsOneWidget);
    expect(container.read(authProvider).value, isA<AuthAuthenticated>());
  });
}
