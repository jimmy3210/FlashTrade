// ignore: unused_import
import 'package:intl/intl.dart' as intl;
import 'app_localizations.dart';

// ignore_for_file: type=lint

/// The translations for Chinese (`zh`).
class AppLocalizationsZh extends AppLocalizations {
  AppLocalizationsZh([String locale = 'zh']) : super(locale);

  @override
  String get appName => 'FlashTrade';

  @override
  String get navHome => '首页';

  @override
  String get navPortfolio => '持仓';

  @override
  String get navTrade => '交易';

  @override
  String get navOrders => '订单';

  @override
  String get navPerformance => '业绩';

  @override
  String get loginTitle => 'FlashTrade';

  @override
  String get loginSubtitle => '登录';

  @override
  String get loginUsername => '登录 ID';

  @override
  String get loginPassword => '密码';

  @override
  String get loginRememberUsername => '记住用户名';

  @override
  String get loginButton => '登录';

  @override
  String get loginDemoHint =>
      '本地测试请使用种子管理员用户名 ft_x7pL2mK9，并输入本地环境配置的密码。前端不再提供示例账号自动填充。';

  @override
  String get loginErrorEmpty => '请输入用户名和密码';

  @override
  String get loginErrorInvalid => '用户名或密码错误';

  @override
  String get loginErrorNetwork => '请检查网络连接';

  @override
  String get loginErrorFailed => '登录失败';

  @override
  String get homeTitle => 'FlashTrade';

  @override
  String get homeTotalAssets => '总资产评估额';

  @override
  String get homeDailyPnl => '本日浮动盈亏：';

  @override
  String get homeTopPositions => '持仓（前5名）';

  @override
  String get homeNoPosions => '暂无持仓';

  @override
  String get homeDailyChart => '每日盈亏（历史）';

  @override
  String get homeNoChartData => '暂无盈亏数据';

  @override
  String get homeLogout => '退出登录';

  @override
  String get logoutServerRevocationUnconfirmed => '已清除本机凭证，但服务器会话撤销未确认。';

  @override
  String get homeRefresh => '刷新';

  @override
  String get networkUnavailable => '未检测到网络连接，请连接网络后重试。';

  @override
  String get serverConnectionFailed => '仍无法连接服务器，请检查网络或联系管理员。';

  @override
  String get serverConnecting => '正在连接服务器…';

  @override
  String get marketStreamReconnecting => '实时行情连接中断，正在尝试重连；其他功能仍可继续使用。';

  @override
  String get settingsTitle => '设置';

  @override
  String get settingsClose => '关闭设置';

  @override
  String get settingsChangePasswordTitle => '修改密码';

  @override
  String get settingsPasswordLengthHint =>
      '密码至少 12 位，最多 100 位；推荐 12 至 36 位。不能与用户名或登录 ID 相同，长度至少 4 位的完整用户名或登录 ID 也不能出现在密码中。';

  @override
  String get settingsPasswordContainsIdentity =>
      '密码不能与用户名或登录 ID 相同；长度至少 4 位的完整用户名或登录 ID 不能出现在密码中。';

  @override
  String get settingsPasswordAdvice =>
      '• 至少包含一个大写字母、一个小写字母、一个数字和一个特殊字符。\n• 推荐密码长度为 12 至 36 个字符。\n• 不要直接使用用户名或登录 ID 作为密码；标识符长度至少 4 位时，也不要在密码中包含完整标识符。\n• 不要使用姓名、生日、手机号等个人信息。';

  @override
  String get settingsCurrentPassword => '当前密码';

  @override
  String get settingsNewPassword => '新密码';

  @override
  String get settingsConfirmPassword => '确认新密码';

  @override
  String get settingsCurrentPasswordRequired => '请输入当前密码。';

  @override
  String get settingsNewPasswordRequired => '请输入新密码。';

  @override
  String get settingsConfirmPasswordRequired => '请再次输入新密码。';

  @override
  String get settingsPasswordsDoNotMatch => '两次输入的新密码不一致。';

  @override
  String get settingsPasswordUnchanged => '新密码不能与当前密码相同。';

  @override
  String get settingsCurrentPasswordIncorrect => '当前密码不正确。';

  @override
  String get settingsPasswordChangeSuccess => '密码已修改。';

  @override
  String get settingsPasswordChangeFailed => '密码修改失败，请检查输入后重试。';

  @override
  String get settingsPasswordChangeUnconfirmed => '暂时无法确认密码是否修改成功，请使用新密码尝试登录。';

  @override
  String get settingsSavePassword => '保存新密码';

  @override
  String get settingsShowPasswords => '显示密码';

  @override
  String get settingsHidePasswords => '隐藏密码';

  @override
  String get settingsDisplayNameTitle => '用户信息';

