package app.adhyayandesk

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.adhyayandesk.AppSettings
import app.adhyayandesk.enquiries.EnquiriesTab
import app.adhyayandesk.home.Go
import app.adhyayandesk.home.HomeTab
import app.adhyayandesk.library.LibraryTab
import app.adhyayandesk.library.MemberFilter
import app.adhyayandesk.lock.LockScreen
import app.adhyayandesk.lock.LockStore
import app.adhyayandesk.money.MoneyTab
import app.adhyayandesk.settings.SettingsTab
import app.adhyayandesk.students.Handoff
import app.adhyayandesk.students.StudentsTab
import app.adhyayandesk.ui.Brand
import app.adhyayandesk.ui.LocalNavHider
import app.adhyayandesk.ui.VidyadhanTheme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.White.toArgb(), Color.White.toArgb()),
        )
        super.onCreate(savedInstanceState)
        val store = LockStore(this)
        setContent {
            VidyadhanTheme {
                var unlocked by rememberSaveable { mutableStateOf(false) }
                // first open: sign in with Google or use this phone only; then the PIN as before
                val welcome = !AppSettings.welcomed && app.adhyayandesk.cloud.Cloud.state != app.adhyayandesk.cloud.Cloud.State.On
                Crossfade(if (welcome) 0 else if (unlocked) 2 else 1, animationSpec = tween(350), label = "lock") { u ->
                    when (u) {
                        0 -> app.adhyayandesk.lock.WelcomeScreen { }
                        2 -> AppShell(store)
                        else -> LockScreen(this, store) { unlocked = true }
                    }
                }
            }
        }
    }
}

