// ignore: unused_import
import 'package:intl/intl.dart' as intl;
import 'app_localizations.dart';

// ignore_for_file: type=lint

/// The translations for Japanese (`ja`).
class AppLocalizationsJa extends AppLocalizations {
  AppLocalizationsJa([String locale = 'ja']) : super(locale);

  @override
  String get appName => 'FlashTrade';

  @override
  String get navHome => 'ホーム';

  @override
  String get navPortfolio => '資産';

  @override
  String get navTrade => '取引';

  @override
  String get navOrders => '履歴';

  @override
  String get navPerformance => '実績';

  @override
  String get loginTitle => 'FlashTrade';

  @override
  String get loginSubtitle => 'ログイン';

  @override
  String get loginUsername => 'ログイン ID';

  @override
  String get loginPassword => 'パスワード';

  @override
  String get loginRememberUsername => 'ユーザー名を記憶';

  @override
  String get loginButton => 'ログイン';

  @override
  String get loginDemoHint =>
      'ローカルテストでは管理者ユーザー名 ft_x7pL2mK9 と、ローカル環境で設定したパスワードを使用してください。デモ自動入力は削除されました。';

  @override
  String get loginErrorEmpty => 'ユーザー名とパスワードを入力してください';

  @override
  String get loginErrorInvalid => 'ユーザー名またはパスワードが正しくありません';

  @override
  String get loginErrorNetwork => 'ネットワーク接続を確認してください';

  @override
  String get loginErrorFailed => 'ログインに失敗しました';

  @override
  String get homeTitle => 'FlashTrade';

  @override
  String get homeTotalAssets => '総資産評価額';

  @override
  String get homeDailyPnl => '本日評価損益：';

  @override
  String get homeTopPositions => 'ポジション（上位5件）';

  @override
  String get homeNoPosions => 'ポジションがありません';

  @override
  String get homeDailyChart => '日次損益（過去履歴）';

  @override
  String get homeNoChartData => '損益データがありません';

  @override
  String get homeLogout => 'ログアウト';

  @override
  String get logoutServerRevocationUnconfirmed =>
      '端末の認証情報は消去しましたが、サーバー側のセッション失効は確認できませんでした。';

  @override
  String get homeRefresh => '更新';

  @override
  String get networkUnavailable => 'ネットワークに接続されていません。接続して再試行してください。';

  @override
  String get serverConnectionFailed =>
      'サーバーに接続できません。ネットワークを確認するか、管理者にお問い合わせください。';

  @override
  String get serverConnecting => 'サーバーに接続中…';

  @override
  String get marketStreamReconnecting =>
      'リアルタイム相場の接続が切れました。再接続中ですが、他の機能は引き続き利用できます。';

  @override
  String get settingsTitle => '設定';

  @override
  String get settingsClose => '設定を閉じる';

  @override
  String get settingsChangePasswordTitle => 'パスワードを変更';

  @override
  String get settingsPasswordLengthHint =>
      'パスワードは12～100文字（12～36文字を推奨）です。ユーザー名またはログインIDをそのままパスワードにせず、4文字以上の識別子は全体を含めないでください。';

  @override
  String get settingsPasswordContainsIdentity =>
      'ユーザー名またはログインIDをそのままパスワードにせず、4文字以上の識別子は全体を含めないでください。';

  @override
  String get settingsPasswordAdvice =>
      '• 大文字、小文字、数字、記号をそれぞれ含めてください。\n• 12～36文字を推奨します。\n• ユーザー名またはログインIDをそのままパスワードにせず、4文字以上の場合は識別子全体を含めないでください。\n• 氏名、誕生日、電話番号などの個人情報は使用しないでください。';

  @override
  String get settingsCurrentPassword => '現在のパスワード';

  @override
  String get settingsNewPassword => '新しいパスワード';

  @override
  String get settingsConfirmPassword => '新しいパスワード（確認）';

  @override
  String get settingsCurrentPasswordRequired => '現在のパスワードを入力してください。';