  @override
  String get settingsBasicProfile => '基本资料';

  @override
  String get settingsDisplayName => '用户名';

  @override
  String get settingsDisplayNameRequired => '请输入用户名。';

  @override
  String get settingsDisplayNameTooLong => '用户名最多 50 个字符。';

  @override
  String get settingsSaveDisplayName => '保存用户名';

  @override
  String get settingsDisplayNameSuccess => '用户名已更新。';

  @override
  String get settingsDisplayNameFailed => '用户名更新失败，请重试。';

  @override
  String get settingsProfileLoadFailed => '无法加载用户资料，请检查网络后重试。';

  @override
  String get settingsProfileSubtitle => '管理您的账户基础信息与会话安全';

  @override
  String get settingsAccountId => '账户 ID';

  @override
  String get settingsTraderAccount => '交易账户';

  @override
  String get settingsSessionTitle => '会话与安全';

  @override
  String get settingsSessionDescription => '查看当前会话状态，或退出当前登录。';

  @override
  String get settingsCurrentSession => '当前会话';

  @override
  String get settingsSessionActive => '已登录';

  @override
  String get settingsLogoutCurrentSession => '退出登录';

  @override
  String get settingsProfileLoading => '正在加载用户信息…';

  @override
  String get settingsProfileRetry => '重试';

  @override
  String get notificationsTitle => '消息通知';

  @override
  String get notificationsRecentHint => '仅显示最近 7 天的通知。';

  @override
  String get notificationsEmpty => '最近 7 天没有通知。';

  @override
  String get notificationsLoadFailed => '通知加载失败，请检查连接后重试。';

  @override
  String get notificationsRetry => '重试';

  @override
  String get notificationsRefresh => '刷新通知';

  @override
  String get notificationsClose => '关闭通知';

  @override
  String get notificationsRead => '已读';

  @override
  String get notificationsUnread => '未读';

  @override
  String get notificationsMarkRead => '标记已读';

  @override
  String get notificationsMarkAllRead => '全部标记已读';

  @override
  String get notificationsActionFailed => '更新通知状态失败，请刷新后确认。';

  @override
  String get notificationsBrokerUnavailableTitle => '服务暂时不可用';

  @override
  String get notificationsBrokerUnavailableContent =>
      '部分账户服务暂时不可用。如交易结果未确认，请先核对订单状态，勿重复提交。服务恢复后会再通知。';

  @override
  String get notificationsBrokerRecoveredTitle => '服务已恢复';

  @override
  String get notificationsBrokerRecoveredContent =>
      '相关服务已恢复。如此前交易结果未确认，请先核对订单状态，再继续操作。';

  @override
  String get portfolioTitle => '持仓';

  @override
  String get portfolioTotalValue => '总评估额';

  @override
  String get portfolioUnrealizedPnl => '浮动盈亏';

  @override
  String get portfolioCount => '持仓数';

  @override
  String get portfolioAvg => '均价';

  @override
  String get portfolioEmpty => '暂无持仓';

  @override
  String get performanceTitle => '业绩查询';

  @override
  String get performanceMonth => '月份';

  @override
  String get performanceDaily => '每日';

  @override
  String get performanceDate => '日期';

  @override
  String get performanceTotalPnl => '总盈亏';

  @override
  String get performanceRealizedPnl => '已实现盈亏';

  @override
  String get performanceMarketValue => '账户市值';

  @override
  String get performanceEmpty => '最近三个月暂无业绩数据。';

  @override
  String get performanceLoadFailed => '业绩数据加载失败，请稍后重试。';

  @override
  String get performanceRefresh => '刷新业绩';

  @override
  String get performanceRecentThreeMonths => '最近3个月';

  @override
  String get performanceRecentOneMonth => '最近1个月';

  @override
  String get performanceRecentTwoMonths => '最近2个月';

  @override
  String get performanceDateRange => '按日期范围';

  @override
  String get performanceQuery => '查询';

  @override
  String get performanceReset => '重置';

  @override
  String get performancePeriod => '统计时间';

  @override
  String get performanceLatestTotalPnl => '最新总盈亏';

  @override
  String get performanceLatestRealizedPnl => '最新已实现盈亏';

  @override
  String get performanceMonthlyTrend => '月末总盈亏走势';

  @override
  String get performanceDailyTrend => '每日总盈亏走势';

  @override
  String get performanceSnapshotDays => '快照天数';

  @override
  String get performanceMonthEndPnl => '期末总盈亏';

  @override
  String get performanceMonthEndRealizedPnl => '期末已实现盈亏';

  @override
  String get performanceDownloadReport => '下载 CSV';

  @override
  String get performanceReportDownloaded => '业绩 CSV 已下载。';

  @override
  String get performanceDownloadRecentData => '下载最近3个月 CSV';

