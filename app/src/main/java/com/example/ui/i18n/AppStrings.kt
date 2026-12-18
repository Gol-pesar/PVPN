package com.example.ui.i18n

import androidx.compose.runtime.Immutable
import com.example.model.AppColorTheme
import com.example.model.AppLang

@Immutable
interface AppStrings {
    val brandTitle: String
    val brandSubtitle: String
    val navHome: String
    val navConfigs: String
    val navSignup: String
    val navSettings: String
    val navLogs: String
    val navGuide: String
    val statusDisconnected: String
    val statusConnecting: String
    val statusConnected: String
    val statusError: String
    val connectAction: String
    val disconnectAction: String
    val cancelConnectAction: String
    val tapToConnect: String
    val tapToDisconnect: String
    val connectingHint: String
    val modeFullVpn: String
    val modeSocksOnly: String
    val downloadLabel: String
    val uploadLabel: String
    val pingLabel: String
    val testPingAction: String
    val testingPing: String
    val realDelayLabel: String
    val testRealDelayAction: String
    val testAllRealDelayAction: String
    val testingDelay: String
    val delayFailed: String
    val cleanIpToggleTitle: String
    val cleanIpSlowHint: String
    val geoLocationTitle: String
    val geoTesting: String
    val geoTapToTest: String
    val geoFailed: String
    val geoTestButtonDesc: String
    val geoCachedTag: String
    val geoPrimaryLabel: String
    val geoCloudflareLabel: String
    val geoArrowDesc: String
    val geoUnavailable: String
    val protocolLabel: String
    val protocolName: String
    val protocolAmir2Name: String
    val protocolAmir21Name: String
    val protocolAmir4Name: String
    val protocolRftp1Name: String
    val protocolSelectorTitle: String
    val secretHint: String
    val proxyDomainHint: String
    val proxyIpHint: String
    val pickProxyIpAction: String
    val nat64SelectorTitle: String
    val nat64DisabledLabel: String
    val nat64ActiveLabel: String
    val nat64CustomHint: String
    val nat64WorkerNote: String
    val amir2ProxyPickerTitle: String
    val amir2ScanDomainAction: String
    val amir2ScanningIps: String
    val amir2TestingLatency: String
    val amir2NoProxyDirect: String
    val amir2NoIpsFound: String
    val amir2SelectCountryHint: String
    val amir2SelectIpHint: String
    val amir2BackToCountries: String
    val amir2ActiveProxyLabel: String
    val amir2IpsCountLabel: String
    val amir2TimeoutLabel: String
    val colorThemeButtonDesc: String
    val colorThemeDialogTitle: String
    val appearanceModeTitle: String
    val colorPaletteTitle: String
    val themeModeSystem: String
    val themeModeLight: String
    val themeModeDark: String
    val themePumpkinName: String
    val themeEmeraldName: String
    val themeCobaltName: String
    val themeCrimsonName: String
    val themeAmethystName: String
    val closeAction: String
    val themeSystemDesc: String
    val themeDarkDesc: String
    val themeLightDesc: String
    val activeTunnelsLabel: String
    val activeConfigLabel: String
    val openConfigsAction: String
    val telegramProxyAction: String
    val socksEndpointLabel: String
    val batteryTitle: String
    val batteryBody: String
    val batteryButton: String
    val configsTitle: String
    val addManualAction: String
    val importClipboardAction: String
    val scanQrAction: String
    val noConfigTitle: String
    val noConfigBody: String
    val copyLinkAction: String
    val shareQrAction: String
    val editAction: String
    val deleteAction: String
    val profileNameHint: String
    val uuidHint: String
    val workerUrlHint: String
    val cleanIpHint: String
    val useCleanIpLabel: String
    val socksPortHint: String
    val saveAction: String
    val cancelAction: String
    val perAppTitle: String
    val perAppSelfBypassHint: String
    val perAppAll: String
    val perAppBypass: String
    val perAppOnly: String
    val searchAppsHint: String
    val qrExportTitle: String
    val qrScannerTitle: String
    val qrPickFromGallery: String
    val updateBannerTitle: String
    val updateDownloadAction: String
    val updateCheckAction: String
    val updateChecking: String
    val updateUpToDate: String
    val logsTitle: String
    val clearLogsAction: String
    val noLogsYet: String
    val copiedToast: String
    val importedToast: String
    val invalidConfigToast: String
    val telegramNotFoundToast: String
    val signupTitle: String
    val signupBadge: String
    val signupNewAccountNotice: String
    val signupNoticeTitle: String
    val signupNoticeAcknowledge: String
    val signupStep1Title: String
    val signupStep1Hint: String
    val signupOpenInAppBrowser: String
    val signupOpenExternalBrowser: String
    val signupWebTitle: String
    val signupWebHint: String
    val signupWebDonePaste: String
    val signupWebClearSession: String
    val signupStep2Title: String
    val signupTokenLabel: String
    val signupTokenPlaceholder: String
    val signupPasteToken: String
    val signupVerifyAction: String
    val signupVerifying: String
    val signupVerifiedStatus: String
    val signupAccountId: String
    val signupAccountName: String
    val signupStep3Title: String
    val signupProtocolLabel: String
    val signupPresetAmir1: String
    val signupPresetAmir2: String
    val signupPresetAmir21: String
    val signupPresetAmir4: String
    val signupPresetRftp1: String
    val signupPresetCustom: String
    val signupWorkerNameLabel: String
    val signupWorkerUrlLabel: String
    val signupUuidLabel: String
    val signupUuidHint: String
    val signupGenerateUuidDesc: String
    val signupSecretLabel: String
    val signupSecretHint: String
    val signupProxyIpLabel: String
    val signupAzureLabel: String
    val signupAzureSearchHint: String
    val signupCustomAzureLabel: String
    val signupDeployAction: String
    val signupDeploying: String
    val signupStageVerifying: String
    val signupStageFetching: String
    val signupStageSubdomain: String
    val signupStageDeploying: String
    val signupStageEnabling: String
    val signupSuccessTitle: String
    val signupWorkerLinkLabel: String
    val signupPlacementLabel: String
    val signupConfigKeyLabel: String
    val signupQrLabel: String
    val signupAddAndActivateAction: String
    val signupImportedAndActiveToast: String
    val signupTokenPastedToast: String
    val signupNoTokenInClipboardToast: String
    val signupSavedInSubscriptionLabel: String
    val signupGoConnectAction: String
    val signupViewConfigsAction: String
    val settingsTitle: String
    val settingsTunnelModeTitle: String
    val settingsTunnelModeHint: String
    val settingsDisconnectToSwitchMode: String
    val settingsAllowLanTitle: String
    val settingsAllowLanSubtitle: String
    val settingsAllowLanAddressLabel: String
    val settingsLocalProxiesLabel: String
    val settingsLocalPortsTitle: String
    val settingsLocalPortsSubtitle: String
    val settingsSocksPortLabel: String
    val settingsHttpPortLabel: String
    val settingsPortsResetAction: String
    val settingsPortsSaveAction: String
    val settingsPortsSavedToast: String
    val settingsPortsInvalidToast: String
    val portConflictTitle: String
    val portConflictBodySocks: String
    val portConflictBodyHttp: String
    val portConflictBodyBoth: String
    val portConflictSuggestedHint: String
    val portConflictConfirmConnect: String
    val portConflictConfirmSave: String
    val settingsUpstreamTitle: String
    val settingsUpstreamSubtitle: String
    val settingsUpstreamTypeLabel: String
    val settingsUpstreamHostHint: String
    val settingsUpstreamPortHint: String
    val settingsUpstreamAuthOptional: String
    val settingsUpstreamUserHint: String
    val settingsUpstreamPassHint: String
    val settingsUpstreamSaveApply: String
    val settingsUpstreamSavedToast: String
    val settingsUpstreamInvalidToast: String
    val settingsTlsFragmentTitle: String
    val settingsTlsFragmentSubtitle: String
    val settingsTlsFragmentModeLabel: String
    val settingsTlsFragmentModeHello: String
    val settingsTlsFragmentModeTcp: String
    val settingsTlsFragmentLengthLabel: String
    val settingsTlsFragmentIntervalLabel: String
    val settingsTlsFragmentResetAction: String
    val settingsTlsFragmentSaveApply: String
    val settingsTlsFragmentSavedToast: String
    val settingsTlsFragmentInvalidToast: String
    val tlsFragmentScannerAction: String
    val tlsFragmentScannerTitle: String
    val tlsFragmentScannerSubtitle: String
    val tlsFragmentScannerTargetLabel: String
    val tlsFragmentScannerAutoApply: String
    val tlsFragmentScannerStart: String
    val tlsFragmentScannerStop: String
    val tlsFragmentScannerScanning: String
    val tlsFragmentScannerNoResults: String
    val tlsFragmentScannerApplyAction: String
    val tlsFragmentScannerApplyFastest: String
    val tlsFragmentScannerAppliedToast: String
    val tlsFragmentScannerAutoAppliedBanner: String
    val tlsFragmentHomeOffHint: String
    val settingsRoutingSection: String
    val settingsAppSection: String
    val subAllLabel: String
    val subUncategorizedLabel: String
    val subNewAction: String
    val subDialogCreateTitle: String
    val subDialogEditTitle: String
    val subNameHint: String
    val subUrlHint: String
    val subUrlOptionalHint: String
    val subCategoryLabel: String
    val subUpdateAction: String
    val subUpdating: String
    val subUpdatedToast: String
    val subUpdateFailedToast: String
    val subDeleteTitle: String
    val subDeleteOnlyGroup: String
    val subDeleteWithConfigs: String
    val subEmptyCategory: String
    val connectFastestAction: String
    val findingFastestLabel: String
    val fastestConnectedToast: String
    val noWorkingConfigToast: String
    val removeDeadConfigsAction: String
    val removedDeadConfigsToast: String
    val sortedByLatencyToast: String
    val cleanIpScannerAction: String
    val cleanIpScannerTitle: String
    val cleanIpScannerSubtitle: String
    val cleanIpScannerStart: String
    val cleanIpScannerStop: String
    val cleanIpScannerScanning: String
    val cleanIpScannerNoResults: String
    val cleanIpApplyActive: String
    val cleanIpApplyAll: String
    val cleanIpAppliedToast: String
    val settingsBypassIranTitle: String
    val settingsBypassIranSubtitle: String
    val perAppPresetIranApps: String
    val perAppPresetIranApplied: String
    val perAppPresetIranNoneFound: String
    val settingsReliabilitySection: String
    val settingsAutoReconnectTitle: String
    val settingsAutoReconnectSubtitle: String
    val settingsAutoFailoverTitle: String
    val settingsAutoFailoverSubtitle: String
    val settingsBackupTitle: String
    val settingsBackupSubtitle: String
    val settingsBackupExport: String
    val settingsBackupImport: String
    val settingsBackupExportedToast: String
    val settingsBackupImportedToast: String
    val settingsBackupFailedToast: String
    val vpnRestartingOnChangeToast: String
    val settingsLogsTitle: String
    val settingsLogsSubtitle: String
    val settingsLogsCountSuffix: String
    val logsBackAction: String
    val copyLogsAction: String
    val logsCopiedToast: String
    val guideTitle: String
    val guideSubtitle: String
    val guideExpandAll: String
    val guideCollapseAll: String
    val settingsPlayStoreTitle: String
    val settingsPlayStoreSubtitle: String
    val settingsPlayStoreOpenAction: String
    val settingsPlayStoreShareAction: String
    val settingsPlayStoreCopiedToast: String
    val settingsPlayStoreOpenErrorToast: String
    val settingsPlayStoreShareChooser: String
    val guideOpenPlayStoreChip: String
    val settingsWebCamoTitle: String
    val settingsWebCamoSubtitle: String
    val settingsWebCamoLevelLabel: String
    val settingsWebCamoLevelAuto: String
    val settingsWebCamoLevelLight: String
    val settingsWebCamoLevelBalanced: String
    val settingsWebCamoLevelStrict: String
    val settingsWebCamoLevelWarfare: String
    val settingsWebCamoHedgedRaceTitle: String
    val settingsWebCamoHedgedRaceSubtitle: String
    val settingsWebCamoSubnetDivTitle: String
    val settingsWebCamoSubnetDivSubtitle: String
    val settingsWebCamoIpv6EscapeTitle: String
    val settingsWebCamoIpv6EscapeSubtitle: String
    val settingsWebCamoSniSplitTitle: String
    val settingsWebCamoSniSplitSubtitle: String
    val settingsWebCamoForceSniTitle: String
    val settingsWebCamoForceSniSubtitle: String
    val settingsWebCamoIpQuarantineTitle: String
    val settingsWebCamoIpQuarantineSubtitle: String
    val settingsWebCamoCoverTrafficTitle: String
    val settingsWebCamoCoverTrafficSubtitle: String
    val settingsWebCamoPacketShapingTitle: String
    val settingsWebCamoPacketShapingSubtitle: String
    val settingsWebCamoPoolRecycleTitle: String
    val settingsWebCamoPoolRecycleSubtitle: String
    val settingsWebCamoCoverPathLabel: String
    val settingsWebCamoCoverPathHint: String
    val settingsWebCamoSaveApply: String
    val settingsWebCamoSavedToast: String
    val webCamoHomeOffHint: String
    val webCamoHomeActivePill: String
    val webCamoHomeAutoPill: String
    val webCamoHomeWarfarePill: String
    val webCamoHomeConfigureAction: String
    val webCamoLiveTelemetryLabel: String
    val settingsWebCamoHydraTitle: String
    val settingsWebCamoHydraSubtitle: String
    val settingsWebCamoMssUploadTitle: String
    val settingsWebCamoMssUploadSubtitle: String
    val settingsWebCamoTrojanPreludeTitle: String
    val settingsWebCamoTrojanPreludeSubtitle: String
    val settingsWebCamoGhostMorphTitle: String
    val settingsWebCamoGhostMorphSubtitle: String
    val settingsWebCamoZapretByte1Title: String
    val settingsWebCamoZapretByte1Subtitle: String
    val settingsWebCamoMultiPortTitle: String
    val settingsWebCamoMultiPortSubtitle: String
    val settingsWebCamoH2StreamTitle: String
    val settingsWebCamoH2StreamSubtitle: String
    val settingsWebCamoHybridDesyncTitle: String
    val settingsWebCamoHybridDesyncSubtitle: String
    val settingsWebCamoSpeedtestTlsTitle: String
    val settingsWebCamoSpeedtestTlsSubtitle: String
    val settingsWebCamoCaseSniTitle: String
    val settingsWebCamoCaseSniSubtitle: String
    val settingsWebCamoFrontingTitle: String
    val settingsWebCamoFrontingSubtitle: String
    val settingsWebCamoFrontingSniLabel: String
    val settingsWebCamoFrontingSniHint: String
    val homeQuickToolsTitle: String
    val homeMoreToolsLabel: String
    val settingsAdvancedEngineTitle: String
    val settingsAdvancedEngineSubtitle: String
    val autoDetectAction: String
    val autoDetectTitle: String
    val autoDetectSubtitle: String
    val autoDetectStartAction: String
    val autoDetectStopAction: String
    val autoDetectScanning: String
    val autoDetectAutoApplyLabel: String
    val autoDetectNoResults: String
    val autoDetectNoneReachable: String
    val autoDetectNoProfile: String
    val autoDetectWinnerTag: String
    val autoDetectApplyAction: String
    val autoDetectAppliedToast: String
    val autoDetectAutoAppliedBanner: String
    val autoDetectUnreachable: String
    val speedTestTitle: String
    val speedTestHint: String
    val speedTestStartAction: String
    val speedTestRetestAction: String
    val speedTestStopAction: String
    val speedTestStagePing: String
    val speedTestStageDownload: String
    val speedTestStageUpload: String
    val speedTestFailed: String

