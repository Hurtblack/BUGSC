package com.euedrc.bugsc.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.euedrc.bugsc.ui.Mobi
import com.euedrc.bugsc.ui.MobiIconButton
import com.euedrc.bugsc.query.QueryDestination
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
// News and hangar can present full pages inside their section's home route.
private val LocalHomeDetailCount = staticCompositionLocalOf<MutableIntState?> { null }

@Composable
internal fun HidePrimaryNavigationForDetail() {
    val details = LocalHomeDetailCount.current ?: return
    DisposableEffect(details) {
        details.intValue++
        onDispose { details.intValue-- }
    }
}

internal val LocalCompactIos = staticCompositionLocalOf { false }
private val CompactShellPadding = 12.dp
// The narrow host already provides part of the page's horizontal margin.
internal val clientPagePadding
    @Composable get() = if (LocalCompactIos.current) Mobi.PagePadding - CompactShellPadding else Mobi.PagePadding

private val MobiBackground = Color(0xFF060A10)
internal val MobiPanel = Color(0xFF0D1620)
private val MobiCyan = Color(0xFF21D4FF)

internal enum class AppSection(val label: String, val shortLabel: String) {
    TOOLS("工具", "工"),
    NEWS("资讯", "讯"),
    HANGAR("机库", "库"),
    QUERY("查询", "查"),
    PROFILE("个人信息", "我"),
}

internal expect val isIosClient: Boolean
internal expect val showBugTool: Boolean
internal val primarySections = AppSection.entries.filter { it != AppSection.HANGAR || isIosClient }
@Composable
internal expect fun PlatformBuybackPage(owner: AccountSessionOwner, modifier: Modifier)

private enum class ClientPage {
    SECTION_HOME,
    DAILY_WB,
    HANGAR_TIMER,
    MOBI_GUIDE,
    BUG_EXPLORER,
    BLUEPRINTS,
    MISSIONS,
    MINERALS,
    WIKELO,
    SHIPS,
    RSI_HANGAR,
    BUYBACK,
    CHARACTER_REPAIR,
    LEGAL_PRIVACY,
    LEGAL_AGREEMENT,
    LEGAL_DISCLAIMER,
    SCM_LOGIN, SCM_REGISTER, SCM_RESET_PASSWORD, SCM_CHANGE_PASSWORD, SCM_PROFILE,
    MARKET, WAREHOUSE, WAREHOUSE_LOGIN, TRANSACTIONS, TRADE_CREATE, CHAT,
}

@Composable
fun SCMobiGlasApp() = SCMobiGlasApp(ClientOnlineServices.Disabled)