  @override
  String get performanceLatestSnapshot => '最新快照';

  @override
  String get performanceSnapshotMetricsNote => '月度数据展示各月最后一条账户快照。';

  @override
  String get tradeTitle => '下单';

  @override
  String get tradeSymbol => '股票代码';

  @override
  String get tradeSymbolHint => '例：AAPL';

  @override
  String get tradeSide => '买卖方向';

  @override
  String get tradeBuy => '买入';

  @override
  String get tradeSell => '卖出';

  @override
  String get tradeOrderType => '订单类型';

  @override
  String get tradeMarket => '市价';

  @override
  String get tradeLimit => '限价';

  @override
  String get tradeQuantity => '数量（股）';

  @override
  String get tradeQuantityHint => '例：100';

  @override
  String get tradePrice => '价格（¥）';

  @override
  String get tradePriceHint => '例：150.00';

  @override
  String get tradeSubmitBuy => '确认买入';

  @override
  String get tradeSubmitSell => '确认卖出';

  @override
  String tradeConfirmTitle(String side) {
    return '$side订单确认';
  }

  @override
  String tradeConfirmBodyMarket(String side, String symbol, String qty) {
    return '确认以$side $symbol $qty股（市价）？';
  }

  @override
  String tradeConfirmBodyLimit(
    String side,
    String symbol,
    String qty,
    String price,
  ) {
    return '确认以$side $symbol $qty股 ¥$price（限价）？';
  }

  @override
  String get tradeSuccess => '下单成功';

  @override
  String get tradeFailed => '下单失败';

  @override
  String get tradeCancel => '取消';

  @override
  String get tradeValidSymbolEmpty => '请输入股票代码';

  @override
  String get tradeValidSymbolFormat => '请输入1~5位英文大写字母';

  @override
  String get tradeValidQtyEmpty => '请输入数量';

  @override
  String get tradeValidQtyMin => '请输入大于0的整数';

  @override
  String get tradeValidPriceEmpty => '请输入价格';

  @override
  String get tradeValidPriceMin => '请输入大于0的数值';

  @override
  String get ordersTitle => '订单记录';

  @override
  String get ordersTabOrders => '委托列表';

  @override
  String get ordersTabTrades => '成交记录';

  @override
  String get ordersFilterAll => '全部';

  @override
  String get ordersFilterPending => '待成交';

  @override
  String get ordersFilterFilled => '已成交';

  @override
  String get ordersEmpty => '暂无订单';

  @override
  String get tradesEmpty => '暂无成交记录';

  @override
  String get ordersCancelTitle => '取消订单';

  @override
  String get ordersCancelBody => '确认要取消此订单吗？';

  @override
  String get ordersCancelYes => '确认取消';

  @override
  String get ordersCancelNo => '不取消';

  @override
  String get ordersCancelSuccess => '订单已取消';

  @override
  String get ordersCancelFailed => '取消失败';

  @override
  String get ordersFee => '手续费';

  @override
  String get ordersBuy => '买';

  @override
  String get ordersSell => '卖';

  @override
  String get statusPending => '待成交';

  @override
  String get statusFilled => '已成交';

  @override
  String get statusCancelled => '已取消';

  @override
  String get statusUnknown => '未知';

  @override
  String get orderTypeMarket => '市价';

  @override
  String get orderTypeLimit => '限价';

  @override
  String get desktopAssetOverview => '资产概览';

  @override
  String get desktopPositions => '持仓';

  @override
  String get closeAllPositionsButton => '一键平仓';

  @override
  String get closeAllPositionsHelpTitle => '一键平仓说明';

  @override
  String get closeAllPositionsHelpContent =>
      '一键平仓时，会同时撤销相关标的的未成交订单。请核对平仓计划后再确认。';

  @override
  String get closeAllPositionsPreviewTitle => '确认平仓计划';

  @override
  String get closeAllPositionsWarning =>
      '以下计划基于当前持仓，确认后将按市价 DAY 逐笔提交。提交受理不代表已成交；若结果未确认，请勿重复提交。';

  @override
  String closeAllPositionsConfirm(int count) {
    return '确认提交 $count 笔平仓订单';
  }

  @override
  String get closeAllPositionsCancel => '取消';

  @override
  String get closeAllPositionsDismiss => '关闭';

  @override
  String get closeAllPositionsEffectClose => '平仓';

  @override
  String get closeAllPositionsEmpty => '当前没有可平持仓';

  @override
  String get closeAllPositionsLoading => '处理中…';

  @override
  String get closeAllPositionsResultTitle => '平仓订单提交结果';

  @override
  String get closeAllPositionsStatusAccepted => '已受理（未确认成交）';

  @override
  String get closeAllPositionsStatusUnknown => '等待订单确认结果';