private enum class Tab(val label: String, val on: ImageVector, val off: ImageVector, val inNav: Boolean = true) {
    Home("Dashboard", Icons.Rounded.GridView, Icons.Outlined.GridView),
    Students("Students", Icons.Rounded.School, Icons.Outlined.School),
    Enquiries("Enquiries", Icons.Rounded.PersonAddAlt, Icons.Outlined.PersonAddAlt),
    Library("Abhyasika", Icons.Rounded.Chair, Icons.Outlined.Chair),
    More("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings),
    // opened from "More" (the More tab stays highlighted)
    Money("Reports", Icons.Rounded.AccountBalanceWallet, Icons.Outlined.AccountBalanceWallet, inNav = false),
}

@Composable
private fun AppShell(lock: LockStore) {
    // a message waiting for your OK (receipt after a payment, admission confirmation); nothing is sent until Send is pressed
    val waitingMsg by app.adhyayandesk.telegram.TelegramBot.draft.collectAsStateWithLifecycle()
    waitingMsg?.let { d ->
        app.adhyayandesk.ui.TelegramPreviewSheet(d.to, d.preview, { text -> d.send(text) }, { app.adhyayandesk.telegram.TelegramBot.clearDraft() },
            title = d.title, editable = d.editable, note = d.note, skipLabel = "Don't send")
    }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var search by rememberSaveable { mutableStateOf(false) }
    var broadcast by rememberSaveable { mutableStateOf(false) }
    var khata by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Go?>(null) }
    var moneyFromMore by remember { mutableStateOf(false) } // opened from Settings: show a back arrow
    var pendingId by remember { mutableLongStateOf(0L) }
    val hider = remember { mutableIntStateOf(0) }
    val activity = LocalContext.current as FragmentActivity
    // students confirmed from the old book become normal students (fee, installments, payments), once
    LaunchedEffect(Unit) {
        AppSettings.migrateAiPrimary()
        val d = app.adhyayandesk.data.AppDb.get(activity)
        runCatching { app.adhyayandesk.khata.OldBook.convertAll(d) }
        runCatching { app.adhyayandesk.khata.OldBook.repairOnce(d) }
        // once: members renewed a few days late keep their monthly date (joined 21st: due on the 21st)
        if (!AppSettings.cycleRepaired) runCatching {
            val lib = d.library()
            val plans = lib.plansNow()
            val since = java.time.LocalDate.now().minusDays(62).toEpochDay()
            // one query for every recent fee; the latest fee of each member is the same as before
            val lastFee = lib.feesSince(since).groupBy { it.memberId }.mapValues { (_, ps) -> ps.maxByOrNull { it.paidOn } }
            lib.allMembers().filter { it.active }.forEach { m ->
                val last = lastFee[m.id] ?: return@forEach
                val months = plans.firstOrNull { it.name == m.planName }?.months ?: m.planName.substringBefore(" ").toIntOrNull() ?: 1
                app.adhyayandesk.library.cycleFix(m.joinedOn, m.validTill, last.paidOn, months)?.let { lib.updateMember(m.copy(validTill = it)) }
            }
            AppSettings.cycleRepaired = true
        }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            runCatching { ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100) }
    }
    fun go(g: Go, id: Long) {
        when (g) {
            Go.Settings, Go.Backup -> tab = Tab.More
            Go.Search -> search = true
            Go.Broadcast -> broadcast = true
            Go.Khata -> khata = true
            Go.Students, Go.Student -> tab = Tab.Students
            Go.NewStudent -> tab = Tab.Enquiries
            Go.Enquiries, Go.NewEnquiry, Go.Enquiry -> tab = Tab.Enquiries
            Go.Library, Go.NewMember, Go.Member, Go.MemberDues, Go.MemberEnding, Go.Seats -> tab = Tab.Library
            Go.Money, Go.NewExpense -> { moneyFromMore = tab == Tab.More; tab = Tab.Money }
        }
        pending = g; pendingId = id
    }
    val done = { pending = null; pendingId = 0L }
    BackHandler(enabled = tab != Tab.Home) { tab = if (tab == Tab.Money) Tab.More else Tab.Home; done() }
    var lastBack by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = tab == Tab.Home) {
        val now = System.currentTimeMillis()
        if (now - lastBack < 2000) activity.finish()
        else { lastBack = now; android.widget.Toast.makeText(activity, "Press back again to exit", android.widget.Toast.LENGTH_SHORT).show() }
    }
    CompositionLocalProvider(LocalNavHider provides hider) {
        Box(Modifier.fillMaxSize().background(Brand.Bg)) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    Crossfade(tab, animationSpec = tween(220), label = "tabs") { t ->
                        when (t) {
                            Tab.Home -> HomeTab(::go)
                            Tab.Students -> StudentsTab(openId = if (pending == Go.Student) pendingId else 0, onOpened = done, onAdmit = { go(Go.NewStudent, 0) },
                                onOpenMember = { go(Go.Member, it) })
                            Tab.Enquiries -> EnquiriesTab(openNew = pending == Go.NewEnquiry, openId = if (pending == Go.Enquiry) pendingId else 0,
                                openAdmission = pending == Go.NewStudent, onOpened = done,
                                onAdmitted = { kind, id -> if (kind == "student") go(Go.Student, id) else go(Go.Member, id) })
                            Tab.Library -> LibraryTab(openSeats = pending == Go.Seats, openNew = pending == Go.NewMember, openId = if (pending == Go.Member) pendingId else 0,
                                startFilter = when (pending) { Go.MemberDues -> MemberFilter.Expired; Go.MemberEnding -> MemberFilter.Ending; else -> MemberFilter.All }, onOpened = done)
                            Tab.More -> SettingsTab(lock, openBackup = pending == Go.Backup, onOpened = done, asTab = true, onGo = ::go)
                            Tab.Money -> MoneyTab(openNew = pending == Go.NewExpense, onOpened = done, onGo = ::go,
                                onBack = if (moneyFromMore) ({ tab = Tab.More; moneyFromMore = false }) else null)
                        }
                    }
                }
                AnimatedVisibility(hider.intValue == 0, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    BottomNav(tab) { tab = it; done() }
                }
            }
            AnimatedVisibility(khata, enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()) {
                app.adhyayandesk.khata.KhataScreen(onClose = { khata = false })
            }
            AnimatedVisibility(broadcast, enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()) {
                app.adhyayandesk.home.BroadcastScreen(onClose = { broadcast = false })
            }
            AnimatedVisibility(search, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                app.adhyayandesk.home.SearchScreen(onClose = { search = false }, onGo = ::go)
            }
        }
    }
}

@Composable
private fun BottomNav(selected: Tab, onSelect: (Tab) -> Unit) {
    // badge on Enquiries: how many are still open
    val ctx = LocalContext.current
    val openEnquiries by remember { app.adhyayandesk.data.AppDb.get(ctx).enquiries().openCount() }.collectAsStateWithLifecycle(0)
    Column(Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.97f))) {
    HorizontalDivider(color = Brand.Slate200)
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        Tab.entries.filter { it.inNav }.forEach { t ->
            val sel = t == selected || (t == Tab.More && !selected.inNav)
            val pill by animateColorAsState(if (sel) Brand.Blue100 else Color.Transparent, label = "nav")
            val fg by animateColorAsState(if (sel) Brand.Blue700 else Brand.Slate500, label = "navfg")
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .clickable(remember { MutableInteractionSource() }, null) { onSelect(t) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(pill).padding(horizontal = 14.dp, vertical = 4.dp), Alignment.Center) {
                        Icon(if (sel) t.on else t.off, t.label, tint = fg, modifier = Modifier.size(20.dp))
                    }
                    if (t == Tab.Enquiries && openEnquiries > 0) Text(if (openEnquiries > 99) "99+" else "$openEnquiries",
                        Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).clip(RoundedCornerShape(50)).background(Brand.Saffron700)
                            .padding(horizontal = 5.dp), style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
                Spacer(Modifier.height(3.dp))
                Text(t.label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp),
                    color = fg, maxLines = 1, softWrap = false)
            }
        }
    }
    }
}
