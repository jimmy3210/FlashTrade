import 'dart:math' as math;

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/constants/app_colors.dart';
import '../../../core/network/api_interceptor.dart';
import '../../../l10n/app_localizations.dart';
import '../../auth/data/auth_repository.dart';
import '../../auth/providers/auth_provider.dart';

Future<void> showSettingsDialog(
  BuildContext context, {
  required Future<void> Function() onLogout,
}) {
  return showDialog<void>(
    context: context,
    builder: (_) => SettingsDialog(onLogout: onLogout),
  );
}

class SettingsDialog extends ConsumerStatefulWidget {
  const SettingsDialog({super.key, required this.onLogout});

  final Future<void> Function() onLogout;

  @override
  ConsumerState<SettingsDialog> createState() => _SettingsDialogState();
}

enum _SettingsSection { profile, security }

class _SettingsDialogState extends ConsumerState<SettingsDialog> {
  final _formKey = GlobalKey<FormState>();
  final _profileFormKey = GlobalKey<FormState>();
  final _currentPasswordController = TextEditingController();
  final _newPasswordController = TextEditingController();
  final _confirmPasswordController = TextEditingController();
  final _displayNameController = TextEditingController();
  var _selectedSection = _SettingsSection.profile;
  bool _isSubmitting = false;
  bool _isSavingProfile = false;
  bool _displayNameEdited = false;
  bool _obscureCurrentPassword = true;
  bool _obscureNewPassword = true;
  bool _obscureConfirmPassword = true;
  String? _errorMessage;
  String? _profileErrorMessage;

  @override
  void dispose() {
    _currentPasswordController.dispose();
    _newPasswordController.dispose();
    _confirmPasswordController.dispose();
    _displayNameController.dispose();
    super.dispose();
  }