  @override
  String get closeAllPositionsStatusNotSubmitted => '未提交';

  @override
  String get closeAllPositionsStatusRejected => '未提交/已拒绝';

  @override
  String get closeAllPositionsPreviewFailed => '无法获取完整的平仓预览，未提交订单。';

  @override
  String get closeAllPositionsExecutionUnknown => '提交结果尚未确认，请勿重复提交。';

  @override
  String closeAllPositionsOrderLine(
    String symbol,
    String positionEffect,
    String side,
    int quantity,
    String orderType,
    String timeInForce,
  ) {
    return '$symbol · $positionEffect $side $quantity · $orderType / $timeInForce';
  }

  @override
  String get desktopDailyPnl => '每日盈亏';

  @override
  String get desktopOrderPanel => '委托/成交';

  @override
  String get desktopRefreshAll => '刷新全部数据';

  @override
  String get desktopPlaceOrder => '下单';

  @override
  String desktopTapToFill(String symbol) {
    return '$symbol 下单';
  }

  @override
  String get desktopSearchStocksHint => '搜索股票代码';

  @override
  String get desktopMarket => '市场';

  @override
  String get desktopBuyingPower => '购买力';

  @override
  String get desktopCash => '现金';

  @override
  String get desktopMarketPreMarket => '盘前';

  @override
  String get desktopMarketOpen => '盘中';

  @override
  String get desktopMarketAfterHours => '盘后';

  @override
  String get desktopMarketOvernight => '夜盘';

  @override
  String get desktopMarketClosed => '休市';

  @override
  String get desktopMarketUnknown => '未知';

  @override
  String get desktopAccountNotBound => '未绑定';

  @override
  String get desktopHeaderDataUnavailable => '不可用';

  @override
  String get desktopWatchList => '自选股';

  @override
  String get desktopSearchWatchListHint => '搜索自选股';

  @override
  String get desktopEditWatchlist => '编辑';

  @override
  String get desktopLast => '最新价';

  @override
  String get desktopChangePercent => '涨跌幅';

  @override
  String get desktopBid => '买价';

  @override
  String get desktopAsk => '卖价';

  @override
  String get desktopSpread => '点差';

  @override
  String get desktopVolume => '成交量';

  @override
  String get desktopAvg10D => '10日均价';

  @override
  String get desktopPrevClose => '前收价';

  @override
  String get desktopPriceChartPlaceholder => '价格走势图';

  @override
  String get desktopAddToWatchlist => '添加到自选股';

  @override
  String get desktopAlreadyInWatchlist => '已在自选股中';

  @override
  String get desktopDayRange => '日内波动';

  @override
  String get desktop52WRange => '52周波动';

  @override
  String get desktopOrderEntry => '下单';

  @override
  String get desktopQty => '数量';

  @override
  String get desktopTif => '时效';

  @override
  String get desktopEstimatedAmount => '估计金额';

  @override
  String get desktopPreviewSell => '预览卖出';

  @override
  String get desktopPreviewBuy => '预览买入';

  @override
  String get desktopTotalMarketValue => '总市值';

  @override
  String get desktopMarketValue => '市值';

  @override
  String get desktopOrders => '订单';

  @override
  String get desktopOrderTabWorking => '未成交';

  @override
  String get desktopOrderTabFilled => '已成交';

  @override
  String get desktopOrderTabCancelled => '已取消';

  @override
  String get desktopViewAllOrders => '查看全部订单';

  @override
  String get desktopAccountSummary => '账户摘要';

  @override
  String get desktopNetLiquidation => '净清算值';

  @override
  String get desktopCashBalance => '现金余额';

  @override
  String get desktopYtdPnl => '今年盈亏';

  @override
  String desktopDataAsOf(String time) {
    return '数据更新时间：$time';
  }

  @override
  String get desktopConnected => '已连接';

  @override
  String get desktopIndexDataUnavailable => '指数行情暂无数据';

  @override
  String get errorLoadFailed => '数据加载失败';

  @override
  String get portfolioSnapshotSyncRunning => '后台同步中；当前显示最近一次保存的快照';

  @override
  String get portfolioSnapshotSyncFailed => '同步失败；当前显示最近一次保存的快照';

  @override
  String portfolioSnapshotSyncFailedAt(Object time) {
    return '同步失败；当前显示最近成功快照（$time）';
  }

  @override
  String get portfolioSnapshotNotSynced => '正在等待账户首次同步';

  @override
  String portfolioSnapshotUpdatedAt(String time) {
    return '快照更新时间：$time';
  }

  @override
  String get errorRetry => '重试';

  @override
  String get btnConfirm => '确认';

  @override
  String get btnCancel => '取消';
}

/// The translations for Chinese, as used in Taiwan (`zh_TW`).
class AppLocalizationsZhTw extends AppLocalizationsZh {
  AppLocalizationsZhTw() : super('zh_TW');

