package com.ptu.campus

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.School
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ptu.campus.ui.AppViewModel
import com.ptu.campus.ui.AgreementFullScreen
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
import com.ptu.campus.ui.screens.GradesScreen
import com.ptu.campus.ui.screens.IdentityScreen
import com.ptu.campus.ui.screens.ImportScreen
import com.ptu.campus.ui.screens.JwScreen
import com.ptu.campus.ui.screens.NfcScreen
import com.ptu.campus.ui.screens.LifeScreen
import com.ptu.campus.ui.screens.MeScreen
import com.ptu.campus.ui.screens.PerfectCampusScreen
import com.ptu.campus.ui.screens.PickupScreen
import com.ptu.campus.ui.screens.StudyScreen
import com.ptu.campus.ui.screens.YktScreen
import com.ptu.campus.pickup.PickupDestination
import com.ptu.campus.pickup.PickupLauncher
import com.ptu.campus.ui.screens.TimetableScreen
import com.ptu.campus.ui.screens.WidgetPreviewScreen
import com.ptu.campus.ui.screens.WidgetsScreen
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
            PtuTheme(data.themeMode, data.uiStyle) {
                RemoteDialogs(vm) {
                    AppRoot(vm, routeState, portalUrlState) { routeState = null; portalUrlState = "" }
                }
            }
        }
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
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val p = PtuTheme.palette

    // 打开 App 静默补一次自动同步（距上次超过 15 分钟才跑）
    LaunchedEffect(Unit) { vm.foregroundAutoSync() }

    LaunchedEffect(externalRoute) {
        if (externalRoute != null) {
            pages.clear()
            tab = 0
            when (externalRoute) {
                "campusnet" -> pages.add(Route.CampusNet)
                "assignments" -> pages.add(Route.Assignments)
                "exams" -> pages.add(Route.Exams)
                "classrooms" -> pages.add(Route.Rooms)
                "chaoxing" -> pages.add(Route.Chaoxing)
                "jw" -> pages.add(Route.Jw)
                "grades", "grade" -> pages.add(Route.Grades)
                "ykt", "card" -> pages.add(Route.Ykt)
                "nfc" -> pages.add(Route.Nfc)
                "wanxiao", "perfectcampus" -> pages.add(Route.PerfectCampus)
                "express", "parcels" -> pages.add(Route.Express)
                "identity" -> pages.add(Route.Identity)
                "payment", "paycode" -> pages.add(Route.Payment)
                "pickup" -> pages.add(Route.PickupCodes)
                "cpdaily" -> pages.add(Route.Cpdaily)
                "portal" -> pages.add(Route.WebLogin(com.ptu.campus.data.WebLoginKind.PORTAL, externalPortalUrl))
            }
            onConsumeRoute()
        }
    }
    val savedTabs = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun back() {
        if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex)
    }
    fun open(route: Route) {
        if (route is Route.Tab) {
            if (route.index in TABS.indices) {
                pages.clear()
                tab = route.index
            }
        } else if (pages.lastOrNull() != route) pages.add(route)
    }
    BackHandler(enabled = pages.isNotEmpty()) { back() }

    com.ptu.campus.ui.WallpaperBackdrop(data = vm.data, modifier = Modifier.fillMaxSize()) {
        if (pages.isEmpty()) {
            HomeScaffold(tab, onSelect = { tab = it }, vm = vm, onOpen = ::open, savedTabs = savedTabs)
        } else {
            PageHost(pages.last(), vm = vm, onBack = ::back, onOpen = ::open)
        }
        val snack = vm.snack
        if (snack != null) {
            LaunchedEffect(snack) {
                delay(2200)
                vm.clearNote()
            }
            Snackbar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 96.dp, start = 16.dp, end = 16.dp),
                containerColor = p.text,
                contentColor = p.bg,
            ) { Text(snack, fontSize = 13.sp) }
        }
    }
}

private data class TabSpec(val label: String, val icon: ImageVector, val iconSelected: ImageVector)

private val TABS = listOf(
    TabSpec("首页", Icons.Outlined.Home, Icons.Rounded.Home),
    TabSpec("课程", Icons.Outlined.CalendarMonth, Icons.Rounded.CalendarMonth),
    TabSpec("学习", Icons.Outlined.School, Icons.Rounded.School),
    TabSpec("生活", Icons.Outlined.GridView, Icons.Rounded.GridView),
    TabSpec("快递", Icons.Outlined.LocalShipping, Icons.Rounded.LocalShipping),
    TabSpec("我的", Icons.Outlined.Person, Icons.Rounded.Person),
)

