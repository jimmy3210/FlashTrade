import 'dart:async';
import 'dart:math';

import 'package:connectivity_plus/connectivity_plus.dart';
import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

const _retryDelays = [
  Duration(milliseconds: 1500),
  Duration(seconds: 3),
  Duration(seconds: 6),
  Duration(seconds: 12),
  Duration(seconds: 24),
  Duration(seconds: 30),
];

final networkAvailabilityProvider = StreamProvider<bool>((ref) async* {
  final connectivity = Connectivity();
  yield _hasNetwork(await connectivity.checkConnectivity());
  yield* connectivity.onConnectivityChanged.map(_hasNetwork);
});

enum ConnectionNotice { networkUnavailable, serverUnavailable }

final connectionNoticeProvider = StateProvider<ConnectionNotice?>(
  (ref) => null,
);

final _readRetryAttemptsProvider = StateProvider.family<int, String>(
  (ref, key) => 0,
);

Future<T> readWithConnectionRetry<T>(
  Ref ref, {
  required String key,
  required Future<T> Function() request,
}) async {
  var disposed = false;
  ref.onDispose(() => disposed = true);

  listenForNetworkAvailability(ref);
  final attempts = ref.read(_readRetryAttemptsProvider(key));
  if (attempts > 0 &&
      ref.read(networkAvailabilityProvider).valueOrNull == false) {
    ref.read(connectionNoticeProvider.notifier).state =
        ConnectionNotice.networkUnavailable;
    if (!disposed) {
      ref.read(_readRetryAttemptsProvider(key).notifier).state = 0;
    }
    throw const NetworkUnavailableException();
  }

  try {
    final result = await request();
    if (!disposed) {
      ref.read(_readRetryAttemptsProvider(key).notifier).state = 0;
      ref.read(connectionNoticeProvider.notifier).state = null;
    }
    return result;
  } on DioException catch (exception) {
    if (!disposed &&
        _isConnectionFailure(exception) &&
        ref.read(networkAvailabilityProvider).valueOrNull == false) {
      ref.read(connectionNoticeProvider.notifier).state =
          ConnectionNotice.networkUnavailable;
      ref.read(_readRetryAttemptsProvider(key).notifier).state = 0;
      throw const NetworkUnavailableException();
    }
    if (!disposed && _isConnectionFailure(exception)) {
      ref.read(connectionNoticeProvider.notifier).state =
          ConnectionNotice.serverUnavailable;
    }
    if (!disposed && _isTransientReadError(exception)) {
      final attempts = ref.read(_readRetryAttemptsProvider(key));
      if (attempts >= _retryDelays.length) {
        ref.read(_readRetryAttemptsProvider(key).notifier).state = 0;
        ref.read(connectionNoticeProvider.notifier).state =
            ConnectionNotice.serverUnavailable;
        throw ReadConnectionExhaustedException(exception);
      }
      final delayIndex = min(attempts, _retryDelays.length - 1);
      ref.read(_readRetryAttemptsProvider(key).notifier).state = min(
        attempts + 1,
        _retryDelays.length,
      );
      final timer = Timer(_retryDelays[delayIndex], ref.invalidateSelf);
      ref.onDispose(timer.cancel);
    }
    rethrow;
  }
}

void listenForNetworkAvailability(Ref ref) {
  ref.listen(networkAvailabilityProvider, (previous, next) {
    final previousStatus = previous?.valueOrNull;
    final nextStatus = next.valueOrNull;
    if (nextStatus == false) {
      ref.read(connectionNoticeProvider.notifier).state =
          ConnectionNotice.networkUnavailable;
    } else if (previousStatus == false && nextStatus == true) {
      ref.read(connectionNoticeProvider.notifier).state = null;
    }
    if (previousStatus != null &&
        nextStatus != null &&
        previousStatus != nextStatus) {
      ref.invalidateSelf();
    }
  });
}

bool _isTransientReadError(DioException exception) {
  if (_isConnectionFailure(exception)) {
    return true;
  }

  final statusCode = exception.response?.statusCode;
  return exception.type == DioExceptionType.badResponse &&
      statusCode != null &&
      statusCode >= 500;
}

bool _isConnectionFailure(DioException exception) =>
    exception.type == DioExceptionType.connectionError ||
    exception.type == DioExceptionType.connectionTimeout ||
    exception.type == DioExceptionType.receiveTimeout ||
    exception.type == DioExceptionType.sendTimeout;

bool _hasNetwork(List<ConnectivityResult> results) =>
    results.any((result) => result != ConnectivityResult.none);

String readConnectionFailureMessage(
  Object? error, {
  required String fallback,
  required String noNetwork,
  required String serverUnavailable,
}) => switch (error) {
  NetworkUnavailableException() => noNetwork,
  ReadConnectionExhaustedException() => serverUnavailable,
  _ => fallback,
};

class NetworkUnavailableException implements Exception {
  const NetworkUnavailableException();
}

class ReadConnectionExhaustedException implements Exception {
  const ReadConnectionExhaustedException(this.cause);

  final Object cause;
}
