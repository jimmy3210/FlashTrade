import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:intl/intl.dart' as intl;

import 'app_localizations_en.dart';
import 'app_localizations_ja.dart';
import 'app_localizations_zh.dart';

// ignore_for_file: type=lint

/// Callers can lookup localized strings with an instance of AppLocalizations
/// returned by `AppLocalizations.of(context)`.
///
/// Applications need to include `AppLocalizations.delegate()` in their app's
/// `localizationDelegates` list, and the locales they support in the app's
/// `supportedLocales` list. For example:
///
/// ```dart
/// import 'l10n/app_localizations.dart';
///
/// return MaterialApp(
///   localizationsDelegates: AppLocalizations.localizationsDelegates,
///   supportedLocales: AppLocalizations.supportedLocales,
///   home: MyApplicationHome(),
/// );
/// ```
///
/// ## Update pubspec.yaml
///
/// Please make sure to update your pubspec.yaml to include the following
/// packages:
///
/// ```yaml
/// dependencies:
///   # Internationalization support.
///   flutter_localizations:
///     sdk: flutter
///   intl: any # Use the pinned version from flutter_localizations
///
///   # Rest of dependencies
/// ```
///
/// ## iOS Applications
///
/// iOS applications define key application metadata, including supported
/// locales, in an Info.plist file that is built into the application bundle.
/// To configure the locales supported by your app, you’ll need to edit this
/// file.
///
/// First, open your project’s ios/Runner.xcworkspace Xcode workspace file.
/// Then, in the Project Navigator, open the Info.plist file under the Runner
/// project’s Runner folder.
///
/// Next, select the Information Property List item, select Add Item from the
/// Editor menu, then select Localizations from the pop-up menu.
///
/// Select and expand the newly-created Localizations item then, for each
/// locale your application supports, add a new item and select the locale
/// you wish to add from the pop-up menu in the Value field. This list should
/// be consistent with the languages listed in the AppLocalizations.supportedLocales
/// property.
abstract class AppLocalizations {
  AppLocalizations(String locale)
    : localeName = intl.Intl.canonicalizedLocale(locale.toString());

  final String localeName;

  static AppLocalizations of(BuildContext context) {
    return Localizations.of<AppLocalizations>(context, AppLocalizations)!;
  }

  static const LocalizationsDelegate<AppLocalizations> delegate =
      _AppLocalizationsDelegate();

  /// A list of this localizations delegate along with the default localizations
  /// delegates.
  ///
  /// Returns a list of localizations delegates containing this delegate along with
  /// GlobalMaterialLocalizations.delegate, GlobalCupertinoLocalizations.delegate,
  /// and GlobalWidgetsLocalizations.delegate.
  ///
  /// Additional delegates can be added by appending to this list in
  /// MaterialApp. This list does not have to be used at all if a custom list
  /// of delegates is preferred or required.
  static const List<LocalizationsDelegate<dynamic>> localizationsDelegates =
      <LocalizationsDelegate<dynamic>>[
        delegate,
        GlobalMaterialLocalizations.delegate,
        GlobalCupertinoLocalizations.delegate,
        GlobalWidgetsLocalizations.delegate,
      ];

  /// A list of this localizations delegate's supported locales.
  static const List<Locale> supportedLocales = <Locale>[
    Locale('en'),
    Locale('ja'),
    Locale('zh'),
    Locale('zh', 'TW'),
  ];

  /// 应用名称
  ///
  /// In zh, this message translates to:
  /// **'FlashTrade'**
  String get appName;

  /// No description provided for @navHome.
  ///
  /// In zh, this message translates to:
  /// **'首页'**
  String get navHome;

  /// No description provided for @navPortfolio.
  ///
  /// In zh, this message translates to:
  /// **'持仓'**
  String get navPortfolio;

  /// No description provided for @navTrade.
  ///
  /// In zh, this message translates to:
  /// **'交易'**
  String get navTrade;

  /// No description provided for @navOrders.
  ///
  /// In zh, this message translates to:
  /// **'订单'**
  String get navOrders;

  /// No description provided for @navPerformance.
  ///
  /// In zh, this message translates to:
  /// **'业绩'**
  String get navPerformance;

  /// No description provided for @loginTitle.
  ///
  /// In zh, this message translates to:
  /// **'FlashTrade'**
  String get loginTitle;

  /// No description provided for @loginSubtitle.
  ///
  /// In zh, this message translates to:
  /// **'登录'**
  String get loginSubtitle;

  /// No description provided for @loginUsername.
  ///
  /// In zh, this message translates to:
  /// **'登录 ID'**
  String get loginUsername;

  /// No description provided for @loginPassword.
  ///
  /// In zh, this message translates to:
  /// **'密码'**
  String get loginPassword;

  /// No description provided for @loginRememberUsername.
  ///
  /// In zh, this message translates to:
  /// **'记住用户名'**
  String get loginRememberUsername;

  /// No description provided for @loginButton.
  ///
  /// In zh, this message translates to:
  /// **'登录'**
  String get loginButton;

  /// No description provided for @loginDemoHint.
  ///
  /// In zh, this message translates to:
  /// **'本地测试请使用种子管理员用户名 ft_x7pL2mK9，并输入本地环境配置的密码。前端不再提供示例账号自动填充。'**
  String get loginDemoHint;

  /// No description provided for @loginErrorEmpty.
  ///
  /// In zh, this message translates to:
  /// **'请输入用户名和密码'**
  String get loginErrorEmpty;

  /// No description provided for @loginErrorInvalid.
  ///
  /// In zh, this message translates to:
  /// **'用户名或密码错误'**
  String get loginErrorInvalid;

  /// No description provided for @loginErrorNetwork.
  ///
  /// In zh, this message translates to:
  /// **'请检查网络连接'**
  String get loginErrorNetwork;

  /// No description provided for @loginErrorFailed.
  ///
  /// In zh, this message translates to:
  /// **'登录失败'**
  String get loginErrorFailed;

  /// No description provided for @homeTitle.
  ///
  /// In zh, this message translates to:
  /// **'FlashTrade'**
  String get homeTitle;