  @override
  String get appName => 'FlashTrade';

  @override
  String get navHome => '首頁';

  @override
  String get navPortfolio => '持倉';

  @override
  String get navTrade => '交易';

  @override
  String get navOrders => '訂單';

  @override
  String get navPerformance => '業績';

  @override
  String get loginTitle => 'FlashTrade';

  @override
  String get loginSubtitle => '登入';

  @override
  String get loginUsername => '登入 ID';

  @override
  String get loginPassword => '密碼';

  @override
  String get loginRememberUsername => '記住使用者名稱';

  @override
  String get loginButton => '登入';

  @override
  String get loginDemoHint =>
      '本地測試請使用種子管理員使用者名稱 ft_x7pL2mK9，並輸入本機環境設定的密碼。前端不再提供示例帳號自動填充。';

  @override
  String get loginErrorEmpty => '請輸入使用者名稱和密碼';

  @override
  String get loginErrorInvalid => '使用者名稱或密碼錯誤';

  @override
  String get loginErrorNetwork => '請檢查網路連線';

  @override
  String get loginErrorFailed => '登入失敗';

  @override
  String get homeTitle => 'FlashTrade';

  @override
  String get homeTotalAssets => '總資產評估額';

  @override
  String get homeDailyPnl => '本日浮動損益：';

  @override
  String get homeTopPositions => '持倉（前5名）';

  @override
  String get homeNoPosions => '暫無持倉';

  @override
  String get homeDailyChart => '每日損益（歷史）';

  @override
  String get homeNoChartData => '暫無損益資料';

  @override
  String get homeLogout => '登出';

  @override
  String get logoutServerRevocationUnconfirmed => '已清除本機憑證，但伺服器工作階段撤銷未確認。';

  @override
  String get homeRefresh => '重新整理';

  @override
  String get networkUnavailable => '未偵測到網路連線，請連線後重試。';

  @override
  String get serverConnectionFailed => '仍無法連線伺服器，請檢查網路或聯絡管理員。';

  @override
  String get serverConnecting => '正在連線伺服器…';

  @override
  String get marketStreamReconnecting => '即時行情連線中斷，正在嘗試重新連線；其他功能仍可繼續使用。';

  @override
  String get settingsTitle => '設定';

  @override
  String get settingsClose => '關閉設定';

  @override
  String get settingsChangePasswordTitle => '修改密碼';

  @override
  String get settingsPasswordLengthHint =>
      '密碼至少 12 位，最多 100 位；建議 12 至 36 位。不得與使用者名稱或登入 ID 相同，長度至少 4 位的完整使用者名稱或登入 ID 也不能出現在密碼中。';

  @override
  String get settingsPasswordContainsIdentity =>
      '密碼不得與使用者名稱或登入 ID 相同；長度至少 4 位的完整使用者名稱或登入 ID 不得出現在密碼中。';

  @override
  String get settingsPasswordAdvice =>
      '• 至少包含一個大寫字母、一個小寫字母、一個數字和一個特殊字元。\n• 建議密碼長度為 12 至 36 個字元。\n• 不要直接使用使用者名稱或登入 ID 作為密碼；識別碼長度至少 4 位時，也不要在密碼中包含完整識別碼。\n• 不要使用姓名、生日、手機號碼等個人資訊。';

  @override
  String get settingsCurrentPassword => '目前密碼';

  @override
  String get settingsNewPassword => '新密碼';

  @override
  String get settingsConfirmPassword => '確認新密碼';

  @override
  String get settingsCurrentPasswordRequired => '請輸入目前密碼。';

  @override
  String get settingsNewPasswordRequired => '請輸入新密碼。';

  @override
  String get settingsConfirmPasswordRequired => '請再次輸入新密碼。';

  @override
  String get settingsPasswordsDoNotMatch => '兩次輸入的新密碼不一致。';

  @override
  String get settingsPasswordUnchanged => '新密碼不能與目前密碼相同。';

  @override
  String get settingsCurrentPasswordIncorrect => '目前密碼不正確。';

  @override
  String get settingsPasswordChangeSuccess => '密碼已修改。';

  @override
  String get settingsPasswordChangeFailed => '密碼修改失敗，請檢查輸入後重試。';

  @override
  String get settingsPasswordChangeUnconfirmed => '暫時無法確認密碼是否修改成功，請使用新密碼嘗試登入。';

  @override
  String get settingsSavePassword => '儲存新密碼';

  @override
  String get settingsShowPasswords => '顯示密碼';

  @override
  String get settingsHidePasswords => '隱藏密碼';

  @override
  String get settingsDisplayNameTitle => '使用者資訊';

  @override
  String get settingsBasicProfile => '基本資料';