    fun colorThemeName(theme: AppColorTheme): String = when (theme) {
        AppColorTheme.PUMPKIN -> themePumpkinName
        AppColorTheme.EMERALD -> themeEmeraldName
        AppColorTheme.COBALT -> themeCobaltName
        AppColorTheme.CRIMSON -> themeCrimsonName
        AppColorTheme.AMETHYST -> themeAmethystName
    }
}

fun stringsFor(lang: AppLang): AppStrings = when (lang) {
    AppLang.FA -> FaStrings
    AppLang.EN -> EnStrings
}

@Immutable
private object FaStrings : AppStrings {
    override val brandTitle = "PalaNG"
    override val brandSubtitle = "ALAAN"
    override val navHome = "اتصال"
    override val navConfigs = "کانفیگ‌ها"
    override val navSignup = "ثبت‌نام"
    override val navSettings = "تنظیمات"
    override val navLogs = "گزارش‌ها"
    override val navGuide = "راهنما"
    override val statusDisconnected = "قطع است"
    override val statusConnecting = "در حال اتصال..."
    override val statusConnected = "متصل و ایمن"
    override val statusError = "خطای اتصال"
    override val connectAction = "اتصال"
    override val disconnectAction = "قطع"
    override val cancelConnectAction = "لغو"
    override val tapToConnect = "آماده اتصال امن • پروتکل AMIR / AMIR2 / AMIR2.1 / AMIR4"
    override val tapToDisconnect = "تونل رمزنگاری‌شده فعال است"
    override val connectingHint = "بررسی Handshake پروتکل..."
    override val modeFullVpn = "VPN کامل + SOCKS5"
    override val modeSocksOnly = "فقط SOCKS5 محلی"
    override val downloadLabel = "دانلود"
    override val uploadLabel = "آپلود"
    override val pingLabel = "تأخیر واقعی"
    override val testPingAction = "تست تأخیر"
    override val testingPing = "در حال تست..."
    override val realDelayLabel = "تأخیر واقعی"
    override val testRealDelayAction = "تست تأخیر"
    override val testAllRealDelayAction = "تست تأخیر واقعی کانفیگ‌ها"
    override val testingDelay = "در حال تست..."
    override val delayFailed = "ناموفق"
    override val cleanIpToggleTitle = "استفاده از آی‌پی تمیز (Clean IP)"
    override val cleanIpSlowHint = "در صورت کند بودن، خاموش و روشن کردن این گزینه را تست کنید!"
    override val geoLocationTitle = "موقعیت مکانی اتصال"
    override val geoTesting = "در حال تشخیص کشور..."
    override val geoTapToTest = "برای تست موقعیت آیکون کره را لمس کنید"
    override val geoFailed = "خطا در تشخیص موقعیت مکانی"
    override val geoTestButtonDesc = "تست موقعیت مکانی اتصال"
    override val geoCachedTag = "کش"
    override val geoPrimaryLabel = "آی‌پی اول"
    override val geoCloudflareLabel = "Cloudflare Trace"
    override val geoArrowDesc = "مسیر از آی‌پی اول به آی‌پی دوم"
    override val geoUnavailable = "در دسترس نیست"
    override val protocolLabel = "پروتکل"
    override val protocolName = "AMIR"
    override val protocolAmir2Name = "AMIR2"
    override val protocolAmir21Name = "AMIR2.1"
    override val protocolAmir4Name = "AMIR4"
    override val protocolRftp1Name = "RFTPv1"
    override val protocolSelectorTitle = "نوع پروتکل"
    override val secretHint = "کلید رمز (Secret)"
    override val proxyDomainHint = "دامنه دریافت Proxy IP (DoH)"
    override val proxyIpHint = "آی‌پی پروکسی خروجی (اختیاری)"
    override val pickProxyIpAction = "انتخاب کشور و Proxy IP"
    override val nat64SelectorTitle = "پیشوند NAT64 ورکر (/96)"
    override val nat64DisabledLabel = "پیش‌فرض ورکر"
    override val nat64ActiveLabel = "NAT64 ورکر"
    override val nat64CustomHint = "پیشوند NAT64 (/96) دلخواه ورکر (اختیاری)"
    override val nat64WorkerNote = "پیشوند NAT64 (/96) فقط داخل خود ورکر در زمان ثبت‌نام تنظیم می‌شود و کلاینت بدون اختلال متصل می‌شود."
    override val amir2ProxyPickerTitle = "انتخاب Proxy IP پروتکل AMIR2"
    override val amir2ScanDomainAction = "اسکن کشورها و آی‌پی‌ها"
    override val amir2ScanningIps = "در حال دریافت آی‌پی‌ها از DoH و تشخیص کشورها..."
    override val amir2TestingLatency = "در حال تست سرعت TCP پورت ۴۴۳..."
    override val amir2NoProxyDirect = "بدون Proxy IP (اتصال مستقیم Worker)"
    override val amir2NoIpsFound = "آی‌پی معتبری برای این دامنه پیدا نشد."
    override val amir2SelectCountryHint = "کشور مورد نظر را برای تست سرعت آی‌پی‌ها انتخاب کنید:"
    override val amir2SelectIpHint = "سریع‌ترین آی‌پی را انتخاب کنید:"
    override val amir2BackToCountries = "بازگشت به لیست کشورها"
    override val amir2ActiveProxyLabel = "Proxy IP فعال"
    override val amir2IpsCountLabel = "آی‌پی"
    override val amir2TimeoutLabel = "تایم‌اوت"
    override val colorThemeButtonDesc = "انتخاب تم رنگی"
    override val colorThemeDialogTitle = "ظاهر و تم رنگی برنامه"
    override val appearanceModeTitle = "حالت نمایش"
    override val colorPaletteTitle = "تم رنگی"
    override val themeModeSystem = "خودکار سیستم"
    override val themeModeLight = "روشن"
    override val themeModeDark = "تاریک"
    override val themePumpkinName = "تیتانیوم کلاسیک"
    override val themeEmeraldName = "زمرد مات"
    override val themeCobaltName = "فولاد آبی"
    override val themeCrimsonName = "زرشکی سنگین"
    override val themeAmethystName = "برنز اصیل"
    override val closeAction = "بستن"
    override val themeSystemDesc = "تم مطابق تنظیمات سیستم"
    override val themeDarkDesc = "حالت تاریک"
    override val themeLightDesc = "حالت روشن"
    override val activeTunnelsLabel = "تونل فعال"
    override val activeConfigLabel = "کانفیگ فعال"
    override val openConfigsAction = "تغییر"
    override val telegramProxyAction = "اتصال مستقیم پروکسی تلگرام"
    override val socksEndpointLabel = "پروکسی SOCKS5 محلی"
    override val batteryTitle = "معافیت بهینه‌سازی باتری"
    override val batteryBody = "برای جلوگیری از قطع شدن تونل در پس‌زمینه، اجازه فعالیت بدون محدودیت باتری را فعال کنید."
    override val batteryButton = "فعال‌سازی مجوز پس‌زمینه"
    override val configsTitle = "کانفیگ‌های AMIR / AMIR2 / AMIR4"
    override val addManualAction = "افزودن دستی"
    override val importClipboardAction = "ایمپورت کلیپ‌بورد"
    override val scanQrAction = "اسکن کد QR"
    override val noConfigTitle = "کانفیگی ثبت نشده است"
    override val noConfigBody = "یک کانفیگ پروتکل AMIR، AMIR2، AMIR2.1 یا AMIR4 (لینک amir://، amir2://، amir2.1:// یا amir4://) اضافه، اسکن یا از کلیپ‌بورد ایمپورت کنید."
    override val copyLinkAction = "کپی لینک"
    override val shareQrAction = "کد QR"
    override val editAction = "ویرایش"
    override val deleteAction = "حذف"
    override val profileNameHint = "نام کانفیگ"
    override val uuidHint = "شناسه UUID"
    override val workerUrlHint = "آدرس Worker (wss://...)"
    override val cleanIpHint = "آی‌پی‌های تمیز (با ویرگول جدا کنید)"
    override val useCleanIpLabel = "استفاده از Clean IP"
    override val socksPortHint = "پورت SOCKS5 محلی"
    override val saveAction = "ذخیره"
    override val cancelAction = "انصراف"
    override val perAppTitle = "پروکسی هوشمند برنامه‌ها"
    override val perAppSelfBypassHint = "برنامه PNG به صورت خودکار برای جلوگیری از لوپ بای‌پس می‌شود."
    override val perAppAll = "همه برنامه‌ها"
    override val perAppBypass = "بای‌پس انتخابی"
    override val perAppOnly = "فقط انتخابی"
    override val searchAppsHint = "جستجوی برنامه..."
    override val qrExportTitle = "اشتراک‌گذاری QR"
    override val qrScannerTitle = "اسکن کانفیگ QR"
    override val qrPickFromGallery = "انتخاب تصویر از گالری"
    override val updateBannerTitle = "نسخه جدید موجود است"
    override val updateDownloadAction = "دانلود نسخه جدید"
    override val updateCheckAction = "بررسی به‌روزرسانی"
    override val updateChecking = "در حال بررسی..."
    override val updateUpToDate = "نسخه شما به‌روز است"
    override val logsTitle = "گزارش زنده هسته AMIR"
    override val clearLogsAction = "پاک کردن"
    override val noLogsYet = "هنوز گزارشی ثبت نشده است."
    override val copiedToast = "لینک کانفیگ کپی شد"
    override val importedToast = "کانفیگ با موفقیت اضافه شد"
    override val invalidConfigToast = "کانفیگ معتبر amir://، amir2://، amir2.1:// یا amir4:// یافت نشد"
    override val telegramNotFoundToast = "تلگرام نصب نیست؛ آدرس پروکسی کپی شد"
    override val signupTitle = "ساخت و دیپلوی ورکر کلودفلر"
    override val signupBadge = "آماده دیپلوی • AZURE PLACEMENT"
    override val signupNewAccountNotice = "بهتر است از اکانت جدید CloudFlare استفاده کنید!"
    override val signupNoticeTitle = "توجه"
    override val signupNoticeAcknowledge = "متوجه شدم"
    override val signupStep1Title = "۱. ورود به Cloudflare و ساخت Token"
    override val signupStep1Hint = "همینجا درون برنامه وارد کلودفلر شوید و توکن PalaNG-Deployer-Token را بسازید و کپی کنید."
    override val signupOpenInAppBrowser = "ورود و ساخت Token درون برنامه"
    override val signupOpenExternalBrowser = "باز کردن در مرورگر"
    override val signupWebTitle = "ورود به Cloudflare"
    override val signupWebHint = "پس از ساخت توکن، روی Copy بزنید و دکمه پایین را لمس کنید."
    override val signupWebDonePaste = "توکن را کپی کردم • ادامه"
    override val signupWebClearSession = "اکانت جدید (پاک کردن نشست)"
    override val signupStep2Title = "۲. ثبت و تایید Token"
    override val signupTokenLabel = "API Token کلودفلر"
    override val signupTokenPlaceholder = "توکن را وارد یا پیست کنید"
    override val signupPasteToken = "پیست از کلیپ‌بورد"
    override val signupVerifyAction = "تایید Token و اتصال"
    override val signupVerifying = "در حال تایید توکن..."
    override val signupVerifiedStatus = "متصل شد"
    override val signupAccountId = "Account ID"
    override val signupAccountName = "نام اکانت"
    override val signupStep3Title = "۳. تنظیمات ورکر و مکان Microsoft Azure"
    override val signupProtocolLabel = "پروتکل / ورکر"
    override val signupPresetAmir1 = "AMIR1 (UUID)"
    override val signupPresetAmir2 = "AMIR2 (رمز)"
    override val signupPresetAmir21 = "AMIR2.1 (NAT64)"
    override val signupPresetAmir4 = "AMIR4"
    override val signupPresetRftp1 = "RFTPv1 (مالتی‌پلکس)"
    override val signupPresetCustom = "لینک دلخواه"
    override val signupWorkerNameLabel = "نام ورکر"
    override val signupWorkerUrlLabel = "لینک فایل ورکر در GitHub"
    override val signupUuidLabel = "UUID (برای AMIR1)"
    override val signupUuidHint = "برای AMIR1 یک UUID وارد کنید (خالی بماند خودکار ساخته می‌شود)."
    override val signupGenerateUuidDesc = "تولید خودکار UUID"
    override val signupSecretLabel = "رمز یک تا چند رقمی (AMIR2 / AMIR2.1 / AMIR4)"
    override val signupSecretHint = "برای AMIR2، AMIR2.1 و AMIR4 رمز وارد کنید (فقط مقدار رمز ورکر تغییر می‌کند)."
    override val signupProxyIpLabel = "Proxy IP (اختیاری برای AMIR2 / AMIR2.1 / AMIR4)"
    override val signupAzureLabel = "مکان Microsoft Azure"
    override val signupAzureSearchHint = "جستجوی کشور یا منطقه Azure..."
    override val signupCustomAzureLabel = "منطقه Azure دلخواه (اختیاری)"
    override val signupDeployAction = "ساخت و دیپلوی ورکر + Key و QR"
    override val signupDeploying = "در حال دیپلوی..."
    override val signupStageVerifying = "در حال تایید Token کلودفلر..."
    override val signupStageFetching = "در حال دریافت کد ورکر از گیت‌هاب..."
    override val signupStageSubdomain = "در حال بررسی زیردامنه workers.dev..."
    override val signupStageDeploying = "در حال آپلود ورکر با مکان Azure..."
    override val signupStageEnabling = "در حال فعال‌سازی لینک ورکر..."
    override val signupSuccessTitle = "ورکر با موفقیت دیپلوی شد"
    override val signupWorkerLinkLabel = "لینک ورکر"
    override val signupPlacementLabel = "مکان (Placement)"
    override val signupConfigKeyLabel = "کانفیگ (Key)"
    override val signupQrLabel = "کد QR کانفیگ"
    override val signupAddAndActivateAction = "افزودن خودکار و اتصال"
    override val signupImportedAndActiveToast = "کانفیگ اضافه و فعال شد؛ آماده اتصال!"
    override val signupTokenPastedToast = "توکن از کلیپ‌بورد جای‌گذاری شد"
    override val signupNoTokenInClipboardToast = "متن معتبری در کلیپ‌بورد یافت نشد"
    override val signupSavedInSubscriptionLabel = "ذخیره خودکار در اشتراک جدید"
    override val signupGoConnectAction = "رفتن به اتصال"
    override val signupViewConfigsAction = "کانفیگ‌ها"
    override val settingsTitle = "تنظیمات"
    override val settingsTunnelModeTitle = "حالت اتصال (Tunnel Mode)"
    override val settingsTunnelModeHint = "انتخاب بین تونل کامل سیستم (VPN + SOCKS5) یا فقط پروکسی محلی SOCKS5"
    override val settingsDisconnectToSwitchMode = "برای تغییر حالت، ابتدا اتصال را قطع کنید."
    override val settingsAllowLanTitle = "Allow Connections from the LAN"
    override val settingsAllowLanSubtitle = "اجازه اتصال دستگاه‌های دیگر شبکه محلی (Wi-Fi / Hotspot) به پروکسی‌های SOCKS5 و HTTP گوشی (0.0.0.0)"
    override val settingsAllowLanAddressLabel = "آدرس اشتراک شبکه محلی"
    override val settingsLocalProxiesLabel = "پورت‌های پروکسی محلی فعال"
    override val settingsLocalPortsTitle = "تنظیم پورت‌های پروکسی محلی"
    override val settingsLocalPortsSubtitle = "تغییر پورت‌های SOCKS5 (پیش‌فرض ۴۰۴۴۶) و HTTP (پیش‌فرض ۴۰۴۴۵). اگر پورت اشغال باشد پیش از تغییر از شما اجازه گرفته می‌شود."
    override val settingsSocksPortLabel = "پورت SOCKS5"
    override val settingsHttpPortLabel = "پورت HTTP"
    override val settingsPortsResetAction = "بازگردانی پیش‌فرض"
    override val settingsPortsSaveAction = "ذخیره و اعمال پورت‌ها"
    override val settingsPortsSavedToast = "پورت‌های محلی با موفقیت ذخیره شدند"
    override val settingsPortsInvalidToast = "پورت‌ها باید بین ۱۰۲۴ تا ۶۵۵۳۵ و متفاوت از هم باشند"
    override val portConflictTitle = "پورت در حال استفاده است"
    override val portConflictBodySocks = "پورت SOCKS5 (%d) در حال حاضر توسط برنامه دیگری استفاده می‌شود. اجازه می‌دهید پورت به یک پورت آزاد تغییر کند؟"
    override val portConflictBodyHttp = "پورت HTTP (%d) در حال حاضر توسط برنامه دیگری استفاده می‌شود. اجازه می‌دهید پورت به یک پورت آزاد تغییر کند؟"
    override val portConflictBodyBoth = "پورت‌های SOCKS5 (%d) و HTTP (%d) در حال حاضر اشغال هستند. اجازه می‌دهید به پورت‌های آزاد تغییر کنند؟"
    override val portConflictSuggestedHint = "پورت‌های آزاد پیشنهادی (در صورت تمایل می‌توانید ویرایش کنید):"
    override val portConflictConfirmConnect = "تغییر پورت و اتصال"
    override val portConflictConfirmSave = "تغییر و ذخیره پورت"
    override val settingsUpstreamTitle = "پروکسی بالادست (Upstream Proxy)"
    override val settingsUpstreamSubtitle = "مشابه سایفون: عبور اتصال تونل از یک پروکسی HTTP یا SOCKS5 بالادست"
    override val settingsUpstreamTypeLabel = "نوع پروکسی"
    override val settingsUpstreamHostHint = "آدرس سرور یا IP"
    override val settingsUpstreamPortHint = "پورت"
    override val settingsUpstreamAuthOptional = "احراز هویت (اختیاری)"
    override val settingsUpstreamUserHint = "نام کاربری"
    override val settingsUpstreamPassHint = "رمز عبور"
    override val settingsUpstreamSaveApply = "ذخیره و اعمال پروکسی بالادست"
    override val settingsUpstreamSavedToast = "تنظیمات پروکسی بالادست ذخیره شد"
    override val settingsUpstreamInvalidToast = "آدرس سرور یا پورت معتبر نیست (۱ تا ۶۵۵۳۵)"
    override val settingsTlsFragmentTitle = "تکه‌سازی TLS (TLS Fragment)"
    override val settingsTlsFragmentSubtitle = "بسته‌های ClientHello را به قطعات کوچک می‌شکند تا فیلترینگ SNI دور زده شود و اتصال پایدارتر و سریع‌تر شود"
    override val settingsTlsFragmentModeLabel = "حالت تکه‌سازی (Packets)"
    override val settingsTlsFragmentModeHello = "TLS Hello"
    override val settingsTlsFragmentModeTcp = "TCP 1-3"
    override val settingsTlsFragmentLengthLabel = "طول قطعه (بایت، مثلاً 10-20)"
    override val settingsTlsFragmentIntervalLabel = "فاصله زمانی (میلی‌ثانیه، مثلاً 5-10)"
    override val settingsTlsFragmentResetAction = "پیش‌فرض"
    override val settingsTlsFragmentSaveApply = "ذخیره و اعمال فرگمنت"
    override val settingsTlsFragmentSavedToast = "تنظیمات TLS Fragment ذخیره شد"
    override val settingsTlsFragmentInvalidToast = "بازه طول (۱ تا ۱۰۲۴) یا فاصله زمانی (۰ تا ۵۰۰) نامعتبر است"
    override val tlsFragmentScannerAction = "اسکن سریع‌ترین فرگمنت"
    override val tlsFragmentScannerTitle = "اسکنر مقادیر TLS Fragment"
    override val tlsFragmentScannerSubtitle = "ترکیب‌های مختلف حالت، طول و فاصله زمانی فرگمنت را روی اینترنت فعلی شما تست می‌کند و پرسرعت‌ترین را تنظیم می‌کند"
    override val tlsFragmentScannerTargetLabel = "هدف تست"
    override val tlsFragmentScannerAutoApply = "تنظیم خودکار پرسرعت‌ترین مقدار پس از پایان اسکن"
    override val tlsFragmentScannerStart = "شروع اسکن فرگمنت"
    override val tlsFragmentScannerStop = "توقف"
    override val tlsFragmentScannerScanning = "در حال تست مقادیر..."
    override val tlsFragmentScannerNoResults = "برای یافتن سریع‌ترین مقدار TLS Fragment روی اینترنت شما، دکمه شروع اسکن را لمس کنید."
    override val tlsFragmentScannerApplyAction = "اعمال"
    override val tlsFragmentScannerApplyFastest = "اعمال سریع‌ترین"
    override val tlsFragmentScannerAppliedToast = "تنظیمات فرگمنت اعمال شد"
    override val tlsFragmentScannerAutoAppliedBanner = "پرسرعت‌ترین فرگمنت به‌صورت خودکار فعال و ذخیره شد"
    override val tlsFragmentHomeOffHint = "برای عبور از اختلال و افزایش سرعت، فرگمنت را فعال یا اسکن کنید"
    override val settingsRoutingSection = "مسیریابی و شبکه"
    override val settingsAppSection = "برنامه و به‌روزرسانی"
    override val subAllLabel = "همه"
    override val subUncategorizedLabel = "دستی"
    override val subNewAction = "دسته جدید"
    override val subDialogCreateTitle = "ایجاد دسته‌بندی (Subscription)"
    override val subDialogEditTitle = "ویرایش دسته‌بندی"
    override val subNameHint = "نام دسته / اشتراک"
    override val subUrlHint = "لینک اشتراک HTTPS (اختیاری)"
    override val subUrlOptionalHint = "برای دسته‌بندی دستی خالی بگذارید؛ با وارد کردن لینک HTTPS، کانفیگ‌ها دریافت می‌شوند."
    override val subCategoryLabel = "دسته‌بندی (Subscription)"
    override val subUpdateAction = "بروزرسانی اشتراک"
    override val subUpdating = "در حال دریافت اشتراک..."
    override val subUpdatedToast = "اشتراک بروزرسانی شد"
    override val subUpdateFailedToast = "خطا در دریافت اشتراک"
    override val subDeleteTitle = "حذف دسته‌بندی"
    override val subDeleteOnlyGroup = "فقط حذف دسته (حفظ کانفیگ‌ها)"
    override val subDeleteWithConfigs = "حذف دسته همراه با کانفیگ‌ها"
    override val subEmptyCategory = "در این دسته‌بندی هنوز کانفیگی وجود ندارد."
    override val connectFastestAction = "اتصال به سریع‌ترین"
    override val findingFastestLabel = "یافتن سریع‌ترین..."
    override val fastestConnectedToast = "اتصال به سریع‌ترین کانفیگ"
    override val noWorkingConfigToast = "کانفیگ فعالی با پاسخ سالم یافت نشد"
    override val removeDeadConfigsAction = "حذف ازکارافتاده‌ها"
    override val removedDeadConfigsToast = "کانفیگ‌های ازکارافتاده حذف شدند"
    override val sortedByLatencyToast = "کانفیگ‌ها بر اساس کمترین پینگ مرتب شدند"
    override val cleanIpScannerAction = "اسکن آی‌پی تمیز"
    override val cleanIpScannerTitle = "اسکنر آی‌پی تمیز کلودفلر"
    override val cleanIpScannerSubtitle = "تست تاخیر واقعی TLS روی رنج‌های کلودفلر برای اینترنت فعلی شما"
    override val cleanIpScannerStart = "شروع اسکن سریع"
    override val cleanIpScannerStop = "توقف"
    override val cleanIpScannerScanning = "در حال اسکن..."
    override val cleanIpScannerNoResults = "برای یافتن سریع‌ترین آی‌پی تمیز، دکمه شروع اسکن را بزنید."
    override val cleanIpApplyActive = "اعمال روی فعال"
    override val cleanIpApplyAll = "اعمال روی همه"
    override val cleanIpAppliedToast = "آی‌پی تمیز اعمال شد"
    override val settingsBypassIranTitle = "بایپس سایت‌ها و دامنه‌های ایرانی (.ir)"
    override val settingsBypassIranSubtitle = "ترافیک دامنه‌های .ir و سرویس‌های داخلی مستقیماً بدون عبور از تونل ارسال می‌شود"
    override val perAppPresetIranApps = "انتخاب خودکار اپ‌های ایرانی و بانکی"
    override val perAppPresetIranApplied = "اپ ایرانی/بانکی برای بایپس انتخاب شد"
    override val perAppPresetIranNoneFound = "اپ ایرانی شناخته‌شده‌ای روی گوشی یافت نشد"
    override val settingsReliabilitySection = "پایداری و اتصال هوشمند"
    override val settingsAutoReconnectTitle = "اتصال مجدد خودکار هنگام تغییر شبکه"
    override val settingsAutoReconnectSubtitle = "با جابه‌جایی بین Wi-Fi و دیتای موبایل، تونل به‌صورت خودکار دوباره وصل می‌شود"
    override val settingsAutoFailoverTitle = "جابه‌جایی خودکار هنگام قطعی (Failover)"
    override val settingsAutoFailoverSubtitle = "در صورت خطای کانفیگ فعال، به‌صورت خودکار به کانفیگ سالم بعدی متصل می‌شود"
    override val settingsBackupTitle = "پشتیبان‌گیری و بازیابی (Backup)"
    override val settingsBackupSubtitle = "ذخیره یا بازگردانی تمام کانفیگ‌ها، دسته‌بندی‌ها و تنظیمات در فایل JSON"
    override val settingsBackupExport = "خروجی فایل بکاپ"
    override val settingsBackupImport = "بازیابی از فایل"
    override val settingsBackupExportedToast = "فایل پشتیبان با موفقیت ذخیره شد"
    override val settingsBackupImportedToast = "پشتیبان با موفقیت بازیابی شد"
    override val settingsBackupFailedToast = "خطا در پردازش فایل پشتیبان"
    override val vpnRestartingOnChangeToast = "تنظیمات اعمال شد • در حال راه‌اندازی مجدد VPN..."
    override val settingsLogsTitle = "گزارش‌های زنده هسته (Logs)"
    override val settingsLogsSubtitle = "مشاهده لاگ‌های زنده اتصال، خطاها و عیب‌یابی فنی"
    override val settingsLogsCountSuffix = "گزارش"
    override val logsBackAction = "بازگشت"
    override val copyLogsAction = "کپی"
    override val logsCopiedToast = "گزارش‌ها در کلیپ‌بورد کپی شدند"
    override val guideTitle = "راهنمای کامل PalaNG"
    override val guideSubtitle = "همه‌چیز به زبان ساده برای اتصال سریع، ساخت سرور رایگان و رفع مشکلات رایج"
    override val guideExpandAll = "باز کردن همه"
    override val guideCollapseAll = "بستن همه"
    override val settingsPlayStoreTitle = "نصب از گوگل پلی (Google Play)"
    override val settingsPlayStoreSubtitle = "نسخه رسمی PalaNG را از گوگل پلی نصب یا به‌روزرسانی کنید و لینک نصب را برای دوستانتان بفرستید"
    override val settingsPlayStoreOpenAction = "باز کردن گوگل پلی"
    override val settingsPlayStoreShareAction = "اشتراک‌گذاری"
    override val settingsPlayStoreCopiedToast = "لینک گوگل پلی کپی شد"
    override val settingsPlayStoreOpenErrorToast = "امکان باز کردن صفحه گوگل پلی وجود ندارد"
    override val settingsPlayStoreShareChooser = "اشتراک‌گذاری لینک نصب PalaNG"
    override val guideOpenPlayStoreChip = "نصب از گوگل پلی"
    override val settingsWebCamoTitle = "موتور انقلابی ضد DPI پالنگ نوا (PalaNG NOVA)"
    override val settingsWebCamoSubtitle = "جریان تمام‌دوپلکس HTTP/2 X-STREAM (بدون WebSocket)، پرش چندپورت HTTPS کلودفلر، برش دوگانه رکورد+TCP، تروجان-وب و فریم شبح"
    override val settingsWebCamoLevelLabel = "حالت عملکرد موتور ضد DPI"
    override val settingsWebCamoLevelAuto = "تشخیص خودکار دانلود و آپلود (Auto)"
    override val settingsWebCamoLevelLight = "سبک (سریع)"
    override val settingsWebCamoLevelBalanced = "متعادل"
    override val settingsWebCamoLevelStrict = "سخت‌گیرانه"
    override val settingsWebCamoLevelWarfare = "حداکثری (آفتاب‌پرست)"
    override val settingsWebCamoHedgedRaceTitle = "مسابقه موازی اتصال (Phantom Race)"
    override val settingsWebCamoHedgedRaceSubtitle = "۲ تا ۳ مسیر مختلف را با تاخیر ۱۸۰ تا ۳۵۰ میلی‌ثانیه همزمان تست می‌کند؛ اولین مسیر پاسخ‌گو فوراً برنده می‌شود تا گیرکردن اتصال و لاست پکت حذف شود"
    override val settingsWebCamoSubnetDivTitle = "تنوع رنج /24 کلودفلر (Subnet Diversity)"
    override val settingsWebCamoSubnetDivSubtitle = "پخش اتصال‌ها بین ۱۰ رنج مجزای /24 کلودفلر تا محدودیت یک رنج آی‌پی کل اتصال شما را کند نکند"
    override val settingsWebCamoIpv6EscapeTitle = "مسیر گریز IPv6 (Dual-Stack Escape)"
    override val settingsWebCamoIpv6EscapeSubtitle = "در صورت وجود IPv6 روی اینترنت شما، همزمان مسیر IPv6 کلودفلر را در کنار IPv4 تست می‌کند تا از شلوغی و محدودیت CGNAT IPv4 فرار کند"
    override val settingsWebCamoSniSplitTitle = "برش هوشمند آفتاب‌پرست SNI (Chameleon)"
    override val settingsWebCamoSniSplitSubtitle = "در صورت مسدودسازی SNI، رکورد ClientHello را به ۲ تا ۴ قطعه متغیر پیش از SNI و درون نام دامنه می‌شکند بدون افت سرعت پس از اتصال"
    override val settingsWebCamoForceSniTitle = "اجبار دائمی برش آفتاب‌پرست SNI"
    override val settingsWebCamoForceSniSubtitle = "فقط زمانی فعال کنید که مطمئنید اپراتور روی همه دامنه‌ها SNI را مسدود کرده است"
    override val settingsWebCamoIpQuarantineTitle = "شکننده گیرکردن اتصال و نگهبان /24 (Stall-Breaker)"
    override val settingsWebCamoIpQuarantineSubtitle = "سرعت واقعی KB/s و گیرکردن آپلود/دانلود میانه اتصال را رصد می‌کند و ساب‌نت‌های بلک‌هول‌شده را فوراً از استخر اتصال تخلیه و قرنطینه می‌کند"
    override val settingsWebCamoCoverTrafficTitle = "ترافیک پوششی آرام وب (اختیاری)"
    override val settingsWebCamoCoverTrafficSubtitle = "در صورت نیاز، هر ۴۰ ثانیه یک درخواست سبک صفحه وب در پس‌زمینه ارسال می‌کند (پیش‌فرض خاموش برای حداکثر سرعت)"
    override val settingsWebCamoPacketShapingTitle = "فریم‌بندی پرسرعت بدون تاخیر (Zero-Sleep Burst)"
    override val settingsWebCamoPacketShapingSubtitle = "بسته‌های تصادفی ۱۲ تا ۵۶ کیلوبایتی بدون هیچ توقف مصنوعی برای حفظ حداکثر سرعت آپلود و دانلود"
    override val settingsWebCamoPoolRecycleTitle = "استخر اتصال آرام و ضد تایم‌اوت"
    override val settingsWebCamoPoolRecycleSubtitle = "بازسازی منظم اتصال‌های بیکار بدون فشار به CGNAT اپراتور"
    override val settingsWebCamoCoverPathLabel = "مسیر صفحه پوششی دلخواه (اختیاری)"
    override val settingsWebCamoCoverPathHint = "مثلاً /index.html یا خالی برای پیش‌فرض"
    override val settingsWebCamoSaveApply = "ذخیره و اعمال"
    override val settingsWebCamoSavedToast = "تنظیمات موتور ضد DPI ذخیره و اعمال شد"
    override val webCamoHomeOffHint = "خاموش (اتصال مستقیم پایه) • برای تست واقعی دانلود و آپلود بهترین حالت روی دکمه زیر بزنید"
    override val webCamoHomeActivePill = "فانتوم ضد DPI"
    override val webCamoHomeAutoPill = "ضد DPI خودکار"
    override val webCamoHomeWarfarePill = "آفتاب‌پرست حداکثری"
    override val webCamoHomeConfigureAction = "تنظیمات ضد DPI"
    override val webCamoLiveTelemetryLabel = "آمار زنده موتور ضد DPI"
    override val settingsWebCamoHydraTitle = "توزیع چندگانه /24 هایدرا (Hydra Striping)"
    override val settingsWebCamoHydraSubtitle = "هر اسلات استخر اتصال روی یک رنج /24 کاملاً مجزای کلودفلر باز می‌شود تا همزمان چند جریان بدون محدودیت سرعت یک آی‌پی کار کنند"
    override val settingsWebCamoMssUploadTitle = "سپر آپلود MSS (ضد محدودیت آپلود)"
    override val settingsWebCamoMssUploadSubtitle = "ارسال آپلود در قطعات متغیر ۱.۳ تا ۳.۸ کیلوبایتی هم‌تراز با MSS شبکه برای جلوگیری از افت و دراپ شدید آپلود روی اپراتورها"
    override val settingsWebCamoTrojanPreludeTitle = "تروجان-وب: بازکردن صفحه روی همان سوکت"
    override val settingsWebCamoTrojanPreludeSubtitle = "ابتدا یک درخواست واقعی GET / مرورگر کروم روی همان سوکت TLS می‌فرستد و پس از دریافت صفحه، اتصال را روی همان سوکت به WebSocket ارتقا می‌دهد تا DPI آن را وب‌گردی عادی تشخیص دهد"
    override val settingsWebCamoGhostMorphTitle = "فریم شبح ضد تشخیص TLS-در-TLS (Ghost-Framing)"
    override val settingsWebCamoGhostMorphSubtitle = "فریم‌های کنترلی PONG تصادفی و شکست نامتقارن ۴ بسته اول را درون همان بافر ارسال ادغام می‌کند تا الگوی سایز TLS-در-TLS کاملاً نابود شود (بدون ۱ میلی‌ثانیه تاخیر)"
    override val settingsWebCamoZapretByte1Title = "برش زاپرت 1+SNI (Zapret Desync)"
    override val settingsWebCamoZapretByte1Subtitle = "علاوه بر برش نام دامنه SNI، بایت اول ClientHello را در رکورد جداگانه و اتمیک می‌شکند تا فیلترهای سخت‌گیر SNI را خنثی کند"
    override val settingsWebCamoMultiPortTitle = "پرش چندپورت HTTPS کلودفلر (Multi-Port Hop)"
    override val settingsWebCamoMultiPortSubtitle = "اتصال‌ها را روی پورت‌های رسمی کلودفلر (8443، 2053، 2083، 2087، 2096 و 443) پخش می‌کند تا از محدودکننده هوشمند پورت ۴۴۳ اپراتور فرار کند"
    override val settingsWebCamoH2StreamTitle = "تونل تمام‌دوپلکس HTTP/2 X-STREAM (بدون WebSocket)"
    override val settingsWebCamoH2StreamSubtitle = "به‌جای WebSocket 101، با ALPN h2 واقعی و درخواست عادی POST /api/v2/stream با پدینگ تصادفی HTTP/2 متصل می‌شود (نیازمند ورکر ساخته‌شده با نسخه جدید؛ در غیر این صورت خودکار به WebSocket برمی‌گردد)"
    override val settingsWebCamoHybridDesyncTitle = "برش دوگانه رکورد TLS + سگمنت TCP (Hybrid Desync)"
    override val settingsWebCamoHybridDesyncSubtitle = "رکورد ClientHello را هم در لایه TLS و هم در میانه SNI روی دو سگمنت مجزای TCP با تاخیر ۱-۲ میلی‌ثانیه می‌شکند بدون تغییر بایت‌های TLS 1.3"
    override val settingsWebCamoSpeedtestTlsTitle = "شبیه‌ساز دقیق TLS 1.3 اسپیدتست + Mirror-Decoy"
    override val settingsWebCamoSpeedtestTlsSubtitle = "دقیقاً با TLSv1.3 و رمزنگاری TLS_AES_128_GCM_SHA256 و ALPN http/1.1 متصل می‌شود و روی همان IP کلودفلر یک بازدید واقعی www.speedtest.net (200 OK) در پس‌زمینه اجرا می‌کند"
    override val settingsWebCamoCaseSniTitle = "مخفی‌سازی SNI با ترکیب حروف بزرگ و کوچک (Case-SNI)"
    override val settingsWebCamoCaseSniSubtitle = "نام دامنه SNI را به‌صورت تصادفی با حروف بزرگ/کوچک (مثل Www.speedtest.net یا WoRkErS.dEv) ارسال می‌کند تا فیلترهای حساس به حروف DPI را دور بزند"
    override val settingsWebCamoFrontingTitle = "فریب مستقیم SNI با دامنه مجاز (Direct Fronting)"
    override val settingsWebCamoFrontingSubtitle = "در TLS ClientHello نام دامنه مجاز کلودفلر (مثل www.speedtest.net) را می‌فرستد و آدرس ورکر را داخل HTTP رمزنگاری‌شده پنهان می‌کند (در صورت خطای ۴۰۳ روی ورکر رایگان، خودکار و بدون قطعی برمی‌گردد)"
    override val settingsWebCamoFrontingSniLabel = "دامنه مجاز فریب SNI / Mirror-Decoy"
    override val settingsWebCamoFrontingSniHint = "مثلاً www.speedtest.net"
    override val homeQuickToolsTitle = "کنترل سریع مسیر"
    override val homeMoreToolsLabel = "ابزارهای تکمیلی (فرگمنت و تلگرام)"
    override val settingsAdvancedEngineTitle = "تنظیمات پیشرفته موتور"
    override val settingsAdvancedEngineSubtitle = "پارامترهای تخصصی شبکه، پورت، هدر و مالتی‌پلکس"
    override val autoDetectAction = "تست خودکار سرعت و NOVA"
    override val autoDetectTitle = "تشخیص خودکار بر اساس سرعت دانلود و آپلود (NOVA)"
    override val autoDetectSubtitle = "۷ استراتژی انقلابی (شبیه‌ساز TLS 1.3 اسپیدتست، فریب مستقیم SNI، جریان HTTP/2 X-STREAM، برش دوگانه رکورد+TCP، سپر آپلود MSS، فرگمنت TCP و مستقیم پایه) را با دانلود و آپلود واقعی می‌سنجد و سریع‌ترین را انتخاب می‌کند"
    override val autoDetectStartAction = "شروع تست دانلود، آپلود و انتخاب خودکار"
    override val autoDetectStopAction = "توقف تست"
    override val autoDetectScanning = "در حال تست واقعی پینگ، دانلود و آپلود ۷ حالت..."
    override val autoDetectAutoApplyLabel = "اعمال خودکار سریع‌ترین حالت دانلود و آپلود پس از پایان تست"
    override val autoDetectNoResults = "چون پینگ به‌تنهایی کافی نیست، این تست سرعت واقعی دانلود و آپلود هر ۷ حالت را می‌سنجد و بهترین را فعال می‌کند."
    override val autoDetectNoneReachable = "هیچ حالتی پاسخ نداد. اینترنت، کانفیگ فعال یا آی‌پی تمیز را بررسی کنید."
    override val autoDetectNoProfile = "ابتدا یک کانفیگ فعال انتخاب کنید."
    override val autoDetectWinnerTag = "سریع‌ترین"
    override val autoDetectApplyAction = "اعمال"
    override val autoDetectAppliedToast = "سریع‌ترین حالت فعال شد"
    override val autoDetectAutoAppliedBanner = "سریع‌ترین حالت بر اساس دانلود و آپلود واقعی انتخاب شد"
    override val autoDetectUnreachable = "بدون پاسخ"
    override val speedTestTitle = "تست واقعی سرعت دانلود و آپلود"
    override val speedTestHint = "سنجش واقعی پینگ، دانلود و آپلود از درون تونل"
    override val speedTestStartAction = "تست دانلود و آپلود"
    override val speedTestRetestAction = "تست مجدد"
    override val speedTestStopAction = "توقف"
    override val speedTestStagePing = "در حال سنجش پینگ واقعی..."
    override val speedTestStageDownload = "در حال تست سرعت دانلود..."
    override val speedTestStageUpload = "در حال تست سرعت آپلود..."
    override val speedTestFailed = "تست سرعت ناموفق بود"
}