  /// No description provided for @homeTotalAssets.
  ///
  /// In zh, this message translates to:
  /// **'总资产评估额'**
  String get homeTotalAssets;

  /// No description provided for @homeDailyPnl.
  ///
  /// In zh, this message translates to:
  /// **'本日浮动盈亏：'**
  String get homeDailyPnl;

  /// No description provided for @homeTopPositions.
  ///
  /// In zh, this message translates to:
  /// **'持仓（前5名）'**
  String get homeTopPositions;

  /// No description provided for @homeNoPosions.
  ///
  /// In zh, this message translates to:
  /// **'暂无持仓'**
  String get homeNoPosions;

  /// No description provided for @homeDailyChart.
  ///
  /// In zh, this message translates to:
  /// **'每日盈亏（历史）'**
  String get homeDailyChart;

  /// No description provided for @homeNoChartData.
  ///
  /// In zh, this message translates to:
  /// **'暂无盈亏数据'**
  String get homeNoChartData;

  /// No description provided for @homeLogout.
  ///
  /// In zh, this message translates to:
  /// **'退出登录'**
  String get homeLogout;

  /// No description provided for @logoutServerRevocationUnconfirmed.
  ///
  /// In zh, this message translates to:
  /// **'已清除本机凭证，但服务器会话撤销未确认。'**
  String get logoutServerRevocationUnconfirmed;

  /// No description provided for @homeRefresh.
  ///
  /// In zh, this message translates to:
  /// **'刷新'**
  String get homeRefresh;

  /// No description provided for @networkUnavailable.
  ///
  /// In zh, this message translates to:
  /// **'未检测到网络连接，请连接网络后重试。'**
  String get networkUnavailable;

  /// No description provided for @serverConnectionFailed.
  ///
  /// In zh, this message translates to:
  /// **'仍无法连接服务器，请检查网络或联系管理员。'**
  String get serverConnectionFailed;

  /// No description provided for @serverConnecting.
  ///
  /// In zh, this message translates to:
  /// **'正在连接服务器…'**
  String get serverConnecting;

  /// No description provided for @marketStreamReconnecting.
  ///
  /// In zh, this message translates to:
  /// **'实时行情连接中断，正在尝试重连；其他功能仍可继续使用。'**
  String get marketStreamReconnecting;

  /// No description provided for @settingsTitle.
  ///
  /// In zh, this message translates to:
  /// **'设置'**
  String get settingsTitle;

  /// No description provided for @settingsClose.
  ///
  /// In zh, this message translates to:
  /// **'关闭设置'**
  String get settingsClose;

  /// No description provided for @settingsChangePasswordTitle.
  ///
  /// In zh, this message translates to:
  /// **'修改密码'**
  String get settingsChangePasswordTitle;

  /// No description provided for @settingsPasswordLengthHint.
  ///
  /// In zh, this message translates to:
  /// **'密码至少 12 位，最多 100 位；推荐 12 至 36 位。不能与用户名或登录 ID 相同，长度至少 4 位的完整用户名或登录 ID 也不能出现在密码中。'**
  String get settingsPasswordLengthHint;

  /// No description provided for @settingsPasswordContainsIdentity.
  ///
  /// In zh, this message translates to:
  /// **'密码不能与用户名或登录 ID 相同；长度至少 4 位的完整用户名或登录 ID 不能出现在密码中。'**
  String get settingsPasswordContainsIdentity;

  /// No description provided for @settingsPasswordAdvice.
  ///
  /// In zh, this message translates to:
  /// **'• 至少包含一个大写字母、一个小写字母、一个数字和一个特殊字符。\n• 推荐密码长度为 12 至 36 个字符。\n• 不要直接使用用户名或登录 ID 作为密码；标识符长度至少 4 位时，也不要在密码中包含完整标识符。\n• 不要使用姓名、生日、手机号等个人信息。'**
  String get settingsPasswordAdvice;

  /// No description provided for @settingsCurrentPassword.
  ///
  /// In zh, this message translates to:
  /// **'当前密码'**
  String get settingsCurrentPassword;

  /// No description provided for @settingsNewPassword.
  ///
  /// In zh, this message translates to:
  /// **'新密码'**
  String get settingsNewPassword;

  /// No description provided for @settingsConfirmPassword.
  ///
  /// In zh, this message translates to:
  /// **'确认新密码'**
  String get settingsConfirmPassword;

  /// No description provided for @settingsCurrentPasswordRequired.
  ///
  /// In zh, this message translates to:
  /// **'请输入当前密码。'**
  String get settingsCurrentPasswordRequired;

  /// No description provided for @settingsNewPasswordRequired.
  ///
  /// In zh, this message translates to:
  /// **'请输入新密码。'**
  String get settingsNewPasswordRequired;

  /// No description provided for @settingsConfirmPasswordRequired.
  ///
  /// In zh, this message translates to:
  /// **'请再次输入新密码。'**
  String get settingsConfirmPasswordRequired;

  /// No description provided for @settingsPasswordsDoNotMatch.
  ///
  /// In zh, this message translates to:
  /// **'两次输入的新密码不一致。'**
  String get settingsPasswordsDoNotMatch;

  /// No description provided for @settingsPasswordUnchanged.
  ///
  /// In zh, this message translates to:
  /// **'新密码不能与当前密码相同。'**
  String get settingsPasswordUnchanged;

  /// No description provided for @settingsCurrentPasswordIncorrect.
  ///
  /// In zh, this message translates to:
  /// **'当前密码不正确。'**
  String get settingsCurrentPasswordIncorrect;

  /// No description provided for @settingsPasswordChangeSuccess.
  ///
  /// In zh, this message translates to:
  /// **'密码已修改。'**
  String get settingsPasswordChangeSuccess;

  /// No description provided for @settingsPasswordChangeFailed.
  ///
  /// In zh, this message translates to:
  /// **'密码修改失败，请检查输入后重试。'**
  String get settingsPasswordChangeFailed;

  /// No description provided for @settingsPasswordChangeUnconfirmed.
  ///
  /// In zh, this message translates to:
  /// **'暂时无法确认密码是否修改成功，请使用新密码尝试登录。'**
  String get settingsPasswordChangeUnconfirmed;