  @override
  String get settingsNewPasswordRequired => '新しいパスワードを入力してください。';

  @override
  String get settingsConfirmPasswordRequired => '新しいパスワードを再入力してください。';

  @override
  String get settingsPasswordsDoNotMatch => '新しいパスワードが一致しません。';

  @override
  String get settingsPasswordUnchanged => '新しいパスワードは現在のパスワードと異なるものにしてください。';

  @override
  String get settingsCurrentPasswordIncorrect => '現在のパスワードが正しくありません。';

  @override
  String get settingsPasswordChangeSuccess => 'パスワードを更新しました。';

  @override
  String get settingsPasswordChangeFailed =>
      'パスワードを変更できませんでした。入力内容を確認して再試行してください。';

  @override
  String get settingsPasswordChangeUnconfirmed =>
      'パスワードの変更を確認できませんでした。新しいパスワードでログインをお試しください。';

  @override
  String get settingsSavePassword => '新しいパスワードを保存';

  @override
  String get settingsShowPasswords => 'パスワードを表示';

  @override
  String get settingsHidePasswords => 'パスワードを非表示';

  @override
  String get settingsDisplayNameTitle => 'ユーザー情報';

  @override
  String get settingsBasicProfile => '基本プロフィール';

  @override
  String get settingsDisplayName => 'ユーザー名';

  @override
  String get settingsDisplayNameRequired => 'ユーザー名を入力してください。';

  @override
  String get settingsDisplayNameTooLong => 'ユーザー名は50文字以内で入力してください。';

  @override
  String get settingsSaveDisplayName => 'ユーザー名を保存';

  @override
  String get settingsDisplayNameSuccess => 'ユーザー名を更新しました。';

  @override
  String get settingsDisplayNameFailed => 'ユーザー名を更新できませんでした。再試行してください。';

  @override
  String get settingsProfileLoadFailed => 'プロフィールを読み込めません。接続を確認して再試行してください。';

  @override
  String get settingsProfileSubtitle => 'アカウント情報とセッションの安全性を管理します';

  @override
  String get settingsAccountId => 'アカウント ID';

  @override
  String get settingsTraderAccount => '取引アカウント';

  @override
  String get settingsSessionTitle => 'セッションとセキュリティ';

  @override
  String get settingsSessionDescription => '現在のセッションを確認するか、サインアウトします。';

  @override
  String get settingsCurrentSession => '現在のセッション';

  @override
  String get settingsSessionActive => 'ログイン中';

  @override
  String get settingsLogoutCurrentSession => 'サインアウト';

  @override
  String get settingsProfileLoading => 'アカウント情報を読み込み中…';

  @override
  String get settingsProfileRetry => '再試行';

  @override
  String get notificationsTitle => '通知';

  @override
  String get notificationsRecentHint => '過去7日間の通知のみ表示します。';

  @override
  String get notificationsEmpty => '過去7日間の通知はありません。';

  @override
  String get notificationsLoadFailed => '通知を読み込めません。接続を確認して再試行してください。';

  @override
  String get notificationsRetry => '再試行';

  @override
  String get notificationsRefresh => '通知を更新';

  @override
  String get notificationsClose => '通知を閉じる';

  @override
  String get notificationsRead => '既読';

  @override
  String get notificationsUnread => '未読';

  @override
  String get notificationsMarkRead => '既読にする';

  @override
  String get notificationsMarkAllRead => 'すべて既読にする';

  @override
  String get notificationsActionFailed => '通知状態を更新できません。更新して状態を確認してください。';

  @override
  String get notificationsBrokerUnavailableTitle => 'サービスを一時的に利用できません';

  @override
  String get notificationsBrokerUnavailableContent =>
      '一部の口座サービスを一時的に利用できません。取引結果が未確認の場合は、注文状況を確認し、再送信しないでください。復旧後にお知らせします。';

  @override
  String get notificationsBrokerRecoveredTitle => 'サービスが復旧しました';

