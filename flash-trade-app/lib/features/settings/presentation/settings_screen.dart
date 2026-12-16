import 'dart:math' as math;

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/constants/app_colors.dart';
import '../../../core/network/api_interceptor.dart';
import '../../../l10n/app_localizations.dart';
import '../../auth/providers/auth_provider.dart';

Future<void> showSettingsDialog(BuildContext context) {
  return showDialog<void>(
    context: context,
    builder: (_) => const SettingsDialog(),
  );
}

class SettingsDialog extends ConsumerStatefulWidget {
  const SettingsDialog({super.key});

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
  bool _obscurePasswords = true;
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
    final width = math.max(320.0, math.min(1000.0, screenSize.width - 32));
    final height = math.max(280.0, math.min(720.0, screenSize.height - 32));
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
                padding: const EdgeInsets.fromLTRB(18, 12, 8, 12),
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        l10n.settingsTitle,
                        style: Theme.of(context).textTheme.titleLarge,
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
          padding: const EdgeInsets.all(24),
          child: child,
        ),
      ),
    );
  }

  Widget _buildProfileForm(AppLocalizations l10n) {
    return Form(
      key: _profileFormKey,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.settingsDisplayNameTitle,
            style: Theme.of(context).textTheme.titleLarge,
          ),
          const SizedBox(height: 20),
          ref
              .watch(currentProfileProvider)
              .when(
                loading: () => const SizedBox.shrink(),
                error: (_, _) => const SizedBox.shrink(),
                data: (_) => Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    TextFormField(
                      controller: _displayNameController,
                      maxLength: 50,
                      enabled: !_isSavingProfile,
                      decoration: InputDecoration(
                        labelText: l10n.settingsDisplayName,
                        prefixIcon: const Icon(Icons.person_outline),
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
                    if (_profileErrorMessage != null) ...[
                      const SizedBox(height: 8),
                      Text(
                        _profileErrorMessage!,
                        style: const TextStyle(color: AppColors.loss),
                      ),
                    ],
                    const SizedBox(height: 12),
                    FilledButton(
                      onPressed: _isSavingProfile ? null : _saveDisplayName,
                      style: FilledButton.styleFrom(
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(4),
                        ),
                      ),
                      child: _isSavingProfile
                          ? const SizedBox(
                              width: 20,
                              height: 20,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : Text(l10n.settingsSaveDisplayName),
                    ),
                  ],
                ),
              ),
        ],
      ),
    );
  }

  Widget _buildPasswordForm(AppLocalizations l10n) {
    return Form(
      key: _formKey,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            l10n.settingsChangePasswordTitle,
            style: Theme.of(context).textTheme.titleLarge,
          ),
          const SizedBox(height: 8),
          Text(
            l10n.settingsPasswordLengthHint,
            style: Theme.of(
              context,
            ).textTheme.bodyMedium?.copyWith(color: AppColors.textSecondary),
          ),
          const SizedBox(height: 24),
          _passwordField(
            controller: _currentPasswordController,
            label: l10n.settingsCurrentPassword,
            validator: (value) => value == null || value.isEmpty
                ? l10n.settingsCurrentPasswordRequired
                : null,
          ),
          const SizedBox(height: 16),
          _passwordField(
            controller: _newPasswordController,
            label: l10n.settingsNewPassword,
            validator: (value) {
              if (value == null || value.isEmpty) {
                return l10n.settingsNewPasswordRequired;
              }
              if (value.length < 6 || value.length > 100) {
                return l10n.settingsPasswordLengthHint;
              }
              if (value == _currentPasswordController.text) {
                return l10n.settingsPasswordUnchanged;
              }
              return null;
            },
          ),
          const SizedBox(height: 16),
          _passwordField(
            controller: _confirmPasswordController,
            label: l10n.settingsConfirmPassword,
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
          Align(
            alignment: Alignment.centerRight,
            child: TextButton.icon(
              onPressed: () =>
                  setState(() => _obscurePasswords = !_obscurePasswords),
              icon: Icon(
                _obscurePasswords ? Icons.visibility : Icons.visibility_off,
              ),
              label: Text(
                _obscurePasswords
                    ? l10n.settingsShowPasswords
                    : l10n.settingsHidePasswords,
              ),
            ),
          ),
          if (_errorMessage != null) ...[
            const SizedBox(height: 8),
            Text(_errorMessage!, style: const TextStyle(color: AppColors.loss)),
          ],
          const SizedBox(height: 16),
          FilledButton(
            onPressed: _isSubmitting ? null : _changePassword,
            style: FilledButton.styleFrom(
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
        ],
      ),
    );
  }

  Widget _passwordField({
    required TextEditingController controller,
    required String label,
    required String? Function(String?) validator,
  }) {
    return TextFormField(
      controller: controller,
      obscureText: _obscurePasswords,
      enableSuggestions: false,
      autocorrect: false,
      maxLength: 100,
      validator: validator,
      decoration: InputDecoration(
        labelText: label,
        prefixIcon: const Icon(Icons.lock_outline),
        counterText: '',
      ),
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