  /// No description provided for @settingsSavePassword.
  ///
  /// In zh, this message translates to:
  /// **'保存新密码'**
  String get settingsSavePassword;

  /// No description provided for @settingsShowPasswords.
  ///
  /// In zh, this message translates to:
  /// **'显示密码'**
  String get settingsShowPasswords;

  /// No description provided for @settingsHidePasswords.
  ///
  /// In zh, this message translates to:
  /// **'隐藏密码'**
  String get settingsHidePasswords;

  /// No description provided for @settingsDisplayNameTitle.
  ///
  /// In zh, this message translates to:
  /// **'用户信息'**
  String get settingsDisplayNameTitle;

  /// No description provided for @settingsBasicProfile.
  ///
  /// In zh, this message translates to:
  /// **'基本资料'**
  String get settingsBasicProfile;

  /// No description provided for @settingsDisplayName.
  ///
  /// In zh, this message translates to:
  /// **'用户名'**
  String get settingsDisplayName;

  /// No description provided for @settingsDisplayNameRequired.
  ///
  /// In zh, this message translates to:
  /// **'请输入用户名。'**
  String get settingsDisplayNameRequired;

  /// No description provided for @settingsDisplayNameTooLong.
  ///
  /// In zh, this message translates to:
  /// **'用户名最多 50 个字符。'**
  String get settingsDisplayNameTooLong;

  /// No description provided for @settingsSaveDisplayName.
  ///
  /// In zh, this message translates to:
  /// **'保存用户名'**
  String get settingsSaveDisplayName;

  /// No description provided for @settingsDisplayNameSuccess.
  ///
  /// In zh, this message translates to:
  /// **'用户名已更新。'**
  String get settingsDisplayNameSuccess;

  /// No description provided for @settingsDisplayNameFailed.
  ///
  /// In zh, this message translates to:
  /// **'用户名更新失败，请重试。'**
  String get settingsDisplayNameFailed;

  /// No description provided for @settingsProfileLoadFailed.
  ///
  /// In zh, this message translates to:
  /// **'无法加载用户资料，请检查网络后重试。'**
  String get settingsProfileLoadFailed;

  /// No description provided for @settingsProfileSubtitle.
  ///
  /// In zh, this message translates to:
  /// **'管理您的账户基础信息与会话安全'**
  String get settingsProfileSubtitle;

  /// No description provided for @settingsAccountId.
  ///
  /// In zh, this message translates to:
  /// **'账户 ID'**
  String get settingsAccountId;

  /// No description provided for @settingsTraderAccount.
  ///
  /// In zh, this message translates to:
  /// **'交易账户'**
  String get settingsTraderAccount;

  /// No description provided for @settingsSessionTitle.
  ///
  /// In zh, this message translates to:
  /// **'会话与安全'**
  String get settingsSessionTitle;

  /// No description provided for @settingsSessionDescription.
  ///
  /// In zh, this message translates to:
  /// **'查看当前会话状态，或退出当前登录。'**
  String get settingsSessionDescription;

  /// No description provided for @settingsCurrentSession.
  ///
  /// In zh, this message translates to:
  /// **'当前会话'**
  String get settingsCurrentSession;

  /// No description provided for @settingsSessionActive.
  ///
  /// In zh, this message translates to:
  /// **'已登录'**
  String get settingsSessionActive;

  /// No description provided for @settingsLogoutCurrentSession.
  ///
  /// In zh, this message translates to:
  /// **'退出登录'**
  String get settingsLogoutCurrentSession;

  /// No description provided for @settingsProfileLoading.
  ///
  /// In zh, this message translates to:
  /// **'正在加载用户信息…'**
  String get settingsProfileLoading;

  /// No description provided for @settingsProfileRetry.
  ///
  /// In zh, this message translates to:
  /// **'重试'**
  String get settingsProfileRetry;

  /// No description provided for @notificationsTitle.
  ///
  /// In zh, this message translates to:
  /// **'消息通知'**
  String get notificationsTitle;

  /// No description provided for @notificationsRecentHint.
  ///
  /// In zh, this message translates to:
  /// **'仅显示最近 7 天的通知。'**
  String get notificationsRecentHint;

  /// No description provided for @notificationsEmpty.
  ///
  /// In zh, this message translates to:
  /// **'最近 7 天没有通知。'**
  String get notificationsEmpty;

  /// No description provided for @notificationsLoadFailed.
  ///
  /// In zh, this message translates to:
  /// **'通知加载失败，请检查连接后重试。'**
  String get notificationsLoadFailed;

  /// No description provided for @notificationsRetry.
  ///
  /// In zh, this message translates to:
  /// **'重试'**
  String get notificationsRetry;

  /// No description provided for @notificationsRefresh.
  ///
  /// In zh, this message translates to:
  /// **'刷新通知'**
  String get notificationsRefresh;

  /// No description provided for @notificationsClose.
  ///
  /// In zh, this message translates to:
  /// **'关闭通知'**
  String get notificationsClose;

  /// No description provided for @notificationsRead.
  ///
  /// In zh, this message translates to:
  /// **'已读'**
  String get notificationsRead;

  /// No description provided for @notificationsUnread.
  ///
  /// In zh, this message translates to:
  /// **'未读'**
  String get notificationsUnread;

  /// No description provided for @notificationsMarkRead.
  ///
  /// In zh, this message translates to:
  /// **'标记已读'**
  String get notificationsMarkRead;

  /// No description provided for @notificationsMarkAllRead.
  ///
  /// In zh, this message translates to:
  /// **'全部标记已读'**
  String get notificationsMarkAllRead;

  /// No description provided for @notificationsActionFailed.
  ///
  /// In zh, this message translates to:
  /// **'更新通知状态失败，请刷新后确认。'**
  String get notificationsActionFailed;

  /// No description provided for @notificationsBrokerUnavailableTitle.
  ///
  /// In zh, this message translates to:
  /// **'服务暂时不可用'**
  String get notificationsBrokerUnavailableTitle;