  @override
  String get settingsDisplayName => '使用者名稱';

  @override
  String get settingsDisplayNameRequired => '請輸入使用者名稱。';

  @override
  String get settingsDisplayNameTooLong => '使用者名稱最多 50 個字元。';

  @override
  String get settingsSaveDisplayName => '儲存使用者名稱';

  @override
  String get settingsDisplayNameSuccess => '使用者名稱已更新。';

  @override
  String get settingsDisplayNameFailed => '使用者名稱更新失敗，請重試。';

  @override
  String get settingsProfileLoadFailed => '無法載入使用者資料，請檢查網路後重試。';

  @override
  String get settingsProfileSubtitle => '管理您的帳戶基本資訊與工作階段安全';

  @override
  String get settingsAccountId => '帳戶 ID';

  @override
  String get settingsTraderAccount => '交易帳戶';

  @override
  String get settingsSessionTitle => '工作階段與安全';

  @override
  String get settingsSessionDescription => '查看目前工作階段狀態，或登出目前帳戶。';

  @override
  String get settingsCurrentSession => '目前工作階段';

  @override
  String get settingsSessionActive => '已登入';

  @override
  String get settingsLogoutCurrentSession => '登出';

  @override
  String get settingsProfileLoading => '正在載入帳戶資訊…';

  @override
  String get settingsProfileRetry => '重試';

  @override
  String get notificationsTitle => '訊息通知';

  @override
  String get notificationsRecentHint => '僅顯示最近 7 天的通知。';

  @override
  String get notificationsEmpty => '最近 7 天沒有通知。';

  @override
  String get notificationsLoadFailed => '通知載入失敗，請檢查連線後重試。';

  @override
  String get notificationsRetry => '重試';

  @override
  String get notificationsRefresh => '重新整理通知';

  @override
  String get notificationsClose => '關閉通知';

  @override
  String get notificationsRead => '已讀';

  @override
  String get notificationsUnread => '未讀';

  @override
  String get notificationsMarkRead => '標記已讀';

  @override
  String get notificationsMarkAllRead => '全部標記已讀';

  @override
  String get notificationsActionFailed => '更新通知狀態失敗，請重新整理後確認。';

  @override
  String get notificationsBrokerUnavailableTitle => '服務暫時無法使用';

  @override
  String get notificationsBrokerUnavailableContent =>
      '部分帳戶服務暫時無法使用。如交易結果尚未確認，請先核對訂單狀態，勿重複提交。服務恢復後會再通知。';

  @override
  String get notificationsBrokerRecoveredTitle => '服務已恢復';

  @override
  String get notificationsBrokerRecoveredContent =>
      '相關服務已恢復。如先前交易結果尚未確認，請先核對訂單狀態，再繼續操作。';

  @override
  String get portfolioTitle => '持倉';

  @override
  String get portfolioTotalValue => '總評估額';

  @override
  String get portfolioUnrealizedPnl => '浮動損益';

  @override
  String get portfolioCount => '持倉數';

  @override
  String get portfolioAvg => '均價';

  @override
  String get portfolioEmpty => '暫無持倉';

  @override
  String get performanceTitle => '業績查詢';

  @override
  String get performanceMonth => '月份';

  @override
  String get performanceDaily => '每日';

  @override
  String get performanceDate => '日期';

  @override
  String get performanceTotalPnl => '總盈虧';

  @override
  String get performanceRealizedPnl => '已實現盈虧';

  @override
  String get performanceMarketValue => '帳戶市值';

  @override
  String get performanceEmpty => '最近三個月暫無業績資料。';

  @override
  String get performanceLoadFailed => '業績資料載入失敗，請稍後重試。';

  @override
  String get performanceRefresh => '刷新業績';

  @override
  String get performanceRecentThreeMonths => '最近3個月';

  @override
  String get performanceRecentOneMonth => '最近1個月';

  @override
  String get performanceRecentTwoMonths => '最近2個月';

  @override
  String get performanceDateRange => '按日期範圍';

  @override
  String get performanceQuery => '查詢';

  @override
  String get performanceReset => '重置';

  @override
  String get performancePeriod => '統計時間';

  @override
  String get performanceLatestTotalPnl => '最新總盈虧';

  @override
  String get performanceLatestRealizedPnl => '最新已實現盈虧';

  @override
  String get performanceMonthlyTrend => '月末總盈虧走勢';

  @override
  String get performanceDailyTrend => '每日總盈虧走勢';

  @override
  String get performanceSnapshotDays => '快照天數';

  @override
  String get performanceMonthEndPnl => '期末總盈虧';

  @override
  String get performanceMonthEndRealizedPnl => '期末已實現盈虧';

  @override
  String get performanceDownloadReport => '下載 CSV';

  @override
  String get performanceReportDownloaded => '業績 CSV 已下載。';