@Composable
private fun HomeScaffold(tab: Int, onSelect: (Int) -> Unit, vm: AppViewModel, onOpen: (Route) -> Unit,
    savedTabs: androidx.compose.runtime.saveable.SaveableStateHolder) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            savedTabs.SaveableStateProvider(tab) {
                when (tab) {
                    0 -> com.ptu.campus.ui.screens.HomeScreen(vm, onOpen, onSelectTab = onSelect)
                    1 -> TimetableScreen(vm, onOpen, onSelectTab = onSelect)
                    2 -> StudyScreen(vm, onOpen)
                    3 -> LifeScreen(vm, onOpen)
                    4 -> ExpressScreen(vm, onOpen)
                    else -> MeScreen(vm, onOpen)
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
    val dark = p.dark
    val shape = RoundedCornerShape(34.dp)
    // 玻璃胶囊浮条：半透明渐变底 + 白色高光描边，悬浮于壁纸之上
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        shape = shape,
        color = Color.Transparent,
        shadowElevation = if (dark) 0.dp else 6.dp,
        tonalElevation = 0.dp,
    ) {
        Box(
            Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            if (dark) Color(0xFF243056).copy(alpha = 0.86f) else Color.White.copy(alpha = 0.80f),
                            if (dark) Color(0xFF1A2440).copy(alpha = 0.90f) else Color(0xFFE9F0FF).copy(alpha = 0.78f),
                        )
                    )
                )
                .border(1.dp, Color.White.copy(alpha = if (dark) 0.10f else 0.85f), shape)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                TABS.forEachIndexed { i, spec ->
                    val sel = i == tab
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 2.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                if (sel) p.accentSoft.copy(alpha = if (dark) 0.55f else 0.85f) else Color.Transparent,
                            )
                            .clickable { onSelect(i) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            if (sel) spec.iconSelected else spec.icon,
                            contentDescription = null,
                            tint = if (sel) p.accent else p.textDim,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            spec.label,
                            fontSize = 11.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (sel) p.accent else p.textDim,
                        )
                    }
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
        is Route.PerfectCampus -> PerfectCampusScreen(vm, onBack)
        is Route.Chaoxing -> ChaoxingScreen(vm, onBack) { onOpen(Route.WebLogin(com.ptu.campus.data.WebLoginKind.CHAOXING)) }
        is Route.Jw -> JwScreen(vm, onBack, onOpenRooms = { onOpen(Route.Rooms) }, onOpenTimetable = { onOpen(Route.Tab(1)) }, onOpenGrades = { onOpen(Route.Grades) })
        is Route.Grades -> GradesScreen(vm, onBack)
        is Route.Ykt -> YktScreen(vm, onBack)
        is Route.Nfc -> NfcScreen(vm, onBack, onOpenIdentity = { onOpen(Route.Identity) })
        is Route.Identity -> IdentityScreen(vm, onBack, startOnPayment = false, onOpenNfc = { onOpen(Route.Nfc) })
        is Route.Payment -> IdentityScreen(vm, onBack, startOnPayment = true, onOpenNfc = { onOpen(Route.Nfc) })
        is Route.Import -> ImportScreen(vm, onBack)
        is Route.Calendar -> CalendarScreen(vm, onBack)
        is Route.Assignments -> AssignmentsScreen(vm, onBack) { onOpen(Route.Chaoxing) }
        is Route.Exams -> ExamScreen(vm, onBack, onOpenChaoxing = { onOpen(Route.Chaoxing) }, onOpenJw = { onOpen(Route.Jw) })
        is Route.Widgets -> WidgetsScreen(vm, onBack) { onOpen(Route.WidgetPreview) }
        is Route.PickupCodes -> PickupScreen(onBack)
        is Route.Cpdaily -> CpdailyScreen(onBack)
        is Route.Express -> Column(Modifier.fillMaxSize()) { com.ptu.campus.ui.TopBar("快递物流", onBack = onBack); ExpressScreen(vm, onOpen = { onOpen(it) }) }
        is Route.WidgetPreview -> WidgetPreviewScreen(onBack)
        is Route.About -> AboutScreen(vm, onBack)
        is Route.Agreement -> AgreementFullScreen(com.ptu.campus.ui.Agreement.ASSET_AGREEMENT, "用户协议", onBack)
        is Route.Privacy -> AgreementFullScreen(com.ptu.campus.ui.Agreement.ASSET_PRIVACY, "隐私政策", onBack)
        is Route.WebLogin -> com.ptu.campus.ui.screens.WebLoginScreen(vm, route.kind, onBack, route.url)
        is Route.Tab -> Box(Modifier.fillMaxSize())
    }
}