@Immutable
private object EnStrings : AppStrings {
    override val brandTitle = "PalaNG"
    override val brandSubtitle = "ALAAN"
    override val navHome = "Connect"
    override val navConfigs = "Configs"
    override val navSignup = "Signup"
    override val navSettings = "Settings"
    override val navLogs = "Logs"
    override val navGuide = "Guide"
    override val statusDisconnected = "Disconnected"
    override val statusConnecting = "Connecting..."
    override val statusConnected = "Connected & Secure"
    override val statusError = "Connection Error"
    override val connectAction = "Connect"
    override val disconnectAction = "Disconnect"
    override val cancelConnectAction = "Cancel"
    override val tapToConnect = "Ready • AMIR / AMIR2 / AMIR2.1 / AMIR4"
    override val tapToDisconnect = "Encrypted tunnel is active"
    override val connectingHint = "Verifying protocol handshake..."
    override val modeFullVpn = "System VPN + SOCKS5"
    override val modeSocksOnly = "SOCKS5 Proxy Only"
    override val downloadLabel = "Download"
    override val uploadLabel = "Upload"
    override val pingLabel = "Real Delay"
    override val testPingAction = "Test Delay"
    override val testingPing = "Testing..."
    override val realDelayLabel = "Real Delay"
    override val testRealDelayAction = "Test Delay"
    override val testAllRealDelayAction = "Test All Real Delays"
    override val testingDelay = "Testing..."
    override val delayFailed = "Failed"
    override val cleanIpToggleTitle = "Use Clean IP"
    override val cleanIpSlowHint = "If the connection feels slow, try toggling this option on or off!"
    override val geoLocationTitle = "Connection Location"
    override val geoTesting = "Detecting country..."
    override val geoTapToTest = "Tap globe to check country"
    override val geoFailed = "Location check failed"
    override val geoTestButtonDesc = "Test connection location"
    override val geoCachedTag = "Cached"
    override val geoPrimaryLabel = "Primary IP"
    override val geoCloudflareLabel = "Cloudflare Trace"
    override val geoArrowDesc = "Route from Primary IP to Cloudflare Trace IP"
    override val geoUnavailable = "Unavailable"
    override val protocolLabel = "Protocol"
    override val protocolName = "AMIR"
    override val protocolAmir2Name = "AMIR2"
    override val protocolAmir21Name = "AMIR2.1"
    override val protocolAmir4Name = "AMIR4"
    override val protocolRftp1Name = "RFTPv1"
    override val protocolSelectorTitle = "Protocol Version"
    override val secretHint = "Secret Key"
    override val proxyDomainHint = "Proxy IP Domain (DoH)"
    override val proxyIpHint = "Selected Proxy IP (Optional)"
    override val pickProxyIpAction = "Pick Country & Proxy IP"
    override val nat64SelectorTitle = "Worker NAT64 Prefix (/96)"
    override val nat64DisabledLabel = "Worker Default"
    override val nat64ActiveLabel = "Worker NAT64"
    override val nat64CustomHint = "Custom worker NAT64 (/96) prefix (optional)"
    override val nat64WorkerNote = "NAT64 (/96) is configured only inside the worker during deploy so the client connects cleanly without interference."
    override val amir2ProxyPickerTitle = "AMIR2 Proxy IP Selector"
    override val amir2ScanDomainAction = "Scan Countries & IPs"
    override val amir2ScanningIps = "Fetching IPs via DoH and detecting countries..."
    override val amir2TestingLatency = "Testing TCP:443 latency..."
    override val amir2NoProxyDirect = "No Proxy IP (Direct Worker Dial)"
    override val amir2NoIpsFound = "No valid IPv4 addresses found for this domain."
    override val amir2SelectCountryHint = "Select a country to benchmark its Proxy IPs:"
    override val amir2SelectIpHint = "Select the fastest Proxy IP:"
    override val amir2BackToCountries = "Back to Countries"
    override val amir2ActiveProxyLabel = "Active Proxy IP"
    override val amir2IpsCountLabel = "IPs"
    override val amir2TimeoutLabel = "timeout"
    override val colorThemeButtonDesc = "Choose color theme"
    override val colorThemeDialogTitle = "Appearance & Color Theme"
    override val appearanceModeTitle = "Display Mode"
    override val colorPaletteTitle = "Color Theme"
    override val themeModeSystem = "System Auto"
    override val themeModeLight = "Light"
    override val themeModeDark = "Dark"
    override val themePumpkinName = "Brushed Titanium"
    override val themeEmeraldName = "Matte Pine"
    override val themeCobaltName = "Steel Slate"
    override val themeCrimsonName = "Oxblood"
    override val themeAmethystName = "Brushed Bronze"
    override val closeAction = "Close"
    override val themeSystemDesc = "Follow system theme"
    override val themeDarkDesc = "Dark theme"
    override val themeLightDesc = "Light theme"
    override val activeTunnelsLabel = "Active Flows"
    override val activeConfigLabel = "Active Config"
    override val openConfigsAction = "Change"
    override val telegramProxyAction = "Connect Telegram SOCKS5"
    override val socksEndpointLabel = "Local SOCKS5 Proxy"
    override val batteryTitle = "Battery Optimization Exemption"
    override val batteryBody = "Disable battery optimization so Android does not kill the VPN core in the background."
    override val batteryButton = "Allow Unrestricted Background"
    override val configsTitle = "AMIR / AMIR2 / AMIR4 Configs"
    override val addManualAction = "Add Manual"
    override val importClipboardAction = "Paste Clipboard"
    override val scanQrAction = "Scan QR Code"
    override val noConfigTitle = "No Config Found"
    override val noConfigBody = "Add an AMIR, AMIR2, AMIR2.1, or AMIR4 config manually, scan a QR code, or paste an amir://, amir2://, amir2.1://, or amir4:// link."
    override val copyLinkAction = "Copy Link"
    override val shareQrAction = "QR Code"
    override val editAction = "Edit"
    override val deleteAction = "Delete"
    override val profileNameHint = "Config Name"
    override val uuidHint = "UUID"
    override val workerUrlHint = "Worker URL (wss://...)"
    override val cleanIpHint = "Clean IPs (comma-separated)"
    override val useCleanIpLabel = "Prefer Clean IPs"
    override val socksPortHint = "Local SOCKS5 Port"
    override val saveAction = "Save"
    override val cancelAction = "Cancel"
    override val perAppTitle = "Per-App Proxy"
    override val perAppSelfBypassHint = "PNG automatically bypasses itself to prevent tunnel routing loops."
    override val perAppAll = "All Apps"
    override val perAppBypass = "Bypass Selected"
    override val perAppOnly = "Only Selected"
    override val searchAppsHint = "Search apps..."
    override val qrExportTitle = "Share QR"
    override val qrScannerTitle = "Scan QR Config"
    override val qrPickFromGallery = "Pick Image from Gallery"
    override val updateBannerTitle = "New Update Available"
    override val updateDownloadAction = "Download Update"
    override val updateCheckAction = "Check for Updates"
    override val updateChecking = "Checking..."
    override val updateUpToDate = "You are up to date"
    override val logsTitle = "Live AMIR Engine Logs"
    override val clearLogsAction = "Clear"
    override val noLogsYet = "No logs recorded yet."
    override val copiedToast = "Config link copied"
    override val importedToast = "Config imported"
    override val invalidConfigToast = "No valid amir://, amir2://, amir2.1://, or amir4:// config found"
    override val telegramNotFoundToast = "Telegram not found; proxy copied"
    override val signupTitle = "Cloudflare Worker Deployer"
    override val signupBadge = "READY • AZURE PLACEMENT"
    override val signupNewAccountNotice = "It is better to use a new Cloudflare account!"
    override val signupNoticeTitle = "Notice"
    override val signupNoticeAcknowledge = "Got it"
    override val signupStep1Title = "1. Cloudflare Login & Create Token"
    override val signupStep1Hint = "Sign in to Cloudflare inside the app, create PalaNG-Deployer-Token, and copy it."
    override val signupOpenInAppBrowser = "Open Cloudflare In-App"
    override val signupOpenExternalBrowser = "Open in Browser"
    override val signupWebTitle = "Cloudflare Login"
    override val signupWebHint = "After creating your token, tap Copy and then tap the button below."
    override val signupWebDonePaste = "Token Copied • Continue"
    override val signupWebClearSession = "New Account (Clear Session)"
    override val signupStep2Title = "2. Verify & Register Token"
    override val signupTokenLabel = "Cloudflare API Token"
    override val signupTokenPlaceholder = "Paste API Token"
    override val signupPasteToken = "Paste from Clipboard"
    override val signupVerifyAction = "Verify Token & Load Account"
    override val signupVerifying = "Verifying token..."
    override val signupVerifiedStatus = "Verified"
    override val signupAccountId = "Account ID"
    override val signupAccountName = "Account Name"
    override val signupStep3Title = "3. Worker Setup & Microsoft Azure Region"
    override val signupProtocolLabel = "Protocol / Worker"
    override val signupPresetAmir1 = "AMIR1 (UUID)"
    override val signupPresetAmir2 = "AMIR2 (Secret)"
    override val signupPresetAmir21 = "AMIR2.1 (NAT64)"
    override val signupPresetAmir4 = "AMIR4"
    override val signupPresetRftp1 = "RFTPv1 (Mux)"
    override val signupPresetCustom = "Custom URL"
    override val signupWorkerNameLabel = "Worker Name"
    override val signupWorkerUrlLabel = "GitHub Worker URL"
    override val signupUuidLabel = "UUID (for AMIR1)"
    override val signupUuidHint = "Enter a valid UUID for AMIR1 (blank generates one automatically)."
    override val signupGenerateUuidDesc = "Generate random UUID"
    override val signupSecretLabel = "1+ digit Secret (AMIR2 / AMIR2.1 / AMIR4)"
    override val signupSecretHint = "Enter a secret for AMIR2 / AMIR2.1 / AMIR4 (only the worker secret is updated)."
    override val signupProxyIpLabel = "Proxy IP (optional for AMIR2 / AMIR2.1 / AMIR4)"
    override val signupAzureLabel = "Microsoft Azure Location"
    override val signupAzureSearchHint = "Search Azure country or region..."
    override val signupCustomAzureLabel = "Custom Azure Region (optional)"
    override val signupDeployAction = "Deploy Worker + Key & QR"
    override val signupDeploying = "Deploying..."
    override val signupStageVerifying = "Verifying Cloudflare Token..."
    override val signupStageFetching = "Fetching worker script from GitHub..."
    override val signupStageSubdomain = "Preparing workers.dev subdomain..."
    override val signupStageDeploying = "Uploading worker with Azure placement..."
    override val signupStageEnabling = "Enabling workers.dev route..."
    override val signupSuccessTitle = "Worker Deployed Successfully"
    override val signupWorkerLinkLabel = "Worker URL"
    override val signupPlacementLabel = "Placement"
    override val signupConfigKeyLabel = "Config Key"
    override val signupQrLabel = "Config QR Code"
    override val signupAddAndActivateAction = "Add & Activate Config"
    override val signupImportedAndActiveToast = "Config added & activated — ready to connect!"
    override val signupTokenPastedToast = "Token pasted from clipboard"
    override val signupNoTokenInClipboardToast = "Clipboard is empty"
    override val signupSavedInSubscriptionLabel = "Auto-saved in new subscription"
    override val signupGoConnectAction = "Go to Connect"
    override val signupViewConfigsAction = "Configs"
    override val settingsTitle = "Settings"
    override val settingsTunnelModeTitle = "Connection Mode"
    override val settingsTunnelModeHint = "Choose between full system VPN + SOCKS5 or local SOCKS5 proxy only."
    override val settingsDisconnectToSwitchMode = "Disconnect first to switch connection mode."
    override val settingsAllowLanTitle = "Allow Connections from the LAN"
    override val settingsAllowLanSubtitle = "Allow other devices on your local Wi-Fi / Hotspot network to connect via SOCKS5 & HTTP proxies (0.0.0.0)."
    override val settingsAllowLanAddressLabel = "LAN Proxy Addresses"
    override val settingsLocalProxiesLabel = "Local Proxy Endpoints"
    override val settingsLocalPortsTitle = "Local Proxy Ports"
    override val settingsLocalPortsSubtitle = "Customize SOCKS5 (default 40446) and HTTP (default 40445) ports. If a port is in use, PalaNG asks for your permission before switching."
    override val settingsSocksPortLabel = "SOCKS5 Port"
    override val settingsHttpPortLabel = "HTTP Port"
    override val settingsPortsResetAction = "Reset Defaults"
    override val settingsPortsSaveAction = "Save & Apply Ports"
    override val settingsPortsSavedToast = "Local proxy ports updated"
    override val settingsPortsInvalidToast = "Ports must be between 1024–65535 and distinct"
    override val portConflictTitle = "Port Already in Use"
    override val portConflictBodySocks = "SOCKS5 port %d is currently used by another app. Allow PalaNG to switch to an available port?"
    override val portConflictBodyHttp = "HTTP port %d is currently used by another app. Allow PalaNG to switch to an available port?"
    override val portConflictBodyBoth = "SOCKS5 port %d and HTTP port %d are currently in use. Allow PalaNG to switch to available ports?"
    override val portConflictSuggestedHint = "Suggested free port(s) — you can customize before confirming:"
    override val portConflictConfirmConnect = "Change Port & Connect"
    override val portConflictConfirmSave = "Change & Save Port"
    override val settingsUpstreamTitle = "Upstream Proxy"
    override val settingsUpstreamSubtitle = "Psiphon-style: route PalaNG's tunnel connection through an upstream HTTP or SOCKS5 proxy."
    override val settingsUpstreamTypeLabel = "Proxy Type"
    override val settingsUpstreamHostHint = "Host or IP"
    override val settingsUpstreamPortHint = "Port"
    override val settingsUpstreamAuthOptional = "Authentication (Optional)"
    override val settingsUpstreamUserHint = "Username"
    override val settingsUpstreamPassHint = "Password"
    override val settingsUpstreamSaveApply = "Save & Apply Upstream Proxy"
    override val settingsUpstreamSavedToast = "Upstream proxy settings saved"
    override val settingsUpstreamInvalidToast = "Invalid proxy host or port (1–65535)"
    override val settingsTlsFragmentTitle = "TLS Fragment"
    override val settingsTlsFragmentSubtitle = "Splits the TLS ClientHello into small fragments to bypass SNI DPI throttling and improve stability"
    override val settingsTlsFragmentModeLabel = "Fragment Mode (Packets)"
    override val settingsTlsFragmentModeHello = "TLS Hello"
    override val settingsTlsFragmentModeTcp = "TCP 1-3"
    override val settingsTlsFragmentLengthLabel = "Chunk Length (bytes, e.g. 10-20)"
    override val settingsTlsFragmentIntervalLabel = "Interval (ms, e.g. 5-10)"
    override val settingsTlsFragmentResetAction = "Default"
    override val settingsTlsFragmentSaveApply = "Save & Apply Fragment"
    override val settingsTlsFragmentSavedToast = "TLS Fragment settings saved"
    override val settingsTlsFragmentInvalidToast = "Invalid length (1–1024) or interval (0–500) range"
    override val tlsFragmentScannerAction = "Scan Fastest Fragment"
    override val tlsFragmentScannerTitle = "TLS Fragment Speed Scanner"
    override val tlsFragmentScannerSubtitle = "Benchmarks curated fragment modes, lengths, and intervals on your network and auto-applies the fastest"
    override val tlsFragmentScannerTargetLabel = "Target"
    override val tlsFragmentScannerAutoApply = "Auto-apply the fastest preset when scan finishes"
    override val tlsFragmentScannerStart = "Start Fragment Scan"
    override val tlsFragmentScannerStop = "Stop"
    override val tlsFragmentScannerScanning = "Testing presets..."
    override val tlsFragmentScannerNoResults = "Tap Start Fragment Scan to discover the fastest TLS Fragment preset for your network."
    override val tlsFragmentScannerApplyAction = "Apply"
    override val tlsFragmentScannerApplyFastest = "Apply Fastest"
    override val tlsFragmentScannerAppliedToast = "TLS Fragment applied"
    override val tlsFragmentScannerAutoAppliedBanner = "Fastest TLS Fragment preset automatically applied and enabled"
    override val tlsFragmentHomeOffHint = "Enable or scan TLS Fragment to bypass SNI throttling"
    override val settingsRoutingSection = "Network & Routing"
    override val settingsAppSection = "App & Updates"
    override val subAllLabel = "All"
    override val subUncategorizedLabel = "Manual"
    override val subNewAction = "New Group"
    override val subDialogCreateTitle = "New Subscription / Group"
    override val subDialogEditTitle = "Edit Subscription / Group"
    override val subNameHint = "Subscription / Group Name"
    override val subUrlHint = "HTTPS Subscription URL (Optional)"
    override val subUrlOptionalHint = "Leave blank for a local category, or enter an HTTPS link to fetch configs."
    override val subCategoryLabel = "Subscription / Category"
    override val subUpdateAction = "Update Subscription"
    override val subUpdating = "Updating subscription..."
    override val subUpdatedToast = "Subscription updated"
    override val subUpdateFailedToast = "Failed to fetch subscription"
    override val subDeleteTitle = "Delete Group"
    override val subDeleteOnlyGroup = "Delete group only (keep configs)"
    override val subDeleteWithConfigs = "Delete group and its configs"
    override val subEmptyCategory = "No configs in this category yet."
    override val connectFastestAction = "Fastest"
    override val findingFastestLabel = "Finding fastest..."
    override val fastestConnectedToast = "Connecting to fastest config"
    override val noWorkingConfigToast = "No working config responded"
    override val removeDeadConfigsAction = "Remove Failed"
    override val removedDeadConfigsToast = "Removed failed configs"
    override val sortedByLatencyToast = "Sorted configs by lowest delay"
    override val cleanIpScannerAction = "Scan Clean IP"
    override val cleanIpScannerTitle = "Cloudflare Clean IP Scanner"
    override val cleanIpScannerSubtitle = "Benchmarks real TLS handshake latency across Cloudflare edge ranges on your current ISP"
    override val cleanIpScannerStart = "Start Quick Scan"
    override val cleanIpScannerStop = "Stop"
    override val cleanIpScannerScanning = "Scanning..."
    override val cleanIpScannerNoResults = "Tap Start Quick Scan to discover the fastest Clean IPs."
    override val cleanIpApplyActive = "Apply Active"
    override val cleanIpApplyAll = "Apply All"
    override val cleanIpAppliedToast = "Clean IP applied"
    override val settingsBypassIranTitle = "Bypass Iranian Domains (.ir)"
    override val settingsBypassIranSubtitle = "Route .ir domains and major domestic services directly without passing through the tunnel"
    override val perAppPresetIranApps = "Auto-Select Iranian & Banking Apps"
    override val perAppPresetIranApplied = "Iranian/banking apps selected for bypass"
    override val perAppPresetIranNoneFound = "No known Iranian/banking apps detected"
    override val settingsReliabilitySection = "Reliability & Smart Connect"
    override val settingsAutoReconnectTitle = "Auto-Reconnect on Network Switch"
    override val settingsAutoReconnectSubtitle = "Automatically re-establish the tunnel when switching between Wi-Fi and Mobile Data"
    override val settingsAutoFailoverTitle = "Auto-Failover to Next Config"
    override val settingsAutoFailoverSubtitle = "If the active config fails to connect, automatically try the next available config"
    override val settingsBackupTitle = "Backup & Restore (JSON)"
    override val settingsBackupSubtitle = "Export or restore all configs, subscriptions, and preferences in a single JSON file"
    override val settingsBackupExport = "Export Backup"
    override val settingsBackupImport = "Restore Backup"
    override val settingsBackupExportedToast = "Backup saved successfully"
    override val settingsBackupImportedToast = "Backup restored successfully"
    override val settingsBackupFailedToast = "Backup operation failed"
    override val vpnRestartingOnChangeToast = "Settings updated • Restarting VPN..."
    override val settingsLogsTitle = "Live Engine Logs"
    override val settingsLogsSubtitle = "View real-time connection logs and technical diagnostics"
    override val settingsLogsCountSuffix = "logs"
    override val logsBackAction = "Back"
    override val copyLogsAction = "Copy"
    override val logsCopiedToast = "Logs copied to clipboard"
    override val guideTitle = "Complete PalaNG Guide"
    override val guideSubtitle = "Simple step-by-step help for connecting, creating free servers, and troubleshooting"
    override val guideExpandAll = "Expand all"
    override val guideCollapseAll = "Collapse all"
    override val settingsPlayStoreTitle = "Install on Google Play"
    override val settingsPlayStoreSubtitle = "Install or update the official PalaNG app on Google Play, or share the install link with friends"
    override val settingsPlayStoreOpenAction = "Open Google Play"
    override val settingsPlayStoreShareAction = "Share Link"
    override val settingsPlayStoreCopiedToast = "Google Play link copied"
    override val settingsPlayStoreOpenErrorToast = "Could not open Google Play"
    override val settingsPlayStoreShareChooser = "Share PalaNG install link"
    override val guideOpenPlayStoreChip = "Google Play"
    override val settingsWebCamoTitle = "PalaNG NOVA Anti-DPI Engine"
    override val settingsWebCamoSubtitle = "HTTP/2 Full-Duplex X-STREAM (zero WebSocket), Cloudflare Multi-Port HTTPS Hopping, Hybrid Record+TCP Desync, Trojan-Web & Ghost-Framing"
    override val settingsWebCamoLevelLabel = "Anti-DPI Engine Mode"
    override val settingsWebCamoLevelAuto = "Auto-Detect Speed (DL + UL)"
    override val settingsWebCamoLevelLight = "Light (Fast)"
    override val settingsWebCamoLevelBalanced = "Balanced"
    override val settingsWebCamoLevelStrict = "Strict"
    override val settingsWebCamoLevelWarfare = "Chameleon (Max)"
    override val settingsWebCamoHedgedRaceTitle = "Staggered Hedged Racing (Phantom Race)"
    override val settingsWebCamoHedgedRaceSubtitle = "Races 2-3 distinct routes with 180-350ms stagger; first to complete TLS + WS 101 wins immediately to eliminate stalls and packet loss"
    override val settingsWebCamoSubnetDivTitle = "Cloudflare /24 Subnet Diversity"
    override val settingsWebCamoSubnetDivSubtitle = "Spreads connections across 10 independent Cloudflare /24 prefixes so throttling on one IPv4 block cannot slow your tunnel"
    override val settingsWebCamoIpv6EscapeTitle = "IPv6 Escape Hatch (Dual-Stack)"
    override val settingsWebCamoIpv6EscapeSubtitle = "When your ISP provides IPv6, races Cloudflare IPv6 edge alongside IPv4 to bypass congested IPv4 CGNAT and shapers"
    override val settingsWebCamoSniSplitTitle = "Chameleon Multi-Cut SNI Split"
    override val settingsWebCamoSniSplitSubtitle = "Dynamically splits ClientHello across 2-4 shifting TLS records (pre-SNI + inside hostname) only when needed, with zero post-handshake overhead"
    override val settingsWebCamoForceSniTitle = "Force Chameleon SNI Split Always"
    override val settingsWebCamoForceSniSubtitle = "Enable only if your carrier blocks plain SNI on every domain"
    override val settingsWebCamoIpQuarantineTitle = "Active Stall-Breaker & /24 Guard"
    override val settingsWebCamoIpQuarantineSubtitle = "Detects live upload/download stalls and low sustained KB/s per /24 subnet, immediately quarantining and evicting dead pooled sockets"
    override val settingsWebCamoCoverTrafficTitle = "Calm Background Web Cover (Optional)"
    override val settingsWebCamoCoverTrafficSubtitle = "Optionally sends a light browser request every ~40s (OFF by default for peak speed)"
    override val settingsWebCamoPacketShapingTitle = "Zero-Sleep Randomized Burst Framing"
    override val settingsWebCamoPacketShapingSubtitle = "Randomizes 12-56 KB frames with zero artificial sleeps to preserve full upload and download speed"
    override val settingsWebCamoPoolRecycleTitle = "Calm Anti-Throttle Socket Pool"
    override val settingsWebCamoPoolRecycleSubtitle = "Refreshes aging idle connections smoothly without flooding carrier CGNAT tables"
    override val settingsWebCamoCoverPathLabel = "Custom Cover Page Path (Optional)"
    override val settingsWebCamoCoverPathHint = "e.g. /index.html or leave blank for default"
    override val settingsWebCamoSaveApply = "Save & Apply"
    override val settingsWebCamoSavedToast = "Anti-DPI engine settings saved and applied"
    override val webCamoHomeOffHint = "OFF (Baseline direct) • Tap Auto-Detect below to benchmark real Download & Upload speed"
    override val webCamoHomeActivePill = "Phantom"
    override val webCamoHomeAutoPill = "Auto Anti-DPI"
    override val webCamoHomeWarfarePill = "Chameleon Max"
    override val webCamoHomeConfigureAction = "Anti-DPI Settings"
    override val webCamoLiveTelemetryLabel = "Live Anti-DPI Engine Stats"
    override val settingsWebCamoHydraTitle = "Hydra Multi-/24 Pool Striping"
    override val settingsWebCamoHydraSubtitle = "Pins each pre-warmed pool slot to a strictly distinct Cloudflare /24 subnet so parallel app flows bypass single-IPv4 throttles"
    override val settingsWebCamoMssUploadTitle = "MSS Upload Shield (Anti-Throttle)"
    override val settingsWebCamoMssUploadSubtitle = "Flushes upload chunks in 1.3-3.8 KB MSS-aligned frames to prevent asymmetric carrier upload tail-drop and blackholing"
    override val settingsWebCamoTrojanPreludeTitle = "Trojan-Web Same-Socket HTTP Prelude"
    override val settingsWebCamoTrojanPreludeSubtitle = "Fetches a real Chrome GET / keep-alive page on the same TLS socket before upgrading to WebSocket so DPI classifies the flow as ordinary web browsing"
    override val settingsWebCamoGhostMorphTitle = "Ghost-Framing Anti-TLS-in-TLS Morph"
    override val settingsWebCamoGhostMorphSubtitle = "Coalesces random RFC 6455 PONG chaff and splits the first 4 packets inside the same write buffer to destroy TLS-in-TLS size fingerprints with zero sleep"
    override val settingsWebCamoZapretByte1Title = "Zapret 1+SNI Atomic Desync"
    override val settingsWebCamoZapretByte1Subtitle = "Splits ClientHello at byte 1-2 plus inside the SNI hostname using single-write atomic TLS records to defeat strict SNI DPI"
    override val settingsWebCamoMultiPortTitle = "Cloudflare Multi-Port HTTPS Hopping"
    override val settingsWebCamoMultiPortSubtitle = "Rotates across official Cloudflare HTTPS ports (8443, 2053, 2083, 2087, 2096, 443) to escape port-443 carrier stateful DPI throttlers"
    override val settingsWebCamoH2StreamTitle = "NOVA HTTP/2 Full-Duplex X-STREAM (Zero-WS)"
    override val settingsWebCamoH2StreamSubtitle = "Negotiates real ALPN h2 and streams over a standard padded HTTP/2 POST /api/v2/stream with zero WebSocket Upgrade (requires newly deployed Worker; auto-falls back to WS if older)"
    override val settingsWebCamoHybridDesyncTitle = "Hybrid TLS Record + TCP Segment Desync"
    override val settingsWebCamoHybridDesyncSubtitle = "Splits ClientHello at both the TLS record layer and across 2 TCP segments inside the SNI with 1-2ms micro-jitter while keeping TLS 1.3 transcript hashes 100% valid"
    override val settingsWebCamoSpeedtestTlsTitle = "Speedtest TLS 1.3 Mimic + Mirror-Decoy"
    override val settingsWebCamoSpeedtestTlsSubtitle = "Pins TLSv1.3 + TLS_AES_128_GCM_SHA256 + http/1.1 ALPN and runs an async real www.speedtest.net (200 OK) warmup on the exact same Cloudflare Clean IP"
    override val settingsWebCamoCaseSniTitle = "Case-Mutated SNI Cloaking (Www / WoRkErS)"
    override val settingsWebCamoCaseSniSubtitle = "Randomizes ASCII casing in TLS SNI (like Www.speedtest.net or WoRkErS.dEv) to evade exact-case DPI filters while remaining 100% RFC 6066 compliant"
    override val settingsWebCamoFrontingTitle = "Direct Decoy-SNI Fronting (www.speedtest.net)"
    override val settingsWebCamoFrontingSubtitle = "Sends a whitelisted Cloudflare SNI in TLS ClientHello while routing your Worker Host inside encrypted HTTP (auto-heals silently on HTTP 403/421 for free workers.dev)"
    override val settingsWebCamoFrontingSniLabel = "Decoy SNI / Mirror-Decoy Domain"
    override val settingsWebCamoFrontingSniHint = "e.g. www.speedtest.net"
    override val homeQuickToolsTitle = "Quick Route Controls"
    override val homeMoreToolsLabel = "More Tools (Fragment & Telegram)"
    override val settingsAdvancedEngineTitle = "Advanced Engine Parameters"
    override val settingsAdvancedEngineSubtitle = "Low-level transport, port hopping, framing & pool controls"
    override val autoDetectAction = "Auto-Detect NOVA Speed"
    override val autoDetectTitle = "NOVA Speed-Verified Auto-Detect (DL + UL)"
    override val autoDetectSubtitle = "Benchmarks 7 breakthrough strategies (Speedtest TLS 1.3 Mimic, Direct Fronting, HTTP/2 X-STREAM, Hybrid Record+TCP Desync, MSS Upload Shield, TCP Frag, Direct Baseline) with real Download + Upload + Ping"
    override val autoDetectStartAction = "Test Download, Upload & Auto-Select"
    override val autoDetectStopAction = "Stop Test"
    override val autoDetectScanning = "Testing real Ping, Download & Upload across 7 modes..."
    override val autoDetectAutoApplyLabel = "Auto-apply fastest Download & Upload mode when finished"
    override val autoDetectNoResults = "Because ping alone can be misleading, this benchmarks real Download & Upload speed across all 7 modes and picks the true fastest."
    override val autoDetectNoneReachable = "No mode responded. Check your internet, active config, or Clean IP."
    override val autoDetectNoProfile = "Please select an active config first."
    override val autoDetectWinnerTag = "FASTEST"
    override val autoDetectApplyAction = "Apply"
    override val autoDetectAppliedToast = "Activated fastest mode"
    override val autoDetectAutoAppliedBanner = "Fastest verified Download & Upload mode activated"
    override val autoDetectUnreachable = "No reply"
    override val speedTestTitle = "Real Download & Upload Speed Test"
    override val speedTestHint = "Measures live Ping, Download & Upload throughput through your tunnel"
    override val speedTestStartAction = "Test Download & Upload"
    override val speedTestRetestAction = "Retest"
    override val speedTestStopAction = "Stop"
    override val speedTestStagePing = "Measuring real ping..."
    override val speedTestStageDownload = "Testing download speed..."
    override val speedTestStageUpload = "Testing upload speed..."
    override val speedTestFailed = "Speed test failed"
}