  @override
  String get performanceDownloadRecentData => '下載最近3個月 CSV';

  @override
  String get performanceLatestSnapshot => '最新快照';

  @override
  String get performanceSnapshotMetricsNote => '每月資料顯示該月最後一筆帳戶快照。';

  @override
  String get tradeTitle => '下單';

  @override
  String get tradeSymbol => '股票代碼';

  @override
  String get tradeSymbolHint => '例：AAPL';

  @override
  String get tradeSide => '買賣方向';

  @override
  String get tradeBuy => '買入';

  @override
  String get tradeSell => '賣出';

  @override
  String get tradeOrderType => '訂單類型';

  @override
  String get tradeMarket => '市價';

  @override
  String get tradeLimit => '限價';

  @override
  String get tradeQuantity => '數量（股）';

  @override
  String get tradeQuantityHint => '例：100';

  @override
  String get tradePrice => '價格（¥）';

  @override
  String get tradePriceHint => '例：150.00';

  @override
  String get tradeSubmitBuy => '確認買入';

  @override
  String get tradeSubmitSell => '確認賣出';

  @override
  String tradeConfirmTitle(String side) {
    return '$side訂單確認';
  }

  @override
  String tradeConfirmBodyMarket(String side, String symbol, String qty) {
    return '確認以$side $symbol $qty股（市價）？';
  }

  @override
  String tradeConfirmBodyLimit(
    String side,
    String symbol,
    String qty,
    String price,
  ) {
    return '確認以$side $symbol $qty股 ¥$price（限價）？';
  }

  @override
  String get tradeSuccess => '下單成功';

  @override
  String get tradeFailed => '下單失敗';

  @override
  String get tradeCancel => '取消';

  @override
  String get tradeValidSymbolEmpty => '請輸入股票代碼';

  @override
  String get tradeValidSymbolFormat => '請輸入1~5位英文大寫字母';

  @override
  String get tradeValidQtyEmpty => '請輸入數量';

  @override
  String get tradeValidQtyMin => '請輸入大於0的整數';

  @override
  String get tradeValidPriceEmpty => '請輸入價格';

  @override
  String get tradeValidPriceMin => '請輸入大於0的數值';

  @override
  String get ordersTitle => '訂單記錄';

  @override
  String get ordersTabOrders => '委託列表';

  @override
  String get ordersTabTrades => '成交記錄';

  @override
  String get ordersFilterAll => '全部';

  @override
  String get ordersFilterPending => '待成交';

  @override
  String get ordersFilterFilled => '已成交';

  @override
  String get ordersEmpty => '暫無訂單';

  @override
  String get tradesEmpty => '暫無成交記錄';

  @override
  String get ordersCancelTitle => '取消訂單';

  @override
  String get ordersCancelBody => '確認要取消此訂單嗎？';

  @override
  String get ordersCancelYes => '確認取消';

  @override
  String get ordersCancelNo => '不取消';

  @override
  String get ordersCancelSuccess => '訂單已取消';

  @override
  String get ordersCancelFailed => '取消失敗';

  @override
  String get ordersFee => '手續費';

  @override
  String get ordersBuy => '買';

  @override
  String get ordersSell => '賣';

  @override
  String get statusPending => '待成交';

  @override
  String get statusFilled => '已成交';

  @override
  String get statusCancelled => '已取消';

  @override
  String get statusUnknown => '未知';

  @override
  String get orderTypeMarket => '市價';

  @override
  String get orderTypeLimit => '限價';

  @override
  String get desktopAssetOverview => '資產概覽';

  @override
  String get desktopPositions => '持倉';

  @override
  String get closeAllPositionsButton => '一鍵平倉';

  @override
  String get closeAllPositionsHelpTitle => '一鍵平倉說明';

  @override
  String get closeAllPositionsHelpContent =>
      '一鍵平倉時，也會撤銷相關標的的未成交委託。請核對平倉計畫後再確認。';

  @override
  String get closeAllPositionsPreviewTitle => '確認平倉計畫';

  @override
  String get closeAllPositionsWarning =>
      '以下計畫依據目前持倉，確認後將以市價 DAY 逐筆提交。提交受理不代表已成交；若結果未確認，請勿重複提交。';

  @override
  String closeAllPositionsConfirm(int count) {
    return '確認提交 $count 筆平倉訂單';
  }

  @override
  String get closeAllPositionsCancel => '取消';

  @override
  String get closeAllPositionsDismiss => '關閉';

  @override
  String get closeAllPositionsEffectClose => '平倉';

  @override
  String get closeAllPositionsEmpty => '目前沒有可平倉持倉';

  @override
  String get closeAllPositionsLoading => '處理中…';

  @override
  String get closeAllPositionsResultTitle => '平倉訂單提交結果';