  /// No description provided for @notificationsBrokerUnavailableContent.
  ///
  /// In zh, this message translates to:
  /// **'部分账户服务暂时不可用。如交易结果未确认，请先核对订单状态，勿重复提交。服务恢复后会再通知。'**
  String get notificationsBrokerUnavailableContent;

  /// No description provided for @notificationsBrokerRecoveredTitle.
  ///
  /// In zh, this message translates to:
  /// **'服务已恢复'**
  String get notificationsBrokerRecoveredTitle;

  /// No description provided for @notificationsBrokerRecoveredContent.
  ///
  /// In zh, this message translates to:
  /// **'相关服务已恢复。如此前交易结果未确认，请先核对订单状态，再继续操作。'**
  String get notificationsBrokerRecoveredContent;

  /// No description provided for @portfolioTitle.
  ///
  /// In zh, this message translates to:
  /// **'持仓'**
  String get portfolioTitle;

  /// No description provided for @portfolioTotalValue.
  ///
  /// In zh, this message translates to:
  /// **'总评估额'**
  String get portfolioTotalValue;

  /// No description provided for @portfolioUnrealizedPnl.
  ///
  /// In zh, this message translates to:
  /// **'浮动盈亏'**
  String get portfolioUnrealizedPnl;

  /// No description provided for @portfolioCount.
  ///
  /// In zh, this message translates to:
  /// **'持仓数'**
  String get portfolioCount;

  /// No description provided for @portfolioAvg.
  ///
  /// In zh, this message translates to:
  /// **'均价'**
  String get portfolioAvg;

  /// No description provided for @portfolioEmpty.
  ///
  /// In zh, this message translates to:
  /// **'暂无持仓'**
  String get portfolioEmpty;

  /// No description provided for @performanceTitle.
  ///
  /// In zh, this message translates to:
  /// **'业绩查询'**
  String get performanceTitle;

  /// No description provided for @performanceMonth.
  ///
  /// In zh, this message translates to:
  /// **'月份'**
  String get performanceMonth;

  /// No description provided for @performanceDaily.
  ///
  /// In zh, this message translates to:
  /// **'每日'**
  String get performanceDaily;

  /// No description provided for @performanceDate.
  ///
  /// In zh, this message translates to:
  /// **'日期'**
  String get performanceDate;

  /// No description provided for @performanceTotalPnl.
  ///
  /// In zh, this message translates to:
  /// **'总盈亏'**
  String get performanceTotalPnl;

  /// No description provided for @performanceRealizedPnl.
  ///
  /// In zh, this message translates to:
  /// **'已实现盈亏'**
  String get performanceRealizedPnl;

  /// No description provided for @performanceMarketValue.
  ///
  /// In zh, this message translates to:
  /// **'账户市值'**
  String get performanceMarketValue;

  /// No description provided for @performanceEmpty.
  ///
  /// In zh, this message translates to:
  /// **'最近三个月暂无业绩数据。'**
  String get performanceEmpty;

  /// No description provided for @performanceLoadFailed.
  ///
  /// In zh, this message translates to:
  /// **'业绩数据加载失败，请稍后重试。'**
  String get performanceLoadFailed;

  /// No description provided for @performanceRefresh.
  ///
  /// In zh, this message translates to:
  /// **'刷新业绩'**
  String get performanceRefresh;

  /// No description provided for @performanceRecentThreeMonths.
  ///
  /// In zh, this message translates to:
  /// **'最近3个月'**
  String get performanceRecentThreeMonths;

  /// No description provided for @performanceRecentOneMonth.
  ///
  /// In zh, this message translates to:
  /// **'最近1个月'**
  String get performanceRecentOneMonth;

  /// No description provided for @performanceRecentTwoMonths.
  ///
  /// In zh, this message translates to:
  /// **'最近2个月'**
  String get performanceRecentTwoMonths;

  /// No description provided for @performanceDateRange.
  ///
  /// In zh, this message translates to:
  /// **'按日期范围'**
  String get performanceDateRange;

  /// No description provided for @performanceQuery.
  ///
  /// In zh, this message translates to:
  /// **'查询'**
  String get performanceQuery;

  /// No description provided for @performanceReset.
  ///
  /// In zh, this message translates to:
  /// **'重置'**
  String get performanceReset;

  /// No description provided for @performancePeriod.
  ///
  /// In zh, this message translates to:
  /// **'统计时间'**
  String get performancePeriod;

  /// No description provided for @performanceLatestTotalPnl.
  ///
  /// In zh, this message translates to:
  /// **'最新总盈亏'**
  String get performanceLatestTotalPnl;

  /// No description provided for @performanceLatestRealizedPnl.
  ///
  /// In zh, this message translates to:
  /// **'最新已实现盈亏'**
  String get performanceLatestRealizedPnl;

  /// No description provided for @performanceMonthlyTrend.
  ///
  /// In zh, this message translates to:
  /// **'月末总盈亏走势'**
  String get performanceMonthlyTrend;

  /// No description provided for @performanceDailyTrend.
  ///
  /// In zh, this message translates to:
  /// **'每日总盈亏走势'**
  String get performanceDailyTrend;

  /// No description provided for @performanceSnapshotDays.
  ///
  /// In zh, this message translates to:
  /// **'快照天数'**
  String get performanceSnapshotDays;

  /// No description provided for @performanceMonthEndPnl.
  ///
  /// In zh, this message translates to:
  /// **'期末总盈亏'**
  String get performanceMonthEndPnl;

  /// No description provided for @performanceMonthEndRealizedPnl.
  ///
  /// In zh, this message translates to:
  /// **'期末已实现盈亏'**
  String get performanceMonthEndRealizedPnl;

  /// No description provided for @performanceDownloadReport.
  ///
  /// In zh, this message translates to:
  /// **'下载 CSV'**
  String get performanceDownloadReport;

  /// No description provided for @performanceReportDownloaded.
  ///
  /// In zh, this message translates to:
  /// **'业绩 CSV 已下载。'**
  String get performanceReportDownloaded;