  Future<void> _saveDisplayName() async {
    if (!_profileFormKey.currentState!.validate()) return;
    setState(() {
      _isSavingProfile = true;
      _profileErrorMessage = null;
    });
    try {
      await ref
          .read(authProvider.notifier)
          .changeDisplayName(_displayNameController.text.trim());
      if (!mounted) return;
      _displayNameEdited = false;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            AppLocalizations.of(context).settingsDisplayNameSuccess,
          ),
        ),
      );
    } on DioException {
      if (!mounted) return;
      setState(() {
        _profileErrorMessage = AppLocalizations.of(
          context,
        ).settingsDisplayNameFailed;
      });
    } on Exception {
      if (!mounted) return;
      setState(() {
        _profileErrorMessage = AppLocalizations.of(
          context,
        ).settingsDisplayNameFailed;
      });
    } finally {
      if (mounted) setState(() => _isSavingProfile = false);
    }
  }

  Future<void> _changePassword() async {
    if (!_formKey.currentState!.validate()) return;
    setState(() {
      _isSubmitting = true;
      _errorMessage = null;
    });

    try {
      await ref
          .read(authProvider.notifier)
          .changePassword(
            currentPassword: _currentPasswordController.text,
            newPassword: _newPasswordController.text,
          );
      if (!mounted) return;
      _currentPasswordController.clear();
      _newPasswordController.clear();
      _confirmPasswordController.clear();
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            AppLocalizations.of(context).settingsPasswordChangeSuccess,
          ),
        ),
      );
    } on DioException catch (error) {
      if (!mounted) return;
      setState(() => _errorMessage = _errorMessageFor(error));
    } on StateError {
      if (!mounted) return;
      setState(() {
        _errorMessage = AppLocalizations.of(
          context,
        ).settingsPasswordChangeFailed;
      });
    } on Exception {
      if (!mounted) return;
      setState(() {
        _errorMessage = AppLocalizations.of(
          context,
        ).settingsPasswordChangeFailed;
      });
    } finally {
      if (mounted) setState(() => _isSubmitting = false);
    }
  }

  String _errorMessageFor(DioException error) {
    final l10n = AppLocalizations.of(context);
    final apiError = error.error;
    if (apiError is ApiError) {
      return switch (apiError.code) {
        'CURRENT_PASSWORD_INVALID' => l10n.settingsCurrentPasswordIncorrect,
        'PASSWORD_UNCHANGED' => l10n.settingsPasswordUnchanged,
        'PASSWORD_CONTAINS_IDENTITY' => l10n.settingsPasswordContainsIdentity,
        _ => l10n.settingsPasswordChangeFailed,
      };
    }
    if (error.response == null &&
        (error.type == DioExceptionType.connectionError ||
            error.type == DioExceptionType.connectionTimeout ||
            error.type == DioExceptionType.receiveTimeout ||
            error.type == DioExceptionType.sendTimeout)) {
      return l10n.settingsPasswordChangeUnconfirmed;
    }
    return l10n.settingsPasswordChangeFailed;
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final fieldBorder = OutlineInputBorder(
      borderRadius: BorderRadius.circular(5),
      borderSide: const BorderSide(color: AppColors.border),
    );
    final settingsTheme = theme.copyWith(
      cardTheme: theme.cardTheme.copyWith(
        shape: const RoundedRectangleBorder(
          borderRadius: BorderRadius.all(Radius.circular(5)),
          side: BorderSide(color: AppColors.border),
        ),
      ),
      inputDecorationTheme: theme.inputDecorationTheme.copyWith(
        contentPadding: const EdgeInsets.symmetric(
          horizontal: 12,
          vertical: 10,
        ),
        border: fieldBorder,
        enabledBorder: fieldBorder,
        focusedBorder: fieldBorder.copyWith(
          borderSide: const BorderSide(color: AppColors.accent),
        ),
        errorBorder: fieldBorder.copyWith(
          borderSide: const BorderSide(color: AppColors.loss),
        ),
        focusedErrorBorder: fieldBorder.copyWith(
          borderSide: const BorderSide(color: AppColors.loss),
        ),
      ),
    );
    ref.listen(currentProfileProvider, (previous, next) {
      final profile = next.asData?.value;
      if (profile != null && !_displayNameEdited) {
        _displayNameController.text = profile.username;
      }
    });

    final l10n = AppLocalizations.of(context);
    final screenSize = MediaQuery.of(context).size;
    final width = math.min(720.0, math.max(320.0, screenSize.width - 48));
    final height = math.min(560.0, math.max(420.0, screenSize.height - 80));
    final isCompact = screenSize.width < 700;

    return Theme(
      data: settingsTheme,
      child: Dialog(
        insetPadding: const EdgeInsets.all(16),
        backgroundColor: AppColors.primaryBg,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(5),
          side: const BorderSide(color: AppColors.border),
        ),
        child: SizedBox(
          width: width,
          height: height,
          child: Column(
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(18, 8, 8, 8),
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.center,
                  children: [
                    Expanded(
                      child: Text(
                        l10n.settingsTitle,
                        style: Theme.of(context).textTheme.titleMedium
                            ?.copyWith(
                              fontSize: 15,
                              fontWeight: FontWeight.w600,
                            ),
                      ),
                    ),
                    IconButton(
                      tooltip: l10n.settingsClose,
                      onPressed: () => Navigator.of(context).pop(),
                      icon: const Icon(Icons.close),
                    ),
                  ],
                ),
              ),
              const Divider(height: 1, color: AppColors.border),
              Expanded(
                child: isCompact
                    ? Column(
                        children: [
                          _buildCompactNavigation(l10n),
                          const Divider(height: 1, color: AppColors.border),
                          Expanded(child: _buildPanel(l10n)),
                        ],
                      )
                    : Row(
                        children: [
                          SizedBox(width: 210, child: _buildSidebar(l10n)),
                          const VerticalDivider(
                            width: 1,
                            color: AppColors.border,
                          ),
                          Expanded(child: _buildPanel(l10n)),
                        ],
                      ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _buildSidebar(AppLocalizations l10n) {
    return Container(
      color: AppColors.cardBg,
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _SettingsNavigationItem(
            icon: Icons.person_outline,
            label: l10n.settingsDisplayNameTitle,
            selected: _selectedSection == _SettingsSection.profile,
            onTap: () =>
                setState(() => _selectedSection = _SettingsSection.profile),
          ),
          const SizedBox(height: 4),
          _SettingsNavigationItem(
            icon: Icons.lock_outline,
            label: l10n.settingsChangePasswordTitle,
            selected: _selectedSection == _SettingsSection.security,
            onTap: () =>
                setState(() => _selectedSection = _SettingsSection.security),
          ),
        ],
      ),
    );
  }

  Widget _buildCompactNavigation(AppLocalizations l10n) {
    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 8),
      child: Row(
        children: [
          _SettingsNavigationItem(
            icon: Icons.person_outline,
            label: l10n.settingsDisplayNameTitle,
            selected: _selectedSection == _SettingsSection.profile,
            onTap: () =>
                setState(() => _selectedSection = _SettingsSection.profile),
          ),
          const SizedBox(width: 6),
          _SettingsNavigationItem(
            icon: Icons.lock_outline,
            label: l10n.settingsChangePasswordTitle,
            selected: _selectedSection == _SettingsSection.security,
            onTap: () =>
                setState(() => _selectedSection = _SettingsSection.security),
          ),
        ],
      ),
    );
  }

  Widget _buildPanel(AppLocalizations l10n) {
    final child = switch (_selectedSection) {
      _SettingsSection.profile => _buildProfileForm(l10n),
      _SettingsSection.security => _buildPasswordForm(l10n),
    };

    return Center(
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 620),
        child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(24, 8, 24, 24),
          child: child,
        ),
      ),
    );
  }

  Widget _buildProfileForm(AppLocalizations l10n) {
    return ref
        .watch(currentProfileProvider)
        .when(
          loading: () => _profileLoading(l10n),
          error: (_, _) => _profileLoadError(l10n),
          data: (profile) => _profileForm(l10n, profile),
        );
  }

  Widget _profileLoading(AppLocalizations l10n) {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          const CircularProgressIndicator(strokeWidth: 2),
          const SizedBox(height: 12),
          Text(
            l10n.settingsProfileLoading,
            style: const TextStyle(color: AppColors.textSecondary),
          ),
        ],
      ),
    );
  }

  Widget _profileLoadError(AppLocalizations l10n) {
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(
            l10n.settingsProfileLoadFailed,
            textAlign: TextAlign.center,
            style: const TextStyle(color: AppColors.textSecondary),
          ),
          const SizedBox(height: 12),
          OutlinedButton(
            onPressed: () => ref.invalidate(currentProfileProvider),
            style: OutlinedButton.styleFrom(
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(4),
              ),
            ),
            child: Text(l10n.settingsProfileRetry),
          ),
        ],
      ),
    );
  }

  Widget _profileForm(AppLocalizations l10n, TraderProfile profile) {
    return Form(
      key: _profileFormKey,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.settingsDisplayNameTitle,
            style: Theme.of(context).textTheme.titleMedium?.copyWith(
              fontSize: 15,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 5),
          Text(
            l10n.settingsProfileSubtitle,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 12,
            ),
          ),
          const SizedBox(height: 18),
          Text(
            l10n.settingsBasicProfile,
            style: Theme.of(context).textTheme.titleSmall?.copyWith(
              color: AppColors.textPrimary,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 8),
          _basicProfileCard(l10n),
          if (_profileErrorMessage != null) ...[
            const SizedBox(height: 8),
            Text(
              _profileErrorMessage!,
              style: const TextStyle(color: AppColors.loss),
            ),
          ],
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 18),
            child: Divider(height: 1, color: AppColors.border),
          ),
          Text(
            l10n.settingsSessionTitle,
            style: Theme.of(context).textTheme.titleSmall?.copyWith(
              color: AppColors.textPrimary,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 4),
          Text(
            l10n.settingsSessionDescription,
            style: const TextStyle(
              color: AppColors.textSecondary,
              fontSize: 11,
            ),
          ),
          const SizedBox(height: 10),
          _sessionCard(l10n),
        ],
      ),
    );
  }

  Widget _basicProfileCard(AppLocalizations l10n) {
    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: AppColors.inputBackground,
        border: Border.all(color: AppColors.border),
        borderRadius: BorderRadius.circular(5),
      ),
      child: Row(
        children: [
          Container(
            width: 42,
            height: 42,
            decoration: BoxDecoration(
              color: AppColors.accent.withValues(alpha: 0.18),
              shape: BoxShape.circle,
            ),
            child: const Icon(
              Icons.person_outline,
              color: AppColors.accent,
              size: 23,
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: TextFormField(
              controller: _displayNameController,
              maxLength: 50,
              enabled: !_isSavingProfile,
              decoration: const InputDecoration(
                prefixIcon: Icon(Icons.person_outline),
                counterText: '',
              ),
              validator: (value) {
                if (value == null || value.trim().isEmpty) {
                  return l10n.settingsDisplayNameRequired;
                }
                if (value.trim().length > 50) {
                  return l10n.settingsDisplayNameTooLong;
                }
                return null;
              },
              onChanged: (_) => _displayNameEdited = true,
            ),
          ),
          const SizedBox(width: 12),
          FilledButton(
            onPressed: _isSavingProfile ? null : _saveDisplayName,
            style: FilledButton.styleFrom(
              minimumSize: const Size(96, 36),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(4),
              ),
            ),
            child: _isSavingProfile
                ? const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : Text(l10n.settingsSaveDisplayName),
          ),
        ],
      ),
    );
  }

  Widget _sessionCard(AppLocalizations l10n) {
    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: AppColors.inputBackground,
        border: Border.all(color: AppColors.border),
        borderRadius: BorderRadius.circular(5),
      ),
      child: Row(
        children: [
          const Icon(
            Icons.security_outlined,
            color: AppColors.textSecondary,
            size: 20,
          ),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.settingsCurrentSession,
                  style: const TextStyle(
                    color: AppColors.textPrimary,
                    fontSize: 11,
                    fontWeight: FontWeight.w600,
                  ),
                ),
                const SizedBox(height: 3),
                Text(
                  l10n.settingsSessionActive,
                  style: const TextStyle(
                    color: AppColors.textSecondary,
                    fontSize: 10,
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(width: 8),
          OutlinedButton(
            onPressed: widget.onLogout,
            style: OutlinedButton.styleFrom(
              foregroundColor: AppColors.loss,
              side: const BorderSide(color: AppColors.loss),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(4),
              ),
            ),
            child: Text(l10n.settingsLogoutCurrentSession),
          ),
        ],
      ),
    );
  }

  Widget _buildPasswordForm(AppLocalizations l10n) {
    return ref
        .watch(currentProfileProvider)
        .when(
          loading: () => _profileLoading(l10n),
          error: (_, _) => _profileLoadError(l10n),
          data: (profile) => _passwordForm(l10n, profile),
        );
  }

  Widget _passwordForm(AppLocalizations l10n, TraderProfile profile) {
    return Form(
      key: _formKey,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.settingsChangePasswordTitle,
            style: Theme.of(context).textTheme.titleMedium?.copyWith(
              fontSize: 15,
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 8),
          Text(
            l10n.settingsPasswordLengthHint,
            style: Theme.of(
              context,
            ).textTheme.bodyMedium?.copyWith(color: AppColors.textSecondary),
          ),
          const SizedBox(height: 16),
          _passwordField(
            controller: _currentPasswordController,
            label: l10n.settingsCurrentPassword,
            hint: '请输入当前密码',
            l10n: l10n,
            obscure: _obscureCurrentPassword,
            onVisibilityChanged: () => setState(
              () => _obscureCurrentPassword = !_obscureCurrentPassword,
            ),
            validator: (value) => value == null || value.isEmpty
                ? l10n.settingsCurrentPasswordRequired
                : null,
          ),
          const SizedBox(height: 12),
          _passwordField(
            controller: _newPasswordController,
            label: l10n.settingsNewPassword,
            hint: '请输入新密码（至少 12 个字符）',
            l10n: l10n,
            obscure: _obscureNewPassword,
            onVisibilityChanged: () =>
                setState(() => _obscureNewPassword = !_obscureNewPassword),
            validator: (value) {
              if (value == null || value.isEmpty) {
                return l10n.settingsNewPasswordRequired;
              }
              if (value.length < 12 || value.length > 100) {
                return l10n.settingsPasswordLengthHint;
              }
              if (!RegExp(r'[a-z]').hasMatch(value) ||
                  !RegExp(r'[A-Z]').hasMatch(value) ||
                  !RegExp(r'[0-9]').hasMatch(value) ||
                  !RegExp(r'[^A-Za-z0-9\s]').hasMatch(value)) {
                return '密码须包含小写字母、至少一个大写字母、数字和特殊字符';
              }
              final normalizedPassword = value.toLowerCase();
              if ([profile.username, profile.userId].any((identity) {
                final trimmedIdentity = identity.trim();
                if (trimmedIdentity.isEmpty) return false;
                final normalizedIdentity = trimmedIdentity.toLowerCase();
                return normalizedPassword == normalizedIdentity ||
                    (trimmedIdentity.length >= 4 &&
                        normalizedPassword.contains(normalizedIdentity));
              })) {
                return l10n.settingsPasswordContainsIdentity;
              }
              if (value == _currentPasswordController.text) {
                return l10n.settingsPasswordUnchanged;
              }
              return null;
            },
          ),
          const SizedBox(height: 12),
          _passwordField(
            controller: _confirmPasswordController,
            label: l10n.settingsConfirmPassword,
            hint: '请再次输入新密码',
            l10n: l10n,
            obscure: _obscureConfirmPassword,
            onVisibilityChanged: () => setState(
              () => _obscureConfirmPassword = !_obscureConfirmPassword,
            ),
            validator: (value) {
              if (value == null || value.isEmpty) {
                return l10n.settingsConfirmPasswordRequired;
              }
              if (value != _newPasswordController.text) {
                return l10n.settingsPasswordsDoNotMatch;
              }
              return null;
            },
          ),
          if (_errorMessage != null) ...[
            const SizedBox(height: 8),
            Text(_errorMessage!, style: const TextStyle(color: AppColors.loss)),
          ],
          const SizedBox(height: 12),
          FilledButton(
            onPressed: _isSubmitting ? null : _changePassword,
            style: FilledButton.styleFrom(
              minimumSize: const Size.fromHeight(38),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(4),
              ),
            ),
            child: _isSubmitting
                ? const SizedBox(
                    width: 20,
                    height: 20,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : Text(l10n.settingsSavePassword),
          ),
          const SizedBox(height: 14),
          Container(
            padding: const EdgeInsets.all(10),
            decoration: BoxDecoration(
              color: AppColors.inputBackground,
              border: Border.all(color: AppColors.border),
              borderRadius: BorderRadius.circular(5),
            ),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Icon(
                  Icons.lightbulb_outline,
                  color: AppColors.accent,
                  size: 16,
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    l10n.settingsPasswordAdvice,
                    style: const TextStyle(
                      color: AppColors.textSecondary,
                      fontSize: 10,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _passwordField({
    required TextEditingController controller,
    required String label,
    required String hint,
    required AppLocalizations l10n,
    required bool obscure,
    required VoidCallback onVisibilityChanged,
    required String? Function(String?) validator,
  }) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          label,
          style: const TextStyle(color: AppColors.textSecondary, fontSize: 12),
        ),
        const SizedBox(height: 6),
        TextFormField(
          controller: controller,
          obscureText: obscure,
          enableSuggestions: false,
          autocorrect: false,
          maxLength: 100,
          validator: validator,
          decoration: InputDecoration(
            hintText: hint,
            prefixIcon: const Icon(Icons.lock_outline),
            suffixIcon: IconButton(
              tooltip: obscure
                  ? l10n.settingsShowPasswords
                  : l10n.settingsHidePasswords,
              onPressed: onVisibilityChanged,
              icon: Icon(obscure ? Icons.visibility : Icons.visibility_off),
            ),
            counterText: '',
          ),
        ),
      ],
    );
  }
}

class _SettingsNavigationItem extends StatelessWidget {
  const _SettingsNavigationItem({
    required this.icon,
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      button: true,
      selected: selected,
      child: Material(
        color: selected ? AppColors.primaryBg : Colors.transparent,
        borderRadius: BorderRadius.circular(4),
        child: InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(4),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 10),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Icon(
                  icon,
                  size: 18,
                  color: selected ? AppColors.accent : AppColors.textSecondary,
                ),
                const SizedBox(width: 8),
                Text(
                  label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    color: selected
                        ? AppColors.textPrimary
                        : AppColors.textSecondary,
                    fontWeight: selected ? FontWeight.w600 : FontWeight.normal,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
