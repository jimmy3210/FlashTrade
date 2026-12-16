import 'package:flutter_riverpod/flutter_riverpod.dart';

final userSessionGenerationProvider = StateProvider<int>((ref) => 0);

final activeUsernameProvider = StateProvider<String?>((ref) => null);