  /// No description provided for @performanceDownloadRecentData.
  ///
  /// In zh, this message translates to:
  /// **'下载最近3个月 CSV'**
  String get performanceDownloadRecentData;

  /// No description provided for @performanceLatestSnapshot.
  ///
  /// In zh, this message translates to:
  /// **'最新快照'**
  String get performanceLatestSnapshot;

  /// No description provided for @performanceSnapshotMetricsNote.
  ///
  /// In zh, this message translates to:
  /// **'月度数据展示各月最后一条账户快照。'**
  String get performanceSnapshotMetricsNote;

  /// No description provided for @tradeTitle.
  ///
  /// In zh, this message translates to:
  /// **'下单'**
  String get tradeTitle;

  /// No description provided for @tradeSymbol.
  ///
  /// In zh, this message translates to:
  /// **'股票代码'**
  String get tradeSymbol;

  /// No description provided for @tradeSymbolHint.
  ///
  /// In zh, this message translates to:
  /// **'例：AAPL'**
  String get tradeSymbolHint;

  /// No description provided for @tradeSide.
  ///
  /// In zh, this message translates to:
  /// **'买卖方向'**
  String get tradeSide;

  /// No description provided for @tradeBuy.
  ///
  /// In zh, this message translates to:
  /// **'买入'**
  String get tradeBuy;

  /// No description provided for @tradeSell.
  ///
  /// In zh, this message translates to:
  /// **'卖出'**
  String get tradeSell;

  /// No description provided for @tradeOrderType.
  ///
  /// In zh, this message translates to:
  /// **'订单类型'**
  String get tradeOrderType;

  /// No description provided for @tradeMarket.
  ///
  /// In zh, this message translates to:
  /// **'市价'**
  String get tradeMarket;

  /// No description provided for @tradeLimit.
  ///
  /// In zh, this message translates to:
  /// **'限价'**
  String get tradeLimit;

  /// No description provided for @tradeQuantity.
  ///
  /// In zh, this message translates to:
  /// **'数量（股）'**
  String get tradeQuantity;

  /// No description provided for @tradeQuantityHint.
  ///
  /// In zh, this message translates to:
  /// **'例：100'**
  String get tradeQuantityHint;

  /// No description provided for @tradePrice.
  ///
  /// In zh, this message translates to:
  /// **'价格（¥）'**
  String get tradePrice;

  /// No description provided for @tradePriceHint.
  ///
  /// In zh, this message translates to:
  /// **'例：150.00'**
  String get tradePriceHint;

  /// No description provided for @tradeSubmitBuy.
  ///
  /// In zh, this message translates to:
  /// **'确认买入'**
  String get tradeSubmitBuy;

  /// No description provided for @tradeSubmitSell.
  ///
  /// In zh, this message translates to:
  /// **'确认卖出'**
  String get tradeSubmitSell;

  /// No description provided for @tradeConfirmTitle.
  ///
  /// In zh, this message translates to:
  /// **'{side}订单确认'**
  String tradeConfirmTitle(String side);

  /// No description provided for @tradeConfirmBodyMarket.
  ///
  /// In zh, this message translates to:
  /// **'确认以{side} {symbol} {qty}股（市价）？'**
  String tradeConfirmBodyMarket(String side, String symbol, String qty);

  /// No description provided for @tradeConfirmBodyLimit.
  ///
  /// In zh, this message translates to:
  /// **'确认以{side} {symbol} {qty}股 ¥{price}（限价）？'**
  String tradeConfirmBodyLimit(
    String side,
    String symbol,
    String qty,
    String price,
  );

  /// No description provided for @tradeSuccess.
  ///
  /// In zh, this message translates to:
  /// **'下单成功'**
  String get tradeSuccess;

  /// No description provided for @tradeFailed.
  ///
  /// In zh, this message translates to:
  /// **'下单失败'**
  String get tradeFailed;

  /// No description provided for @tradeCancel.
  ///
  /// In zh, this message translates to:
  /// **'取消'**
  String get tradeCancel;

  /// No description provided for @tradeValidSymbolEmpty.
  ///
  /// In zh, this message translates to:
  /// **'请输入股票代码'**
  String get tradeValidSymbolEmpty;

  /// No description provided for @tradeValidSymbolFormat.
  ///
  /// In zh, this message translates to:
  /// **'请输入1~5位英文大写字母'**
  String get tradeValidSymbolFormat;

  /// No description provided for @tradeValidQtyEmpty.
  ///
  /// In zh, this message translates to:
  /// **'请输入数量'**
  String get tradeValidQtyEmpty;

  /// No description provided for @tradeValidQtyMin.
  ///
  /// In zh, this message translates to:
  /// **'请输入大于0的整数'**
  String get tradeValidQtyMin;

  /// No description provided for @tradeValidPriceEmpty.
  ///
  /// In zh, this message translates to:
  /// **'请输入价格'**
  String get tradeValidPriceEmpty;

  /// No description provided for @tradeValidPriceMin.
  ///
  /// In zh, this message translates to:
  /// **'请输入大于0的数值'**
  String get tradeValidPriceMin;

  /// No description provided for @ordersTitle.
  ///
  /// In zh, this message translates to:
  /// **'订单记录'**
  String get ordersTitle;

  /// No description provided for @ordersTabOrders.
  ///
  /// In zh, this message translates to:
  /// **'委托列表'**
  String get ordersTabOrders;

  /// No description provided for @ordersTabTrades.
  ///
  /// In zh, this message translates to:
  /// **'成交记录'**
  String get ordersTabTrades;

  /// No description provided for @ordersFilterAll.
  ///
  /// In zh, this message translates to:
  /// **'全部'**
  String get ordersFilterAll;

  /// No description provided for @ordersFilterPending.
  ///
  /// In zh, this message translates to:
  /// **'待成交'**
  String get ordersFilterPending;

  /// No description provided for @ordersFilterFilled.
  ///
  /// In zh, this message translates to:
  /// **'已成交'**
  String get ordersFilterFilled;

  /// No description provided for @ordersEmpty.
  ///
  /// In zh, this message translates to:
  /// **'暂无订单'**
  String get ordersEmpty;