@Composable
fun SCMobiGlasApp(services: ClientOnlineServices) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        ClientDiagnostics.start(services.scm.available || services.catalog.available)
        try {
            val catalog = PackagedDiskCatalog.open()
            for (prepare in listOf(catalog::prepareBlueprints, catalog::prepareMissions, catalog::prepareShips, catalog::prepareComponents)) {
                try {
                    prepare()
                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // A page retries its own domain and reports current-source errors on demand.
                }
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Page entry retries manifest and path initialization.
        }
    }
    MobiTheme(hudOverlays = isIosClient) {
        var selected by rememberSaveable { mutableStateOf(AppSection.TOOLS) }
        var page by rememberSaveable { mutableStateOf(ClientPage.SECTION_HOME) }
        var pageQuery by rememberSaveable { mutableStateOf<String?>(null) }
        var pageMaterialMode by rememberSaveable { mutableStateOf(false) }
        // The same page sessions survive replacing the compact/wide shell on rotation or resize.
        val pageStateHolder = rememberSaveableStateHolder()
        val appScope = rememberCoroutineScope()
        val newsListState = rememberLazyListState()
        val newsFeed = remember(appScope, newsListState) {
            val session = newsFeedSession(appScope)
            NewsFeedOwner(session, newsListState, NewsImageLoader(),
                NewsGalleryActivity(selected == AppSection.NEWS), NewsReaderOwner(appScope), NewsOriginalLink(appScope),
                NewsVerificationOwner(appScope, session))
        }
        DisposableEffect(newsFeed) {
            onDispose { newsFeed.verification.invalidate() }
        }
        LifecycleResumeEffect(newsFeed) {
            newsFeed.activity.setResumed(true)
            onPauseOrDispose { newsFeed.activity.setResumed(false) }
        }
        val shipFitEditors = remember(appScope) { ShipFitEditorOwner(appScope) }
        val wikeloLoader = remember { WikeloCatalogLoader() }
        val accounts = remember(services) { ApplicationAccounts.forServices(services) }
        val guide = remember(services, accounts) { ApplicationGuide.forHost(services, accounts) }
        val selectSection: (AppSection) -> Unit = {
            if (it != AppSection.NEWS) {
                newsFeed.original.invalidate()
                newsFeed.verification.invalidate()
            }
            newsFeed.activity.setNewsSelected(it == AppSection.NEWS)
            selected = it
            page = ClientPage.SECTION_HOME
            pageQuery = null
            pageMaterialMode = false
        }
        Surface(modifier = Modifier.fillMaxSize(), color = MobiBackground) {
            CompositionLocalProvider(
                LocalShipFitEditors provides shipFitEditors,
                LocalWikeloCatalogLoader provides wikeloLoader,
                LocalNewsFeed provides newsFeed,
                LocalGuideOwner provides guide,
            ) {
                BoxWithConstraints {
                    ResponsiveShell(
                        wide = maxWidth >= 720.dp,
                        selected = selected,
                        page = page,
                        pageQuery = pageQuery,
                        pageMaterialMode = pageMaterialMode,
                        onSelect = selectSection,
                        onOpenPage = { target ->
                            if (isIosClient && target == ClientPage.RSI_HANGAR) {
                                pageStateHolder.removeState("hangar")
                                selectSection(AppSection.HANGAR)
                            } else {
                                page = target
                                pageQuery = null
                                pageMaterialMode = false
                            }
                        },
                        onQueryOpen = { destination, query, materialMode ->
                            if (destination == QueryDestination.SHIP && query != null) {
                                pageStateHolder.removeState("query-ship-detail")
                            }
                            page = when (destination) {
                                QueryDestination.BLUEPRINT -> ClientPage.BLUEPRINTS
                                QueryDestination.MISSION -> ClientPage.MISSIONS
                                QueryDestination.SHIP -> ClientPage.SHIPS
                                QueryDestination.WIKELO -> ClientPage.WIKELO
                                QueryDestination.INVENTORY -> ClientPage.RSI_HANGAR
                                QueryDestination.MINING -> ClientPage.MINERALS
                                QueryDestination.MARKET -> ClientPage.MARKET
                                QueryDestination.WAREHOUSE -> ClientPage.WAREHOUSE
                            }
                            pageQuery = query
                            pageMaterialMode = materialMode
                        },
                        onBack = { page = ClientPage.SECTION_HOME; pageQuery = null; pageMaterialMode = false },
                        accounts = accounts,
                        stateHolder = pageStateHolder,
                    )
                }
            }
        }
    }
}