  @override
  String get notificationsBrokerRecoveredContent =>
      '対象サービスが再び利用可能になりました。取引結果が未確認の場合は、続行する前に注文状況を確認してください。';

  @override
  String get portfolioTitle => 'ポートフォリオ';

  @override
  String get portfolioTotalValue => '総評価額';

  @override
  String get portfolioUnrealizedPnl => '評価損益';

  @override
  String get portfolioCount => '銘柄数';

  @override
  String get portfolioAvg => '平均';

  @override
  String get portfolioEmpty => 'ポジションがありません';

  @override
  String get performanceTitle => '実績一覧';

  @override
  String get performanceMonth => '月';

  @override
  String get performanceDaily => '日次';

  @override
  String get performanceDate => '日付';

  @override
  String get performanceTotalPnl => '損益合計';

  @override
  String get performanceRealizedPnl => '実現損益';

  @override
  String get performanceMarketValue => '口座時価評価額';

  @override
  String get performanceEmpty => '過去3か月の実績データはありません。';

  @override
  String get performanceLoadFailed => '実績データを読み込めません。後でもう一度お試しください。';

  @override
  String get performanceRefresh => '実績を更新';

  @override
  String get performanceRecentThreeMonths => '直近3か月';

  @override
  String get performanceRecentOneMonth => '直近1か月';

  @override
  String get performanceRecentTwoMonths => '直近2か月';

  @override
  String get performanceDateRange => '日付範囲';

  @override
  String get performanceQuery => '検索';

  @override
  String get performanceReset => 'リセット';

  @override
  String get performancePeriod => '集計期間';

  @override
  String get performanceLatestTotalPnl => '最新の総損益';

  @override
  String get performanceLatestRealizedPnl => '最新の実現損益';

  @override
  String get performanceMonthlyTrend => '月末総損益の推移';

  @override
  String get performanceDailyTrend => '日次総損益の推移';

  @override
  String get performanceSnapshotDays => 'スナップショット日数';

  @override
  String get performanceMonthEndPnl => '期末総損益';

  @override
  String get performanceMonthEndRealizedPnl => '期末実現損益';

  @override
  String get performanceDownloadReport => 'CSVをダウンロード';

  @override
  String get performanceReportDownloaded => '実績CSVをダウンロードしました。';

  @override
  String get performanceDownloadRecentData => '直近3か月のCSVをダウンロード';

  @override
  String get performanceLatestSnapshot => '最新スナップショット';

  @override
  String get performanceSnapshotMetricsNote => '月次の値は各月の最終口座スナップショットです。';

  @override
  String get tradeTitle => '発注';

  @override
  String get tradeSymbol => '銘柄コード';

  @override
  String get tradeSymbolHint => '例: AAPL';

  @override
  String get tradeSide => '売買';

  @override
  String get tradeBuy => '買い';

  @override
  String get tradeSell => '売り';

  @override
  String get tradeOrderType => '注文種別';

  @override
  String get tradeMarket => '成行';

  @override
  String get tradeLimit => '指値';

  @override
  String get tradeQuantity => '数量（株）';

  @override
  String get tradeQuantityHint => '例: 100';

  @override
  String get tradePrice => '価格（¥）';

  @override
  String get tradePriceHint => '例: 150.00';

  @override
  String get tradeSubmitBuy => '買い注文を確定する';

  @override
  String get tradeSubmitSell => '売り注文を確定する';

  @override
  String tradeConfirmTitle(String side) {
    return '$side注文の確認';
  }

  @override
  String tradeConfirmBodyMarket(String side, String symbol, String qty) {
    return '$symbol を $qty株（成行）で$sideますか？';
  }

  @override
  String tradeConfirmBodyLimit(
    String side,
    String symbol,
    String qty,
    String price,
  ) {
    return '$symbol を $qty株 ¥$price で$sideますか？';
  }

  @override
  String get tradeSuccess => '注文が完了しました';

  @override
  String get tradeFailed => '発注に失敗しました';

  @override
  String get tradeCancel => 'キャンセル';