  /// No description provided for @tradesEmpty.
  ///
  /// In zh, this message translates to:
  /// **'暂无成交记录'**
  String get tradesEmpty;

  /// No description provided for @ordersCancelTitle.
  ///
  /// In zh, this message translates to:
  /// **'取消订单'**
  String get ordersCancelTitle;

  /// No description provided for @ordersCancelBody.
  ///
  /// In zh, this message translates to:
  /// **'确认要取消此订单吗？'**
  String get ordersCancelBody;

  /// No description provided for @ordersCancelYes.
  ///
  /// In zh, this message translates to:
  /// **'确认取消'**
  String get ordersCancelYes;

  /// No description provided for @ordersCancelNo.
  ///
  /// In zh, this message translates to:
  /// **'不取消'**
  String get ordersCancelNo;

  /// No description provided for @ordersCancelSuccess.
  ///
  /// In zh, this message translates to:
  /// **'订单已取消'**
  String get ordersCancelSuccess;

  /// No description provided for @ordersCancelFailed.
  ///
  /// In zh, this message translates to:
  /// **'取消失败'**
  String get ordersCancelFailed;

  /// No description provided for @ordersFee.
  ///
  /// In zh, this message translates to:
  /// **'手续费'**
  String get ordersFee;

  /// No description provided for @ordersBuy.
  ///
  /// In zh, this message translates to:
  /// **'买'**
  String get ordersBuy;

  /// No description provided for @ordersSell.
  ///
  /// In zh, this message translates to:
  /// **'卖'**
  String get ordersSell;

  /// No description provided for @statusPending.
  ///
  /// In zh, this message translates to:
  /// **'待成交'**
  String get statusPending;

  /// No description provided for @statusFilled.
  ///
  /// In zh, this message translates to:
  /// **'已成交'**
  String get statusFilled;

  /// No description provided for @statusCancelled.
  ///
  /// In zh, this message translates to:
  /// **'已取消'**
  String get statusCancelled;

  /// No description provided for @statusUnknown.
  ///
  /// In zh, this message translates to:
  /// **'未知'**
  String get statusUnknown;

  /// No description provided for @orderTypeMarket.
  ///
  /// In zh, this message translates to:
  /// **'市价'**
  String get orderTypeMarket;

  /// No description provided for @orderTypeLimit.
  ///
  /// In zh, this message translates to:
  /// **'限价'**
  String get orderTypeLimit;

  /// No description provided for @desktopAssetOverview.
  ///
  /// In zh, this message translates to:
  /// **'资产概览'**
  String get desktopAssetOverview;

  /// No description provided for @desktopPositions.
  ///
  /// In zh, this message translates to:
  /// **'持仓'**
  String get desktopPositions;

  /// No description provided for @closeAllPositionsButton.
  ///
  /// In zh, this message translates to:
  /// **'一键平仓'**
  String get closeAllPositionsButton;

  /// No description provided for @closeAllPositionsHelpTitle.
  ///
  /// In zh, this message translates to:
  /// **'一键平仓说明'**
  String get closeAllPositionsHelpTitle;

  /// No description provided for @closeAllPositionsHelpContent.
  ///
  /// In zh, this message translates to:
  /// **'一键平仓时，会同时撤销相关标的的未成交订单。请核对平仓计划后再确认。'**
  String get closeAllPositionsHelpContent;

  /// No description provided for @closeAllPositionsPreviewTitle.
  ///
  /// In zh, this message translates to:
  /// **'确认平仓计划'**
  String get closeAllPositionsPreviewTitle;

  /// No description provided for @closeAllPositionsWarning.
  ///
  /// In zh, this message translates to:
  /// **'以下计划基于当前持仓，确认后将按市价 DAY 逐笔提交。提交受理不代表已成交；若结果未确认，请勿重复提交。'**
  String get closeAllPositionsWarning;

  /// No description provided for @closeAllPositionsConfirm.
  ///
  /// In zh, this message translates to:
  /// **'确认提交 {count} 笔平仓订单'**
  String closeAllPositionsConfirm(int count);

  /// No description provided for @closeAllPositionsCancel.
  ///
  /// In zh, this message translates to:
  /// **'取消'**
  String get closeAllPositionsCancel;

  /// No description provided for @closeAllPositionsDismiss.
  ///
  /// In zh, this message translates to:
  /// **'关闭'**
  String get closeAllPositionsDismiss;

  /// No description provided for @closeAllPositionsEffectClose.
  ///
  /// In zh, this message translates to:
  /// **'平仓'**
  String get closeAllPositionsEffectClose;

  /// No description provided for @closeAllPositionsEmpty.
  ///
  /// In zh, this message translates to:
  /// **'当前没有可平持仓'**
  String get closeAllPositionsEmpty;

  /// No description provided for @closeAllPositionsLoading.
  ///
  /// In zh, this message translates to:
  /// **'处理中…'**
  String get closeAllPositionsLoading;

  /// No description provided for @closeAllPositionsResultTitle.
  ///
  /// In zh, this message translates to:
  /// **'平仓订单提交结果'**
  String get closeAllPositionsResultTitle;

  /// No description provided for @closeAllPositionsStatusAccepted.
  ///
  /// In zh, this message translates to:
  /// **'已受理（未确认成交）'**
  String get closeAllPositionsStatusAccepted;

  /// No description provided for @closeAllPositionsStatusUnknown.
  ///
  /// In zh, this message translates to:
  /// **'等待订单确认结果'**
  String get closeAllPositionsStatusUnknown;

  /// No description provided for @closeAllPositionsStatusNotSubmitted.
  ///
  /// In zh, this message translates to:
  /// **'未提交'**
  String get closeAllPositionsStatusNotSubmitted;

  /// No description provided for @closeAllPositionsStatusRejected.
  ///
  /// In zh, this message translates to:
  /// **'未提交/已拒绝'**
  String get closeAllPositionsStatusRejected;

  /// No description provided for @closeAllPositionsPreviewFailed.
  ///
  /// In zh, this message translates to:
  /// **'无法获取完整的平仓预览，未提交订单。'**
  String get closeAllPositionsPreviewFailed;

