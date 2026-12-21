import 'package:flutter/material.dart';

import '../constants/app_colors.dart';

final appButtonInteractionOverlay = WidgetStateProperty.resolveWith<Color?>((
  states,
) {
  if (states.contains(WidgetState.disabled)) return null;
  if (states.contains(WidgetState.pressed)) {
    return Colors.white.withValues(alpha: 0.2);
  }
  if (states.contains(WidgetState.hovered)) {
    return AppColors.accent.withValues(alpha: 0.16);
  }
  if (states.contains(WidgetState.focused)) {
    return AppColors.accent.withValues(alpha: 0.24);
  }
  return null;
});