@Composable
private fun ResponsiveShell(
    wide: Boolean,
    selected: AppSection,
    page: ClientPage,
    pageQuery: String?,
    pageMaterialMode: Boolean,
    onSelect: (AppSection) -> Unit,
    onOpenPage: (ClientPage) -> Unit,
    onQueryOpen: (QueryDestination, String?, Boolean) -> Unit,
    onBack: () -> Unit,
    accounts: AccountSessionOwner,
    stateHolder: SaveableStateHolder,
) {
    val homeDetails = remember { mutableIntStateOf(0) }
    val showNavigation = if (isIosClient) page == ClientPage.SECTION_HOME && homeDetails.intValue == 0
        else page != ClientPage.BUYBACK
    Row(modifier = Modifier.fillMaxSize()) {
        if (wide && showNavigation) {
            NavigationRail(
                modifier = Modifier.fillMaxHeight().width(112.dp),
                containerColor = MobiPanel,
                header = {
                    Column(
                        modifier = Modifier.padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BrandMark()
                        Text("SCMobiGlas", style = MaterialTheme.typography.labelSmall, color = MobiCyan)
                    }
                },
            ) {
                Spacer(Modifier.weight(1f))
                primarySections.forEach { section ->
                    NavigationRailItem(
                        selected = selected == section,
                        onClick = { onSelect(section) },
                        icon = { SectionMark(section) },
                        label = { Text(section.label) },
                    )
                }
                Spacer(Modifier.weight(1f))
            }
        }
        // Keep this Column and its one content call at the same composition position.
        Column(modifier = Modifier.weight(1f).fillMaxHeight().then(if (wide) Modifier else Modifier.imePadding())) {
            Box(Modifier.weight(1f).fillMaxWidth().then(if (isIosClient && !wide && showNavigation) Modifier.drawWithContent {
                    drawContent()
                    val top = (size.height - 14.dp.toPx()).coerceAtLeast(0f)
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x9E03070C)),
                        startY = top, endY = size.height), topLeft = androidx.compose.ui.geometry.Offset(0f, top),
                        size = androidx.compose.ui.geometry.Size(size.width, size.height - top))
                } else Modifier)) {
                if (isIosClient && page == ClientPage.SECTION_HOME) {
                    MobiBackdrop(
                        Modifier.matchParentSize().clipToBounds(),
                        ambient = selected == AppSection.TOOLS || selected == AppSection.NEWS,
                        ambientLow = selected == AppSection.PROFILE || selected == AppSection.HANGAR,
                    )
                }
                CompositionLocalProvider(
                    LocalCompactIos provides (isIosClient && !wide),
                    LocalHomeDetailCount provides homeDetails.takeIf { isIosClient },
                ) {
                    SectionContent(
                        stateHolder, selected, page, pageQuery, pageMaterialMode, onOpenPage, onQueryOpen, onBack,
                        accounts, Modifier.fillMaxSize(), wide = wide,
                    )
                }
            }
            if (!wide) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showNavigation,
                    enter = androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.fadeOut(),
                ) { CompactSectionBar(selected, onSelect) }
            }
        }
    }
}

@Composable
internal expect fun CompactSectionBar(selected: AppSection, onSelect: (AppSection) -> Unit)