  @override
  String get closeAllPositionsStatusAccepted => '已受理（未確認成交）';

  @override
  String get closeAllPositionsStatusUnknown => '等待訂單確認結果';

  @override
  String get closeAllPositionsStatusNotSubmitted => '未提交';

  @override
  String get closeAllPositionsStatusRejected => '未提交/已拒絕';

  @override
  String get closeAllPositionsPreviewFailed => '無法取得完整的平倉預覽，未提交訂單。';

  @override
  String get closeAllPositionsExecutionUnknown => '提交結果尚未確認，請勿重複提交。';

  @override
  String closeAllPositionsOrderLine(
    String symbol,
    String positionEffect,
    String side,
    int quantity,
    String orderType,
    String timeInForce,
  ) {
    return '$symbol · $positionEffect $side $quantity · $orderType / $timeInForce';
  }

  @override
  String get desktopDailyPnl => '每日損益';

  @override
  String get desktopOrderPanel => '委託/成交';

  @override
  String get desktopRefreshAll => '重新整理全部資料';

  @override
  String get desktopPlaceOrder => '下單';

  @override
  String desktopTapToFill(String symbol) {
    return '$symbol 下單';
  }

  @override
  String get desktopSearchStocksHint => '搜尋股票代碼';

  @override
  String get desktopMarket => '市場';

  @override
  String get desktopBuyingPower => '購買力';

  @override
  String get desktopCash => '現金';

  @override
  String get desktopMarketPreMarket => '盤前';

  @override
  String get desktopMarketOpen => '盤中';

  @override
  String get desktopMarketAfterHours => '盤後';

  @override
  String get desktopMarketOvernight => '夜盤';

  @override
  String get desktopMarketClosed => '休市';

  @override
  String get desktopMarketUnknown => '未知';

  @override
  String get desktopAccountNotBound => '未綁定';

  @override
  String get desktopHeaderDataUnavailable => '無法使用';

  @override
  String get desktopWatchList => '自選股';

  @override
  String get desktopSearchWatchListHint => '搜尋自選股';

  @override
  String get desktopEditWatchlist => '編輯';

  @override
  String get desktopLast => '最新價';

  @override
  String get desktopChangePercent => '漲跌幅';

  @override
  String get desktopBid => '買價';

  @override
  String get desktopAsk => '賣價';

  @override
  String get desktopSpread => '點差';

  @override
  String get desktopVolume => '成交量';

  @override
  String get desktopAvg10D => '10日均價';

  @override
  String get desktopPrevClose => '前收價';

  @override
  String get desktopPriceChartPlaceholder => '價格走勢圖';

  @override
  String get desktopDayRange => '日內波動';

  @override
  String get desktop52WRange => '52周波動';

  @override
  String get desktopOrderEntry => '下單';

  @override
  String get desktopQty => '數量';

  @override
  String get desktopTif => '時效';

  @override
  String get desktopEstimatedAmount => '估計金額';

  @override
  String get desktopPreviewSell => '預覽賣出';

  @override
  String get desktopPreviewBuy => '預覽買入';

  @override
  String get desktopTotalMarketValue => '總市值';

  @override
  String get desktopMarketValue => '市值';

  @override
  String get desktopOrders => '訂單';

  @override
  String get desktopOrderTabWorking => '未成交';

  @override
  String get desktopOrderTabFilled => '已成交';

  @override
  String get desktopOrderTabCancelled => '已取消';

  @override
  String get desktopViewAllOrders => '查看全部訂單';

  @override
  String get desktopAccountSummary => '帳戶摘要';

  @override
  String get desktopNetLiquidation => '淨清算值';

  @override
  String get desktopCashBalance => '現金餘額';

  @override
  String get desktopYtdPnl => '今年損益';

  @override
  String desktopDataAsOf(String time) {
    return '資料更新時間：$time';
  }

  @override
  String get desktopConnected => '已連接';

  @override
  String get desktopIndexDataUnavailable => '指數行情暫無資料';

  @override
  String get errorLoadFailed => '資料載入失敗';

  @override
  String get portfolioSnapshotSyncRunning => '背景同步中；目前顯示最近一次儲存的快照';

  @override
  String get portfolioSnapshotSyncFailed => '同步失敗；目前顯示最近一次儲存的快照';

  @override
  String portfolioSnapshotSyncFailedAt(Object time) {
    return '同步失敗；目前顯示最近成功快照（$time）';
  }

  @override
  String get portfolioSnapshotNotSynced => '正在等待帳戶首次同步';

  @override
  String portfolioSnapshotUpdatedAt(String time) {
    return '快照更新時間：$time';
  }

  @override
  String get errorRetry => '重試';

  @override
  String get btnConfirm => '確認';

  @override
  String get btnCancel => '取消';
}
