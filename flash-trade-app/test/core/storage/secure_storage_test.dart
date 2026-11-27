import 'package:flash_trade_app/core/storage/secure_storage.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const storageChannel = MethodChannel(
    'plugins.it_nomads.com/flutter_secure_storage',
  );

  test('token writes and clears are serialized', () async {
    final storedValues = <String, String>{};
    var activeMutations = 0;
    var maxConcurrentMutations = 0;

    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(storageChannel, (call) async {
          final arguments = call.arguments as Map<dynamic, dynamic>;
          final key = arguments['key'] as String;
          if (call.method == 'write' || call.method == 'delete') {
            activeMutations++;
            if (activeMutations > maxConcurrentMutations) {
              maxConcurrentMutations = activeMutations;
            }
            await Future<void>.delayed(Duration.zero);
            if (call.method == 'write') {
              storedValues[key] = arguments['value'] as String;
            } else {
              storedValues.remove(key);
            }
            activeMutations--;
          }
          return null;
        });
    addTearDown(
      () => TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(storageChannel, null),
    );

    await SecureStorageService.saveTokens(
      accessToken: 'access',
      refreshToken: 'refresh',
    );
    expect(storedValues, {
      'flash_trade_access_token': 'access',
      'flash_trade_refresh_token': 'refresh',
    });
    expect(maxConcurrentMutations, 1);

    await SecureStorageService.clearTokens();
    expect(storedValues, isEmpty);
    expect(maxConcurrentMutations, 1);
  });
}