  @override
  String get tradeValidSymbolEmpty => '銘柄コードを入力してください';

  @override
  String get tradeValidSymbolFormat => '英大文字1〜5文字で入力してください';

  @override
  String get tradeValidQtyEmpty => '数量を入力してください';

  @override
  String get tradeValidQtyMin => '1以上の整数を入力してください';

  @override
  String get tradeValidPriceEmpty => '価格を入力してください';

  @override
  String get tradeValidPriceMin => '0より大きい数値を入力してください';

  @override
  String get ordersTitle => '注文履歴';

  @override
  String get ordersTabOrders => '注文一覧';

  @override
  String get ordersTabTrades => '成約履歴';

  @override
  String get ordersFilterAll => '全件';

  @override
  String get ordersFilterPending => '未約定';

  @override
  String get ordersFilterFilled => '約定済';

  @override
  String get ordersEmpty => '注文がありません';

  @override
  String get tradesEmpty => '成約履歴がありません';

  @override
  String get ordersCancelTitle => '注文キャンセル';

  @override
  String get ordersCancelBody => 'この注文をキャンセルしますか？';

  @override
  String get ordersCancelYes => 'キャンセルする';

  @override
  String get ordersCancelNo => 'いいえ';

  @override
  String get ordersCancelSuccess => '注文をキャンセルしました';

  @override
  String get ordersCancelFailed => 'キャンセルに失敗しました';

  @override
  String get ordersFee => '手数料';

  @override
  String get ordersBuy => '買';

  @override
  String get ordersSell => '売';

  @override
  String get statusPending => '未約定';

  @override
  String get statusFilled => '約定済';

  @override
  String get statusCancelled => '取消済';

  @override
  String get statusUnknown => '不明';

  @override
  String get orderTypeMarket => '成行';

  @override
  String get orderTypeLimit => '指値';

  @override
  String get desktopAssetOverview => '資産概要';

  @override
  String get desktopPositions => '保有ポジション';

  @override
  String get closeAllPositionsButton => '全ポジション決済';

  @override
  String get closeAllPositionsHelpTitle => '一括決済について';

  @override
  String get closeAllPositionsHelpContent =>
      '一括決済では、決済対象銘柄の未約定注文も取り消されます。決済プランを確認してから実行してください。';

  @override
  String get closeAllPositionsPreviewTitle => '決済プランの確認';

  @override
  String get closeAllPositionsWarning =>
      '以下は現在のポジションに基づくプランです。確認すると各注文を成行 DAY で送信します。受付は約定を意味しません。結果が未確認の場合は再送信しないでください。';

  @override
  String closeAllPositionsConfirm(int count) {
    return '$count 件の決済注文を送信';
  }

  @override
  String get closeAllPositionsCancel => 'キャンセル';

  @override
  String get closeAllPositionsDismiss => '閉じる';

  @override
  String get closeAllPositionsEffectClose => '決済';

  @override
  String get closeAllPositionsEmpty => '決済可能なポジションはありません';

  @override
  String get closeAllPositionsLoading => '処理中…';

  @override
  String get closeAllPositionsResultTitle => '決済注文の送信結果';

  @override
  String get closeAllPositionsStatusAccepted => '受付済み（約定未確認）';

  @override
  String get closeAllPositionsStatusUnknown => '確認待ち';

  @override
  String get closeAllPositionsStatusNotSubmitted => '未送信';

  @override
  String get closeAllPositionsStatusRejected => '未送信 / 拒否';

  @override
  String get closeAllPositionsPreviewFailed =>
      '完全な決済プレビューを取得できませんでした。注文は送信されていません。';

  @override
  String get closeAllPositionsExecutionUnknown => '送信結果は未確認です。再送信しないでください。';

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
  String get desktopDailyPnl => '日次損益';

  @override
  String get desktopOrderPanel => '注文・成約';

  @override
  String get desktopRefreshAll => '全データ更新';

  @override
  String get desktopPlaceOrder => '発注';