@Composable
private fun SectionContent(
    stateHolder: SaveableStateHolder,
    section: AppSection,
    page: ClientPage,
    pageQuery: String?,
    pageMaterialMode: Boolean,
    onOpenPage: (ClientPage) -> Unit,
    onQueryOpen: (QueryDestination, String?, Boolean) -> Unit,
    onBack: () -> Unit,
    accounts: AccountSessionOwner,
    modifier: Modifier = Modifier,
    wide: Boolean,
) {
    val querySearch = remember { QueryHomeSearchState() }
    val isSubPage = page != ClientPage.SECTION_HOME
    val scmWorkflow = when (page) {
        ClientPage.SCM_LOGIN, ClientPage.WAREHOUSE_LOGIN -> ClientScmWorkflowRoute.LOGIN
        ClientPage.SCM_REGISTER -> ClientScmWorkflowRoute.REGISTER
        ClientPage.SCM_RESET_PASSWORD -> ClientScmWorkflowRoute.RESET_PASSWORD
        ClientPage.SCM_CHANGE_PASSWORD -> ClientScmWorkflowRoute.CHANGE_PASSWORD
        ClientPage.SCM_PROFILE -> ClientScmWorkflowRoute.PROFILE
        else -> null
    }
    var tradeOffer by remember { mutableStateOf<ClientTradeOffer?>(null) }
    var chatPeer by remember { mutableStateOf<Long?>(null) }
    val businessScope = rememberCoroutineScope()
    val marketOwner = remember(accounts.services.market, accounts.scm.session) {
        ClientMarketOwner(businessScope, accounts.services.market, accounts.scm.session)
    }
    DisposableEffect(marketOwner) { onDispose { marketOwner.close() } }
    Column(
        modifier = modifier.fillMaxSize().padding(
            horizontal = if (wide) 32.dp else CompactShellPadding,
            vertical = if (wide) 20.dp else 6.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (wide) 16.dp else 6.dp),
    ) {
        if (isSubPage && page != ClientPage.DAILY_WB) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val backLabel = if (scmWorkflow != null) "返回账户" else "返回${section.label}"
                if (LocalCompactIos.current) {
                    MobiIconButton("back", backLabel, onBack, modifier = Modifier.size(44.dp), ghost = true)
                } else {
                    androidx.compose.material3.TextButton(onClick = onBack) { Text(backLabel) }
                }
                Text(
                    page.title(),
                    modifier = Modifier.weight(1f),
                    style = if (wide) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        when {
            scmWorkflow != null -> {
                val workflowSession = accounts.scm.session
                val workflowAttempt = remember(accounts, scmWorkflow) { accounts.beginScmWorkflow() }
                ClientScmWorkflowPage(accounts.services.scm.workflows.takeIf { accounts.services.scm.available }, workflowSession, scmWorkflow,
                    modifier = Modifier.weight(1f),
                    onAuthenticated = { if (accounts.acceptScmSession(workflowAttempt, it)) onOpenPage(if (page == ClientPage.WAREHOUSE_LOGIN || section == AppSection.QUERY) ClientPage.WAREHOUSE else ClientPage.SCM_PROFILE) },
                    onLoggedOut = { if (accounts.logoutScmIfCurrent(workflowSession)) onBack() },
                    onNavigate = { onOpenPage(it.page()) }, authenticationKey = workflowAttempt)
            }
            page == ClientPage.MARKET -> stateHolder.SaveableStateProvider("market") {
                ClientMarketPage(accounts.services.market, accounts.scm.session, Modifier.weight(1f),
                    onTrade = if (accounts.services.transactions?.available == true) ({ offer -> tradeOffer = offer; onOpenPage(ClientPage.TRADE_CREATE) }) else null,
                    onContact = if (accounts.services.chat?.available == true) ({ id, _ -> chatPeer = id; onOpenPage(ClientPage.CHAT) }) else null,
                    onPickImage = ::platformPickMarketImage, owner = marketOwner)
            }
            page == ClientPage.WAREHOUSE -> stateHolder.SaveableStateProvider("warehouse") {
                ClientWarehousePage(accounts.services.warehouse, accounts.scm.session, Modifier.weight(1f),
                    onLogin = if (accounts.services.scm.workflows?.available == true) ({ onOpenPage(ClientPage.WAREHOUSE_LOGIN) }) else null)
            }
            page == ClientPage.TRANSACTIONS -> ClientTransactionsPage(accounts.services.transactions, accounts.scm.session, Modifier.weight(1f))
            page == ClientPage.TRADE_CREATE -> {
                val offer = tradeOffer
                if (offer == null) Text("请从市场详情选择挂单后创建交易")
                else ClientTradePage(accounts.services.transactions, accounts.scm.session, offer, Modifier.weight(1f),
                    onOpenTransactions = { onOpenPage(ClientPage.TRANSACTIONS) })
            }
            page == ClientPage.CHAT -> ClientChatPage(accounts.services.chat, accounts.scm.session, Modifier.weight(1f), initialPeer = chatPeer)
            page == ClientPage.LEGAL_PRIVACY || page == ClientPage.LEGAL_AGREEMENT || page == ClientPage.LEGAL_DISCLAIMER -> {
                val document = when (page) {
                    ClientPage.LEGAL_AGREEMENT -> LegalDocument.AGREEMENT
                    ClientPage.LEGAL_DISCLAIMER -> LegalDocument.DISCLAIMER
                    else -> LegalDocument.PRIVACY
                }
                stateHolder.SaveableStateProvider("legal:${document.name}") { LegalPage(document, Modifier.weight(1f)) }
            }
            section == AppSection.TOOLS && page == ClientPage.CHARACTER_REPAIR -> stateHolder.SaveableStateProvider("character-repair") {
                CharacterRepairPage(Modifier.weight(1f))
            }
            section == AppSection.TOOLS && page == ClientPage.DAILY_WB -> stateHolder.SaveableStateProvider("wb") {
                WbPage(modifier = Modifier.weight(1f), onBack = onBack)
            }
            section == AppSection.TOOLS && page == ClientPage.HANGAR_TIMER -> stateHolder.SaveableStateProvider("timer") {
                HangarTimerPage(modifier = Modifier.weight(1f))
            }
            section == AppSection.TOOLS && page == ClientPage.MOBI_GUIDE -> MobiGuidePage(modifier = Modifier.weight(1f))
            section == AppSection.TOOLS && page == ClientPage.BUG_EXPLORER -> stateHolder.SaveableStateProvider("bugs") {
                BugExplorer(store = remember { platformBugStore() }, modifier = Modifier.weight(1f),
                    copyText = ::platformCopyText, openUrl = ::platformOpenUrlAwait)
            }
            section == AppSection.TOOLS -> ToolsHome(
                onOpen = { title ->
                    onOpenPage(
                        when (title) {
                            "每日 WB" -> ClientPage.DAILY_WB
                            "行政机库倒计时" -> ClientPage.HANGAR_TIMER
                            "MobiGuide" -> ClientPage.MOBI_GUIDE
                            "角色修复" -> ClientPage.CHARACTER_REPAIR
                            else -> ClientPage.BUG_EXPLORER
                        },
                    )
                },
                modifier = Modifier.weight(1f),
            )
            section == AppSection.QUERY && page == ClientPage.BLUEPRINTS -> stateHolder.SaveableStateProvider("blueprints") {
                BlueprintCatalogPage(modifier = Modifier.weight(1f), initialQuery = pageQuery, catalogService = accounts.services.catalog)
            }
            section == AppSection.QUERY && page == ClientPage.MISSIONS -> stateHolder.SaveableStateProvider("missions") {
                MissionCatalogPage(modifier = Modifier.weight(1f), initialQuery = pageQuery, catalogService = accounts.services.catalog)
            }
            section == AppSection.QUERY && page == ClientPage.MINERALS -> stateHolder.SaveableStateProvider("minerals") {
                MineralCatalogPage(modifier = Modifier.weight(1f), initialQuery = pageQuery, catalogService = accounts.services.catalog)
            }
            section == AppSection.QUERY && page == ClientPage.WIKELO -> stateHolder.SaveableStateProvider("wikelo") {
                WikeloCatalogPage(modifier = Modifier.weight(1f), initialQuery = pageQuery, initialMaterialMode = pageMaterialMode, catalogService = accounts.services.catalog)
            }
            section == AppSection.QUERY && page == ClientPage.SHIPS && pageQuery != null ->
                stateHolder.SaveableStateProvider("query-ship-detail") {
                    SelectedShipDetail(pageQuery, checkNotNull(LocalShipFitEditors.current), Modifier.weight(1f))
                }
            section == AppSection.QUERY && page == ClientPage.SHIPS -> stateHolder.SaveableStateProvider("ships") {
                ShipCatalogPage(modifier = Modifier.weight(1f), catalogService = accounts.services.catalog)
            }
            section == AppSection.HANGAR && page == ClientPage.BUYBACK && accounts.rsi.session.isLoggedIn -> {
                PlatformBuybackPage(accounts, Modifier.weight(1f))
            }
            section == AppSection.HANGAR || page == ClientPage.RSI_HANGAR -> stateHolder.SaveableStateProvider("hangar") {
                ClientProfile(accounts, Modifier.weight(1f), onOpenPage, inventoryOnly = true)
            }
            section == AppSection.QUERY -> stateHolder.SaveableStateProvider("query-home") {
                QueryHomePage(search = querySearch, onOpen = onQueryOpen, modifier = Modifier.weight(1f),
                    marketAvailable = accounts.services.market?.available == true,
                    warehouseAvailable = accounts.services.warehouse?.available == true)
            }
            section == AppSection.NEWS -> NewsPage(modifier = Modifier.weight(1f))
            else -> stateHolder.SaveableStateProvider("profile") { ClientProfile(accounts, Modifier.weight(1f), onOpenPage) }
        }
    }
}

private fun ClientPage.title(): String = when (this) {
    ClientPage.DAILY_WB -> "每日 WB"
    ClientPage.HANGAR_TIMER -> "行政机库倒计时"
    ClientPage.MOBI_GUIDE -> "MobiGuide"
    ClientPage.BUG_EXPLORER -> "BUG 分享/解决"
    ClientPage.BLUEPRINTS -> "蓝图图鉴"
    ClientPage.MISSIONS -> "任务搜索"
    ClientPage.MINERALS -> "矿物查询"
    ClientPage.WIKELO -> "维克洛兑换"
    ClientPage.SHIPS -> "飞船查找"
    ClientPage.RSI_HANGAR -> "RSI 机库库存"
    ClientPage.BUYBACK -> "回购清单"
    ClientPage.CHARACTER_REPAIR -> "角色修复"
    ClientPage.LEGAL_PRIVACY -> LegalDocument.PRIVACY.documentHeading
    ClientPage.LEGAL_AGREEMENT -> LegalDocument.AGREEMENT.documentHeading
    ClientPage.LEGAL_DISCLAIMER -> LegalDocument.DISCLAIMER.documentHeading
    ClientPage.SCM_LOGIN, ClientPage.WAREHOUSE_LOGIN -> "登录 SCM"
    ClientPage.SCM_REGISTER -> "注册 SCM"
    ClientPage.SCM_RESET_PASSWORD -> "找回 SCM 密码"
    ClientPage.SCM_CHANGE_PASSWORD -> "修改 SCM 密码"
    ClientPage.SCM_PROFILE -> "SCM 资料与签到"
    ClientPage.MARKET -> "SCM 市场"
    ClientPage.WAREHOUSE -> "SCM 个人仓储"
    ClientPage.TRANSACTIONS -> "我的交易"
    ClientPage.TRADE_CREATE -> "核对新交易"
    ClientPage.CHAT -> "我的消息"
    ClientPage.SECTION_HOME -> "工具"
}

private fun ClientScmWorkflowRoute.page() = when (this) {
    ClientScmWorkflowRoute.LOGIN -> ClientPage.SCM_LOGIN
    ClientScmWorkflowRoute.REGISTER -> ClientPage.SCM_REGISTER
    ClientScmWorkflowRoute.RESET_PASSWORD -> ClientPage.SCM_RESET_PASSWORD
    ClientScmWorkflowRoute.CHANGE_PASSWORD -> ClientPage.SCM_CHANGE_PASSWORD
    ClientScmWorkflowRoute.PROFILE -> ClientPage.SCM_PROFILE
}

@Composable
private fun ClientProfile(accounts: AccountSessionOwner, modifier: Modifier, onOpenPage: (ClientPage) -> Unit, inventoryOnly: Boolean = false) {
    val scope = rememberCoroutineScope()
    var exportStatus by rememberSaveable { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val info = remember { clientBuildInfo() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        exportStatus?.let { Text(it) }
        ProfilePage(accounts, Modifier.weight(1f),
            onOpenLegal = { file ->
                LegalDocument.fromFile(file)?.let {
                    onOpenPage(when (it) {
                        LegalDocument.PRIVACY -> ClientPage.LEGAL_PRIVACY
                        LegalDocument.AGREEMENT -> ClientPage.LEGAL_AGREEMENT
                        LegalDocument.DISCLAIMER -> ClientPage.LEGAL_DISCLAIMER
                    })
                }
            },
            onExportDiagnostics = {
                if (!exporting) {
                    exporting = true
                    exportStatus = "正在生成当日日志"
                    scope.launch {
                        try {
                            val text = ClientDiagnostics.export()
                            exportStatus = if (platformShareSupportText(text)) {
                                if (info.platform == "iOS") "已打开系统分享，请自行选择接收方" else "当日日志已复制到剪贴板"
                            } else "无法分享当日日志，请重试"
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { exportStatus = "当日日志导出失败，请重试" }
                        finally { exporting = false }
                    }
                }
            },
            versionLabel = "SCMobiGlas ${info.version} (${info.build}) · ${info.platform}",
            inventoryOnly = inventoryOnly,
            onOpenBuyback = if (inventoryOnly && isIosClient) ({ onOpenPage(ClientPage.BUYBACK) }) else null,
            onOpenInventory = { onOpenPage(ClientPage.RSI_HANGAR) },
            onOpenWarehouse = if (accounts.services.warehouse?.available == true) ({ onOpenPage(ClientPage.WAREHOUSE) }) else null,
            onAssetAction = accounts::performAssetAction,
            assetEnabled = accounts.rsi.inventoryFresh && !accounts.rsi.inventoryLoading,
            assetBusy = accounts.rsi.assetBusy,
            assetStatus = accounts.rsi.assetStatus,
            onOpenScmWorkflow = if (accounts.services.scm.workflows?.available == true) ({ route -> onOpenPage(route.page()) }) else null,
            onOpenTransactions = if (accounts.services.transactions?.available == true) ({ onOpenPage(ClientPage.TRANSACTIONS) }) else null,
            onOpenChat = if (accounts.services.chat?.available == true) ({ onOpenPage(ClientPage.CHAT) }) else null,
        )
    }
}

@Composable
private fun BrandMark() {
    Box(
        modifier = Modifier.size(42.dp).background(MobiCyan.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text("SC", color = MobiCyan, fontWeight = FontWeight.Black)
    }
}

@Composable
internal fun SectionMark(section: AppSection) {
    Text(section.shortLabel, fontWeight = FontWeight.Bold)
}