  /// No description provided for @closeAllPositionsExecutionUnknown.
  ///
  /// In zh, this message translates to:
  /// **'提交结果尚未确认，请勿重复提交。'**
  String get closeAllPositionsExecutionUnknown;

  /// No description provided for @closeAllPositionsOrderLine.
  ///
  /// In zh, this message translates to:
  /// **'{symbol} · {positionEffect} {side} {quantity} · {orderType} / {timeInForce}'**
  String closeAllPositionsOrderLine(
    String symbol,
    String positionEffect,
    String side,
    int quantity,
    String orderType,
    String timeInForce,
  );

  /// No description provided for @desktopDailyPnl.
  ///
  /// In zh, this message translates to:
  /// **'每日盈亏'**
  String get desktopDailyPnl;

  /// No description provided for @desktopOrderPanel.
  ///
  /// In zh, this message translates to:
  /// **'委托/成交'**
  String get desktopOrderPanel;

  /// No description provided for @desktopRefreshAll.
  ///
  /// In zh, this message translates to:
  /// **'刷新全部数据'**
  String get desktopRefreshAll;

  /// No description provided for @desktopPlaceOrder.
  ///
  /// In zh, this message translates to:
  /// **'下单'**
  String get desktopPlaceOrder;

  /// No description provided for @desktopTapToFill.
  ///
  /// In zh, this message translates to:
  /// **'{symbol} 下单'**
  String desktopTapToFill(String symbol);

  /// No description provided for @desktopSearchStocksHint.
  ///
  /// In zh, this message translates to:
  /// **'搜索股票代码'**
  String get desktopSearchStocksHint;

  /// No description provided for @desktopMarket.
  ///
  /// In zh, this message translates to:
  /// **'市场'**
  String get desktopMarket;

  /// No description provided for @desktopBuyingPower.
  ///
  /// In zh, this message translates to:
  /// **'购买力'**
  String get desktopBuyingPower;

  /// No description provided for @desktopCash.
  ///
  /// In zh, this message translates to:
  /// **'现金'**
  String get desktopCash;

  /// No description provided for @desktopMarketPreMarket.
  ///
  /// In zh, this message translates to:
  /// **'盘前'**
  String get desktopMarketPreMarket;

  /// No description provided for @desktopMarketOpen.
  ///
  /// In zh, this message translates to:
  /// **'盘中'**
  String get desktopMarketOpen;

  /// No description provided for @desktopMarketAfterHours.
  ///
  /// In zh, this message translates to:
  /// **'盘后'**
  String get desktopMarketAfterHours;

  /// No description provided for @desktopMarketOvernight.
  ///
  /// In zh, this message translates to:
  /// **'夜盘'**
  String get desktopMarketOvernight;

  /// No description provided for @desktopMarketClosed.
  ///
  /// In zh, this message translates to:
  /// **'休市'**
  String get desktopMarketClosed;

  /// No description provided for @desktopMarketUnknown.
  ///
  /// In zh, this message translates to:
  /// **'未知'**
  String get desktopMarketUnknown;

  /// No description provided for @desktopAccountNotBound.
  ///
  /// In zh, this message translates to:
  /// **'未绑定'**
  String get desktopAccountNotBound;

  /// No description provided for @desktopHeaderDataUnavailable.
  ///
  /// In zh, this message translates to:
  /// **'不可用'**
  String get desktopHeaderDataUnavailable;

  /// No description provided for @desktopWatchList.
  ///
  /// In zh, this message translates to:
  /// **'自选股'**
  String get desktopWatchList;

  /// No description provided for @desktopSearchWatchListHint.
  ///
  /// In zh, this message translates to:
  /// **'搜索自选股'**
  String get desktopSearchWatchListHint;

  /// No description provided for @desktopEditWatchlist.
  ///
  /// In zh, this message translates to:
  /// **'编辑'**
  String get desktopEditWatchlist;

  /// No description provided for @desktopLast.
  ///
  /// In zh, this message translates to:
  /// **'最新价'**
  String get desktopLast;

  /// No description provided for @desktopChangePercent.
  ///
  /// In zh, this message translates to:
  /// **'涨跌幅'**
  String get desktopChangePercent;

  /// No description provided for @desktopBid.
  ///
  /// In zh, this message translates to:
  /// **'买价'**
  String get desktopBid;

  /// No description provided for @desktopAsk.
  ///
  /// In zh, this message translates to:
  /// **'卖价'**
  String get desktopAsk;

  /// No description provided for @desktopSpread.
  ///
  /// In zh, this message translates to:
  /// **'点差'**
  String get desktopSpread;

  /// No description provided for @desktopVolume.
  ///
  /// In zh, this message translates to:
  /// **'成交量'**
  String get desktopVolume;

  /// No description provided for @desktopAvg10D.
  ///
  /// In zh, this message translates to:
  /// **'10日均价'**
  String get desktopAvg10D;

  /// No description provided for @desktopPrevClose.
  ///
  /// In zh, this message translates to:
  /// **'前收价'**
  String get desktopPrevClose;

  /// No description provided for @desktopPriceChartPlaceholder.
  ///
  /// In zh, this message translates to:
  /// **'价格走势图'**
  String get desktopPriceChartPlaceholder;

  /// No description provided for @desktopAddToWatchlist.
  ///
  /// In zh, this message translates to:
  /// **'添加到自选股'**
  String get desktopAddToWatchlist;

  /// No description provided for @desktopAlreadyInWatchlist.
  ///
  /// In zh, this message translates to:
  /// **'已在自选股中'**
  String get desktopAlreadyInWatchlist;

  /// No description provided for @desktopDayRange.
  ///
  /// In zh, this message translates to:
  /// **'日内波动'**
  String get desktopDayRange;

  /// No description provided for @desktop52WRange.
  ///
  /// In zh, this message translates to:
  /// **'52周波动'**
  String get desktop52WRange;

  /// No description provided for @desktopOrderEntry.
  ///
  /// In zh, this message translates to:
  /// **'下单'**
  String get desktopOrderEntry;

