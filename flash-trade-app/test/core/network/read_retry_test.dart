import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flash_trade_app/core/network/read_retry.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('retries a failed read after the initial backoff', (
    tester,
  ) async {
    var requestCount = 0;
    final provider = FutureProvider<int>((ref) {
      return readWithConnectionRetry(
        ref,
        key: 'retry-test',
        request: () async {
          requestCount++;
          if (requestCount == 1) {
            throw DioException(
              requestOptions: RequestOptions(path: '/read'),
              type: DioExceptionType.connectionError,
            );
          }
          return 42;
        },
      );
    });
    final container = ProviderContainer(
      overrides: [
        networkAvailabilityProvider.overrideWith(
          (ref) => Stream<bool>.value(true),
        ),
      ],
    );
    addTearDown(container.dispose);
    final subscription = container.listen(provider, (_, _) {});
    addTearDown(subscription.close);

    await expectLater(
      container.read(provider.future),
      throwsA(isA<DioException>()),
    );
    expect(requestCount, 1);
    expect(
      container.read(connectionNoticeProvider),
      ConnectionNotice.serverUnavailable,
    );

    await tester.pump(const Duration(milliseconds: 1499));
    expect(requestCount, 1);
    await tester.pump(const Duration(milliseconds: 1));
    await tester.pump();

    expect(await container.read(provider.future), 42);
    expect(requestCount, 2);
    expect(container.read(connectionNoticeProvider), isNull);
  });

  testWidgets('does not retry unauthorized read failures', (tester) async {
    var requestCount = 0;
    final provider = FutureProvider<int>((ref) {
      return readWithConnectionRetry(
        ref,
        key: 'unauthorized-test',
        request: () async {
          requestCount++;
          final requestOptions = RequestOptions(path: '/read');
          throw DioException(
            requestOptions: requestOptions,
            response: Response(requestOptions: requestOptions, statusCode: 401),
            type: DioExceptionType.badResponse,
          );
        },
      );
    });
    final container = ProviderContainer(
      overrides: [
        networkAvailabilityProvider.overrideWith(
          (ref) => Stream<bool>.value(true),
        ),
      ],
    );
    addTearDown(container.dispose);
    final subscription = container.listen(provider, (_, _) {});
    addTearDown(subscription.close);

    await expectLater(
      container.read(provider.future),
      throwsA(isA<DioException>()),
    );
    await tester.pump(const Duration(seconds: 2));
    expect(requestCount, 1);
  });

  testWidgets('attempts backend reads while network detection is pending', (
    tester,
  ) async {
    final connectivity = StreamController<bool>.broadcast();
    addTearDown(connectivity.close);
    var requestCount = 0;
    final provider = FutureProvider<int>((ref) {
      return readWithConnectionRetry(
        ref,
        key: 'startup-test',
        request: () async {
          requestCount++;
          return 42;
        },
      );
    });
    final container = ProviderContainer(
      overrides: [
        networkAvailabilityProvider.overrideWith((ref) => connectivity.stream),
      ],
    );
    addTearDown(container.dispose);

    expect(await container.read(provider.future), 42);
    expect(requestCount, 1);
    expect(container.read(connectionNoticeProvider), isNull);
  });

  testWidgets('does not let a false offline signal block first backend read', (
    tester,
  ) async {
    var requestCount = 0;
    final provider = FutureProvider<int>((ref) {
      return readWithConnectionRetry(
        ref,
        key: 'false-offline-test',
        request: () async {
          requestCount++;
          return 42;
        },
      );
    });
    final container = ProviderContainer(
      overrides: [
        networkAvailabilityProvider.overrideWith(
          (ref) => Stream<bool>.value(false),
        ),
      ],
    );
    addTearDown(container.dispose);

    expect(await container.read(provider.future), 42);
    expect(requestCount, 1);
  });

  testWidgets('pauses reads offline and retries when connectivity returns', (
    tester,
  ) async {
    final connectivity = StreamController<bool>.broadcast();
    addTearDown(connectivity.close);
    var requestCount = 0;
    final provider = FutureProvider<int>((ref) {
      return readWithConnectionRetry(
        ref,
        key: 'offline-test',
        request: () async {
          requestCount++;
          if (requestCount == 1) {
            throw DioException(
              requestOptions: RequestOptions(path: '/read'),
              type: DioExceptionType.connectionError,
            );
          }
          return 42;
        },
      );
    });
    final container = ProviderContainer(
      overrides: [
        networkAvailabilityProvider.overrideWith((ref) => connectivity.stream),
      ],
    );
    addTearDown(container.dispose);
    final networkSubscription = container.listen(
      networkAvailabilityProvider,
      (_, _) {},
    );
    addTearDown(networkSubscription.close);
    connectivity.add(false);
    await tester.pumpAndSettle();

    final subscription = container.listen(provider, (_, _) {});
    addTearDown(subscription.close);

    await expectLater(
      container.read(provider.future),
      throwsA(isA<NetworkUnavailableException>()),
    );
    expect(requestCount, 1);

    connectivity.add(true);
    await tester.pumpAndSettle();

    expect(await container.read(provider.future), 42);
    expect(requestCount, 2);
  });

  testWidgets('stops automatic retries after the final backoff', (
    tester,
  ) async {
    var requestCount = 0;
    final provider = FutureProvider<int>((ref) {
      return readWithConnectionRetry(
        ref,
        key: 'exhaustion-test',
        request: () async {
          requestCount++;
          throw DioException(
            requestOptions: RequestOptions(path: '/read'),
            type: DioExceptionType.connectionError,
          );
        },
      );
    });
    final container = ProviderContainer(
      overrides: [
        networkAvailabilityProvider.overrideWith(
          (ref) => Stream<bool>.value(true),
        ),
      ],
    );
    addTearDown(container.dispose);
    final subscription = container.listen(provider, (_, _) {});
    addTearDown(subscription.close);

    await expectLater(
      container.read(provider.future),
      throwsA(isA<DioException>()),
    );
    const delays = [
      Duration(milliseconds: 1500),
      Duration(seconds: 3),
      Duration(seconds: 6),
      Duration(seconds: 12),
      Duration(seconds: 24),
      Duration(seconds: 30),
    ];
    for (final delay in delays) {
      await tester.pump(delay);
      await tester.pump();
    }

    await expectLater(
      container.read(provider.future),
      throwsA(isA<ReadConnectionExhaustedException>()),
    );
    expect(requestCount, 7);
    expect(
      container.read(connectionNoticeProvider),
      ConnectionNotice.serverUnavailable,
    );
  });
}