  @override
  String desktopTapToFill(String symbol) {
    return '$symbolで発注';
  }

  @override
  String get desktopSearchStocksHint => '銘柄を検索';

  @override
  String get desktopMarket => '市場';

  @override
  String get desktopBuyingPower => '買付余力';

  @override
  String get desktopCash => 'キャッシュ';

  @override
  String get desktopMarketPreMarket => 'プレマーケット';

  @override
  String get desktopMarketOpen => '取引中';

  @override
  String get desktopMarketAfterHours => '時間外';

  @override
  String get desktopMarketOvernight => '夜間';

  @override
  String get desktopMarketClosed => '休場';

  @override
  String get desktopMarketUnknown => '不明';

  @override
  String get desktopAccountNotBound => '未接続';

  @override
  String get desktopHeaderDataUnavailable => '利用不可';

  @override
  String get desktopWatchList => 'ウォッチリスト';

  @override
  String get desktopSearchWatchListHint => 'ウォッチリストを検索';

  @override
  String get desktopEditWatchlist => '編集';

  @override
  String get desktopLast => '終値';

  @override
  String get desktopChangePercent => '変化率';

  @override
  String get desktopBid => 'ビッド';

  @override
  String get desktopAsk => 'アスク';

  @override
  String get desktopSpread => 'スプレッド';

  @override
  String get desktopVolume => '出来高';

  @override
  String get desktopAvg10D => '10日平均';

  @override
  String get desktopPrevClose => '前日終値';

  @override
  String get desktopPriceChartPlaceholder => '価格チャート';

  @override
  String get desktopAddToWatchlist => 'ウォッチリストに追加';

  @override
  String get desktopAlreadyInWatchlist => 'ウォッチリストに追加済み';

  @override
  String get desktopDayRange => '日中変動';

  @override
  String get desktop52WRange => '52週変動';

  @override
  String get desktopOrderEntry => '発注';

  @override
  String get desktopQty => '数量';

  @override
  String get desktopTif => '有効期限';

  @override
  String get desktopEstimatedAmount => '予定金額';

  @override
  String get desktopPreviewSell => '売却プレビュー';

  @override
  String get desktopPreviewBuy => '買付プレビュー';

  @override
  String get desktopTotalMarketValue => '総時価総額';

  @override
  String get desktopMarketValue => '時価総額';

  @override
  String get desktopOrders => '注文';

  @override
  String get desktopOrderTabWorking => '執行中';

  @override
  String get desktopOrderTabFilled => '約定済';

  @override
  String get desktopOrderTabCancelled => 'キャンセル';

  @override
  String get desktopViewAllOrders => 'すべての注文を表示';

  @override
  String get desktopAccountSummary => 'アカウント概要';

  @override
  String get desktopNetLiquidation => '純資産';

  @override
  String get desktopCashBalance => 'キャッシュ残高';

  @override
  String get desktopYtdPnl => '年初来損益';

  @override
  String desktopDataAsOf(String time) {
    return '$time 時点のデータ';
  }

  @override
  String get desktopConnected => '接続済';

  @override
  String get desktopIndexDataUnavailable => '指数データはありません';

  @override
  String get errorLoadFailed => 'データを取得できませんでした';

  @override
  String get portfolioSnapshotSyncRunning =>
      'バックグラウンドで同期中です。最新の保存済みスナップショットを表示しています';

  @override
  String get portfolioSnapshotSyncFailed => '同期に失敗しました。最新の保存済みスナップショットを表示しています';

  @override
  String portfolioSnapshotSyncFailedAt(Object time) {
    return '同期に失敗しました。$time 時点の最後に成功したスナップショットを表示しています';
  }

  @override
  String get portfolioSnapshotNotSynced => 'アカウントの初回同期を待っています';

  @override
  String portfolioSnapshotUpdatedAt(String time) {
    return 'スナップショット更新日時: $time';
  }

  @override
  String get errorRetry => '再試行';

  @override
  String get btnConfirm => '確認';

  @override
  String get btnCancel => 'キャンセル';
}
