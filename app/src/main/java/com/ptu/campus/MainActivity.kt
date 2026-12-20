package com.ptu.campus

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.pickup.PickupDestination
import com.ptu.campus.pickup.PickupLauncher
import com.ptu.campus.ui.AgreementFullScreen
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.ActivationGate
import com.ptu.campus.ui.MainTab
import com.ptu.campus.ui.OnboardingOverlay
import com.ptu.campus.ui.PtuTheme
import com.ptu.campus.ui.RemoteDialogs
import com.ptu.campus.ui.Route
import com.ptu.campus.ui.screens.AboutScreen
import com.ptu.campus.ui.screens.AssignmentsScreen
import com.ptu.campus.ui.screens.CalendarScreen
import com.ptu.campus.ui.screens.CampusNetScreen
import com.ptu.campus.ui.screens.ChaoxingScreen
import com.ptu.campus.ui.screens.ClassroomScreen
import com.ptu.campus.ui.screens.CpdailyScreen
import com.ptu.campus.ui.screens.ExamScreen
import com.ptu.campus.ui.screens.ExpressScreen
import com.ptu.campus.ui.screens.FontPickerScreen
import com.ptu.campus.ui.screens.GradesScreen
import com.ptu.campus.ui.screens.IdentityScreen
import com.ptu.campus.ui.screens.ImportScreen
import com.ptu.campus.ui.screens.JwScreen
import com.ptu.campus.ui.screens.LibraryLoginScreen
import com.ptu.campus.ui.screens.LibraryScreen
import com.ptu.campus.ui.screens.LicensesScreen
import com.ptu.campus.ui.screens.LifeScreen
import com.ptu.campus.ui.screens.MeScreen
import com.ptu.campus.ui.screens.NfcScreen
import com.ptu.campus.ui.screens.PangguaiScreen
import com.ptu.campus.ui.screens.PerfectCampusScreen
import com.ptu.campus.ui.screens.PickupScreen
import com.ptu.campus.ui.screens.StudyScreen
import com.ptu.campus.ui.screens.TimetableScreen
import com.ptu.campus.ui.screens.TodoScreen
import com.ptu.campus.ui.screens.WidgetPreviewScreen
import com.ptu.campus.ui.screens.WidgetsScreen
import com.ptu.campus.ui.screens.YktScreen
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private var routeState by mutableStateOf<String?>(null)
    private var portalUrlState by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        routeState = intent?.getStringExtra("route")
        portalUrlState = intent?.getStringExtra("portal_url").orEmpty()
        handlePickupIntent(intent)
        setContent {
            val data = vm.data
            PtuTheme(data.themeMode, data.uiStyle, data.fontStyle, data.userFonts) {
                RemoteDialogs(vm) {
                    // 激活码门禁（v1.7.0）：本地没有记录或已过有效期时先拦住，激活后自动放行。
                    LaunchedEffect(Unit) { vm.refreshActivation() }
                    if (vm.activationRequired) {
                        ActivationGate(vm)
                    } else {
                        AppRoot(vm, routeState, portalUrlState) { routeState = null; portalUrlState = "" }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 回到前台时按 10 分钟节流静默复核一次有效期；离线/接口异常时保持本地记录不动。
        runCatching { vm.refreshActivation() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        routeState = intent.getStringExtra("route")
        portalUrlState = intent.getStringExtra("portal_url").orEmpty()
        handlePickupIntent(intent)
    }

    private fun handlePickupIntent(intent: Intent?) {
        val key = intent?.getStringExtra(PickupLauncher.EXTRA_DESTINATION) ?: return
        intent.removeExtra(PickupLauncher.EXTRA_DESTINATION)
        val dest = PickupDestination.fromKey(key) ?: return
        PickupLauncher.open(this, dest)
    }
}

@Composable
private fun AppRoot(vm: AppViewModel, externalRoute: String?, externalPortalUrl: String = "", onConsumeRoute: () -> Unit) {
    val pages = remember { mutableStateListOf<Route>() }
    // 新保存键隔离旧四 / 六 Tab 索引；恢复旧索引会把「我的」等误映射到新加的「课表」。
    var tab by rememberSaveable(key = "five_tab_navigation_v1") { mutableIntStateOf(MainTab.HOME) }
    val p = PtuTheme.palette
    val t = PtuTheme.tokens

    // 打开 App 静默补一次自动同步（距上次超过 15 分钟才跑）
    LaunchedEffect(Unit) { vm.foregroundAutoSync() }
    // 首次打开（或数据为空时）弹一次新手引导；跳过后不再打扰。
    LaunchedEffect(Unit) { vm.maybeShowOnboarding() }

    LaunchedEffect(externalRoute) {
        if (externalRoute != null) {
            pages.clear()
            tab = 0
            when (externalRoute) {
                "campusnet" -> pages.add(Route.CampusNet)
                "assignments" -> pages.add(Route.Assignments)
                "exams" -> pages.add(Route.Exams)
                "timetable", "schedule", "courses" -> pages.add(Route.Timetable)
                "todo", "todos" -> pages.add(Route.Todo())
                "classrooms" -> pages.add(Route.Rooms)
                "chaoxing" -> pages.add(Route.Chaoxing)
                "jw" -> pages.add(Route.Jw)
                "library", "lib" -> pages.add(Route.Library)
                "grades", "grade" -> pages.add(Route.Grades)
                "ykt", "card" -> pages.add(Route.Ykt)
                "nfc" -> pages.add(Route.Nfc)
                "wanxiao", "perfectcampus" -> pages.add(Route.PerfectCampus)
                "pangguai" -> pages.add(Route.Pangguai)
                "express", "parcels" -> pages.add(Route.Express)
                "identity" -> pages.add(Route.Identity)
                "payment", "paycode" -> pages.add(Route.Payment)
            "pickup" -> pages.add(Route.PickupCodes)
            "health", "synchealth" -> pages.add(Route.SyncHealth)
            "diagnostics", "diag" -> pages.add(Route.Diagnostics)
            "cpdaily" -> pages.add(Route.Cpdaily)
                "portal" -> pages.add(Route.WebLogin(com.ptu.campus.data.WebLoginKind.PORTAL, externalPortalUrl))
                "timetable", "schedule" -> tab = MainTab.TIMETABLE
                else -> when {
                    externalRoute.startsWith("assignment:") -> pages.add(Route.Todo(externalRoute.removePrefix("assignment:")))
                    externalRoute.startsWith("exam:") -> pages.add(Route.Todo(externalRoute.removePrefix("exam:")))
                }
            }
            onConsumeRoute()
        }
    }
    val savedTabs = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun back() {
        if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex)
    }
    fun open(route: Route) {
        when {
            route is Route.Tab && route.index in TABS.indices -> {
                pages.clear()
                tab = route.index
            }
            // 课表是常驻页签：首页、学习页和教务页的入口都切到这里，不再压入无底栏副页。
            route is Route.Timetable -> {
                pages.clear()
                tab = MainTab.TIMETABLE
            }
            pages.lastOrNull() != route -> pages.add(route)
        }
    }
    BackHandler(enabled = pages.isNotEmpty()) { back() }

    com.ptu.campus.ui.WallpaperBackdrop(data = vm.data, modifier = Modifier.fillMaxSize()) {
        // 旧版本可能恢复 4/5；显式回首页，避免钳制到 3 而误进「我的」。
        val selectedTab = tab.takeIf { it in TABS.indices } ?: 0
        Crossfade(
            targetState = pages.lastOrNull(),
            modifier = Modifier.fillMaxSize(),
            animationSpec = tween(durationMillis = t.motion.normalMs),
            label = "page_switch",
        ) { route ->
            if (route == null) {
                HomeScaffold(
                    selectedTab,
                    onSelect = { tab = it.takeIf { index -> index in TABS.indices } ?: 0 },
                    vm = vm,
                    onOpen = ::open,
                    savedTabs = savedTabs,
                )
            } else {
                PageHost(route, vm = vm, onBack = ::back, onOpen = ::open)
            }
        }
        val snack = vm.snack
        if (snack != null) {
            LaunchedEffect(snack) {
                delay(2400)
                vm.clearNote()
            }
            val bottomOffset = if (pages.isEmpty()) 88.dp else t.spacing.lg
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = bottomOffset, start = t.spacing.lg, end = t.spacing.lg),
                shape = RoundedCornerShape(t.radii.medium),
                containerColor = p.text,
                contentColor = p.bg,
            ) {
                Text(
                    snack,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (vm.showOnboarding) {
            OnboardingOverlay(
                data = vm.data,
                onOpen = ::open,
                onDismiss = { vm.dismissOnboarding() },
            )
        }
    }
}

private data class TabSpec(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

private val TABS = listOf(
    TabSpec("首页", Icons.Outlined.Home, Icons.Filled.Home),                   // MainTab.HOME
    TabSpec("课表", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth), // MainTab.TIMETABLE
    TabSpec("学习", Icons.Outlined.School, Icons.Filled.School),               // MainTab.STUDY
    TabSpec("生活", Icons.Outlined.GridView, Icons.Filled.GridView),           // MainTab.LIFE
    TabSpec("我的", Icons.Outlined.Person, Icons.Filled.Person),               // MainTab.ME
)

@Composable
private fun HomeScaffold(
    tab: Int,
    onSelect: (Int) -> Unit,
    vm: AppViewModel,
    onOpen: (Route) -> Unit,
    savedTabs: androidx.compose.runtime.saveable.SaveableStateHolder,
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Crossfade(
                targetState = tab,
                animationSpec = tween(durationMillis = PtuTheme.tokens.motion.normalMs),
                label = "tab_switch",
            ) { selectedTab ->
                savedTabs.SaveableStateProvider(selectedTab) {
                    when (selectedTab) {
                        MainTab.HOME -> com.ptu.campus.ui.screens.HomeScreen(vm, onOpen, onSelectTab = onSelect)
                        MainTab.TIMETABLE -> TimetableScreen(vm, onOpen)
                        MainTab.STUDY -> StudyScreen(vm, onOpen)
                        MainTab.LIFE -> LifeScreen(vm, onOpen)
                        MainTab.ME -> MeScreen(vm, onOpen)
                        else -> com.ptu.campus.ui.screens.HomeScreen(vm, onOpen, onSelectTab = onSelect)
                    }
                }
            }
        }
        BottomBar(
            tab = tab,
            onSelect = onSelect,
        )
    }
}

@Composable
private fun BottomBar(tab: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = PtuTheme.palette
    val tokens = PtuTheme.tokens
    val shape = RoundedCornerShape(tokens.radii.sheet)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = tokens.spacing.md, vertical = tokens.spacing.xs),
        shape = shape,
        color = p.surface,
        border = BorderStroke(1.dp, p.line),
        shadowElevation = if (p.dark) tokens.spacing.xxs else tokens.spacing.xs,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = tokens.spacing.xs, vertical = tokens.spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TABS.forEachIndexed { i, spec ->
                val sel = i == tab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = tokens.spacing.touch)
                        .clip(RoundedCornerShape(tokens.radii.medium))
                        .background(if (sel) p.accentSoft else Color.Transparent)
                        .selectable(
                            selected = sel,
                            onClick = { onSelect(i) },
                            role = Role.Tab,
                        )
                        .semantics {
                            contentDescription = "${spec.label}，底部导航"
                            stateDescription = if (sel) "已选中" else "未选中"
                        }
                        .padding(horizontal = tokens.spacing.xxs, vertical = tokens.spacing.xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (sel) spec.selectedIcon else spec.icon,
                        contentDescription = null,
                        tint = if (sel) p.accent else p.textDim,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.height(tokens.spacing.xxs))
                    Text(
                        spec.label,
                        fontSize = tokens.type.eyebrow,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (sel) p.accent else p.textDim,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun PageHost(route: Route, vm: AppViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    when (route) {
        is Route.Rooms -> ClassroomScreen(vm, onBack) { onOpen(Route.Jw) }
        is Route.CampusNet -> CampusNetScreen(vm, onBack) { url -> onOpen(Route.WebLogin(com.ptu.campus.data.WebLoginKind.PORTAL, url)) }
        is Route.PerfectCampus -> PerfectCampusScreen(vm, onBack, onOpenYkt = { onOpen(Route.Ykt) })
        is Route.Chaoxing -> ChaoxingScreen(vm, onBack) { onOpen(Route.WebLogin(com.ptu.campus.data.WebLoginKind.CHAOXING)) }
        is Route.Jw -> JwScreen(vm, onBack, onOpenRooms = { onOpen(Route.Rooms) }, onOpenTimetable = { onOpen(Route.Timetable) }, onOpenGrades = { onOpen(Route.Grades) })
        is Route.Library -> LibraryScreen(vm, onBack, onOpenLogin = { onOpen(Route.LibraryLogin) })
        is Route.LibraryLogin -> LibraryLoginScreen(vm, onBack)
        is Route.Pangguai -> PangguaiScreen(vm, onBack)
        is Route.Timetable -> TimetableScreen(vm, onOpen, onBack = onBack)
        is Route.Grades -> GradesScreen(vm, onBack)
        is Route.Ykt -> YktScreen(vm, onBack)
        is Route.Nfc -> NfcScreen(vm, onBack, onOpenIdentity = { onOpen(Route.Identity) })
        is Route.Identity -> IdentityScreen(vm, onBack, startOnPayment = false, onOpenNfc = { onOpen(Route.Nfc) })
        is Route.Payment -> IdentityScreen(vm, onBack, startOnPayment = true, onOpenNfc = { onOpen(Route.Nfc) })
        is Route.Import -> ImportScreen(vm, onBack)
        is Route.Calendar -> CalendarScreen(vm, onBack)
        is Route.Assignments -> AssignmentsScreen(vm, onBack) { onOpen(Route.Chaoxing) }
        is Route.Exams -> ExamScreen(vm, onBack, onOpenChaoxing = { onOpen(Route.Chaoxing) }, onOpenJw = { onOpen(Route.Jw) })
        is Route.Todo -> TodoScreen(
            vm, onBack, focusId = route.focusId,
            onOpenAssignments = { onOpen(Route.Assignments) },
            onOpenExams = { onOpen(Route.Exams) },
            onOpenChaoxing = { onOpen(Route.Chaoxing) },
            onOpenImport = { onOpen(Route.Import) },
        )
        is Route.FontPicker -> FontPickerScreen(vm, onBack)
        is Route.Licenses -> LicensesScreen(onBack)
        is Route.SyncHealth -> com.ptu.campus.ui.screens.SyncHealthScreen(vm, onBack, onOpen)
        is Route.Diagnostics -> com.ptu.campus.ui.screens.DiagnosticsScreen(vm, onBack)
        is Route.Widgets -> WidgetsScreen(vm, onBack) { onOpen(Route.WidgetPreview) }
        is Route.PickupCodes -> PickupScreen(onBack)
        is Route.Cpdaily -> CpdailyScreen(onBack)
        is Route.Express -> Column(Modifier.fillMaxSize()) { com.ptu.campus.ui.TopBar("快递物流", onBack = onBack); ExpressScreen(vm, onOpen = { onOpen(it) }) }
        is Route.WidgetPreview -> WidgetPreviewScreen(onBack)
        is Route.About -> AboutScreen(vm, onBack, onOpenLicenses = { onOpen(Route.Licenses) })
        is Route.Agreement -> AgreementFullScreen(com.ptu.campus.ui.Agreement.ASSET_AGREEMENT, "用户协议", onBack)
        is Route.Privacy -> AgreementFullScreen(com.ptu.campus.ui.Agreement.ASSET_PRIVACY, "隐私政策", onBack)
        // 智慧树有独立落地页（账号状态 + 已同步待办 + 退出），网页只作为它内部的一步打开。
        is Route.WebLogin -> if (route.kind == com.ptu.campus.data.WebLoginKind.ZHIHUISHU) {
            com.ptu.campus.ui.screens.ZhihuishuScreen(vm, onBack)
        } else {
            com.ptu.campus.ui.screens.WebLoginScreen(vm, route.kind, onBack, route.url)
        }
        is Route.Tab -> Box(Modifier.fillMaxSize())
    }
}