  /// No description provided for @desktopQty.
  ///
  /// In zh, this message translates to:
  /// **'数量'**
  String get desktopQty;

  /// No description provided for @desktopTif.
  ///
  /// In zh, this message translates to:
  /// **'时效'**
  String get desktopTif;

  /// No description provided for @desktopEstimatedAmount.
  ///
  /// In zh, this message translates to:
  /// **'估计金额'**
  String get desktopEstimatedAmount;

  /// No description provided for @desktopPreviewSell.
  ///
  /// In zh, this message translates to:
  /// **'预览卖出'**
  String get desktopPreviewSell;

  /// No description provided for @desktopPreviewBuy.
  ///
  /// In zh, this message translates to:
  /// **'预览买入'**
  String get desktopPreviewBuy;

  /// No description provided for @desktopTotalMarketValue.
  ///
  /// In zh, this message translates to:
  /// **'总市值'**
  String get desktopTotalMarketValue;

  /// No description provided for @desktopMarketValue.
  ///
  /// In zh, this message translates to:
  /// **'市值'**
  String get desktopMarketValue;

  /// No description provided for @desktopOrders.
  ///
  /// In zh, this message translates to:
  /// **'订单'**
  String get desktopOrders;

  /// No description provided for @desktopOrderTabWorking.
  ///
  /// In zh, this message translates to:
  /// **'未成交'**
  String get desktopOrderTabWorking;

  /// No description provided for @desktopOrderTabFilled.
  ///
  /// In zh, this message translates to:
  /// **'已成交'**
  String get desktopOrderTabFilled;

  /// No description provided for @desktopOrderTabCancelled.
  ///
  /// In zh, this message translates to:
  /// **'已取消'**
  String get desktopOrderTabCancelled;

  /// No description provided for @desktopViewAllOrders.
  ///
  /// In zh, this message translates to:
  /// **'查看全部订单'**
  String get desktopViewAllOrders;

  /// No description provided for @desktopAccountSummary.
  ///
  /// In zh, this message translates to:
  /// **'账户摘要'**
  String get desktopAccountSummary;

  /// No description provided for @desktopNetLiquidation.
  ///
  /// In zh, this message translates to:
  /// **'净清算值'**
  String get desktopNetLiquidation;

  /// No description provided for @desktopCashBalance.
  ///
  /// In zh, this message translates to:
  /// **'现金余额'**
  String get desktopCashBalance;

  /// No description provided for @desktopYtdPnl.
  ///
  /// In zh, this message translates to:
  /// **'今年盈亏'**
  String get desktopYtdPnl;

  /// No description provided for @desktopDataAsOf.
  ///
  /// In zh, this message translates to:
  /// **'数据更新时间：{time}'**
  String desktopDataAsOf(String time);

  /// No description provided for @desktopConnected.
  ///
  /// In zh, this message translates to:
  /// **'已连接'**
  String get desktopConnected;

  /// No description provided for @desktopIndexDataUnavailable.
  ///
  /// In zh, this message translates to:
  /// **'指数行情暂无数据'**
  String get desktopIndexDataUnavailable;

  /// No description provided for @errorLoadFailed.
  ///
  /// In zh, this message translates to:
  /// **'数据加载失败'**
  String get errorLoadFailed;

  /// No description provided for @portfolioSnapshotSyncRunning.
  ///
  /// In zh, this message translates to:
  /// **'后台同步中；当前显示最近一次保存的快照'**
  String get portfolioSnapshotSyncRunning;

  /// No description provided for @portfolioSnapshotSyncFailed.
  ///
  /// In zh, this message translates to:
  /// **'同步失败；当前显示最近一次保存的快照'**
  String get portfolioSnapshotSyncFailed;

  /// No description provided for @portfolioSnapshotSyncFailedAt.
  ///
  /// In zh, this message translates to:
  /// **'同步失败；当前显示最近成功快照（{time}）'**
  String portfolioSnapshotSyncFailedAt(Object time);

  /// No description provided for @portfolioSnapshotNotSynced.
  ///
  /// In zh, this message translates to:
  /// **'正在等待账户首次同步'**
  String get portfolioSnapshotNotSynced;

  /// No description provided for @portfolioSnapshotUpdatedAt.
  ///
  /// In zh, this message translates to:
  /// **'快照更新时间：{time}'**
  String portfolioSnapshotUpdatedAt(String time);

  /// No description provided for @errorRetry.
  ///
  /// In zh, this message translates to:
  /// **'重试'**
  String get errorRetry;

  /// No description provided for @btnConfirm.
  ///
  /// In zh, this message translates to:
  /// **'确认'**
  String get btnConfirm;

  /// No description provided for @btnCancel.
  ///
  /// In zh, this message translates to:
  /// **'取消'**
  String get btnCancel;
}

class _AppLocalizationsDelegate
    extends LocalizationsDelegate<AppLocalizations> {
  const _AppLocalizationsDelegate();

  @override
  Future<AppLocalizations> load(Locale locale) {
    return SynchronousFuture<AppLocalizations>(lookupAppLocalizations(locale));
  }

  @override
  bool isSupported(Locale locale) =>
      <String>['en', 'ja', 'zh'].contains(locale.languageCode);

  @override
  bool shouldReload(_AppLocalizationsDelegate old) => false;
}

AppLocalizations lookupAppLocalizations(Locale locale) {
  // Lookup logic when language+country codes are specified.
  switch (locale.languageCode) {
    case 'zh':
      {
        switch (locale.countryCode) {
          case 'TW':
            return AppLocalizationsZhTw();
        }
        break;
      }
  }

  // Lookup logic when only language code is specified.
  switch (locale.languageCode) {
    case 'en':
      return AppLocalizationsEn();
    case 'ja':
      return AppLocalizationsJa();
    case 'zh':
      return AppLocalizationsZh();
  }

  throw FlutterError(
    'AppLocalizations.delegate failed to load unsupported locale "$locale". This is likely '
    'an issue with the localizations generation tool. Please file an issue '
    'on GitHub with a reproducible sample app and the gen-l10n configuration '
    'that was used.',
  );
}
