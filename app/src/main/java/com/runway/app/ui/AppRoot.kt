package com.runway.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.runway.app.RunwayApp
import com.runway.app.capture.PaymentListener
import com.runway.app.data.AppState
import com.runway.app.data.Essential
import com.runway.app.data.Txn
import com.runway.app.pay.PendingPay
import com.runway.app.online.Splits
import com.runway.app.online.GroupView
import com.runway.core.Money
import com.runway.core.UpiLink
import com.runway.app.data.Wish
import com.runway.core.Recurring
import com.runway.core.TxnType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Tab(val route: String, val label: String) {
    HOME("home", "Home"),
    ACTIVITY("activity", "Activity"),
    FRIENDS("friends", "People"),
    GOALS("goals", "Goals"),
}

private const val MAIN = "main"
private const val ADD = "add?type={type}&txnId={txnId}&personId={personId}&wishId={wishId}&essentialId={essentialId}&listen={listen}&amount={amount}"

@Composable
fun AppRoot(app: RunwayApp, requestedRoute: String?, onRouteHandled: () -> Unit) {
    val state by app.repository.state.collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    var access by remember { mutableStateOf(Access()) }
    var resumes by remember { mutableIntStateOf(0) }

    fun checkAccess() {
        access = Access(
            trackingSupported = PaymentListener.isSupported(context),
            tracking = PaymentListener.isEnabled(context),
            notifications = app.notifier.canNotify(),
            unrestrictedBattery = Access.batteryUnrestricted(context),
            widget = Access.widgetAdded(context),
        )
    }
    // The date and permissions may have changed while the app was away.
    LifecycleResumeEffect(Unit) {
        checkAccess()
        resumes++
        app.repository.refreshDate()
        app.scope.launch { app.refreshSurfaces() }
        onPauseOrDispose {}
    }
    // Permissions can take a moment to register after returning from system settings.
    LaunchedEffect(resumes) {
        delay(1500)
        checkAccess()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val loaded = state ?: return@Surface
        Routes(app, rememberUpdatedState(loaded), rememberUpdatedState(access), requestedRoute, onRouteHandled) {
            checkAccess()
            app.scope.launch { app.refreshSurfaces() }
        }
    }
}

@Composable
private fun Routes(
    app: RunwayApp,
    latestState: State<AppState>,
    latestAccess: State<Access>,
    requestedRoute: String?,
    onRouteHandled: () -> Unit,
    onPermissionChanged: () -> Unit,
) {
    val nav = rememberNavController()
    val repository = app.repository
    val context = LocalContext.current
    val onboarded = latestState.value.onboarded
    // Fixed on first composition so finishing setup does not rebuild the graph.
    val start = remember { if (onboarded) MAIN else "setup?mode=ONBOARD" }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val unread = repository.unread.collectAsStateWithLifecycle(initialValue = emptyList())
    val rules = repository.rules.collectAsStateWithLifecycle(initialValue = emptyList())
    val added = app.sources.added.collectAsStateWithLifecycle()
    val prefs = remember { context.getSharedPreferences("dismissed", android.content.Context.MODE_PRIVATE) }
    var dismissedSubscriptions by remember { mutableStateOf(prefs.getStringSet("subscriptions", emptySet()).orEmpty().toSet()) }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onPermissionChanged()
    }
    fun openNotificationSettings() {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }
    fun askNotifications() {
        // Android stops showing the dialog after two refusals, so a second tap goes to settings.
        val prefs = context.getSharedPreferences("asked", android.content.Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("notifications", false)) {
            prefs.edit().putBoolean("notifications", true).apply()
            askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    // Writes outlive the screen that asked for them.
    fun act(block: suspend () -> Unit) {
        app.scope.launch { block() }
    }

    fun go(route: String) {
        val target = Tab.entries.firstOrNull { it.route == route }
        if (target != null) {
            tab = target
            nav.popBackStack(MAIN, inclusive = false)
        } else {
            nav.navigate(route) { launchSingleTop = true }
        }
    }
    fun back() {
        if (!nav.popBackStack()) nav.navigate(MAIN)
    }
    /** Back to the list of groups, for when a group is left, deleted or no longer there. */
    fun splitHome() {
        if (!nav.popBackStack("split", inclusive = false)) {
            nav.popBackStack(MAIN, inclusive = false)
            nav.navigate("split")
        }
    }
    fun saveIdentity(name: String, upi: String) = act { repository.updateConfig { it.copy(myName = name, myUpiId = upi) } }
    fun save(txn: Txn, newPerson: String? = null) {
        app.notifier.dismissPayment(txn.id)
        act {
            val personId = newPerson?.let { repository.personId(it) } ?: txn.personId
            repository.save(txn.copy(personId = personId))
        }
    }
    fun delete(txn: Txn) {
        app.notifier.dismissPayment(txn.id)
        act { repository.delete(txn) }
    }

    LaunchedEffect(requestedRoute, onboarded) {
        if (requestedRoute != null && onboarded) {
            go(requestedRoute)
            onRouteHandled()
        }
    }

    // Asked on return from the payment app. Also checked on start, in case Android closed GoPo meanwhile.
    var pending by remember { mutableStateOf<PendingPay?>(null) }
    LifecycleResumeEffect(Unit) {
        pending = PendingPay.load(context)
        onPauseOrDispose {}
    }
    // More than one noticed payment fits the one just made: the user says which.
    var choosing by remember { mutableStateOf<Pair<PendingPay, List<Txn>>?>(null) }
    suspend fun settle(pay: PendingPay, noticed: Txn?) {
        repository.claimScanPay(noticed, pay.amount, pay.name, pay.category)
        if (pay.splitGroup.isNotEmpty()) {
            try {
                Splits.recordPayment(pay.splitGroup, pay.fromMember, pay.toMember, pay.amount, viaUpi = true)
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    android.widget.Toast.makeText(
                        context, "Paid, but the group wasn't updated. Open it, tap Settle up and choose Paid another way.",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }
    pending?.let { pay ->
        fun finish() {
            PendingPay.clear(context)
            pending = null
        }
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Did the payment go through?") },
            text = { Text("${Money.format(pay.amount)} to ${pay.name}") },
            confirmButton = {
                TextButton({
                    // A matching debit may have settled the group while this question was open: then there is nothing left to record.
                    val open = PendingPay.load(context)?.at == pay.at
                    finish()
                    if (open) act {
                        val found = repository.scanPayCandidates(pay.amount, pay.name, pay.payee, pay.at)
                        if (found.size <= 1) settle(pay, found.firstOrNull()) else choosing = pay to found
                    }
                }) { Text("Yes, I paid") }
            },
            dismissButton = { TextButton({ finish() }) { Text("No") } },
        )
    }
    choosing?.let { (pay, found) ->
        val clock = remember { java.time.format.DateTimeFormatter.ofPattern("h:mm a") }
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Which payment was it?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("You paid ${Money.format(pay.amount)} to ${pay.name}. GoPo noticed ${found.size} payments of that amount.")
                    found.forEach { txn ->
                        val at = java.time.Instant.ofEpochMilli(txn.at).atZone(java.time.ZoneId.systemDefault()).format(clock)
                        TextButton({
                            choosing = null
                            act { settle(pay, txn) }
                        }) { Text("$at · ${txn.merchantName ?: "Payment"}") }
                    }
                    TextButton({
                        choosing = null
                        act { settle(pay, null) }
                    }) { Text("None of these, add it as new") }
                }
            },
            confirmButton = {},
        )
    }

    fun NavBackStackEntry.isAdd() = destination.route == ADD

    NavHost(
        nav,
        startDestination = start,
        enterTransition = { if (targetState.isAdd()) Motion.rise else Motion.push },
        exitTransition = { Motion.pushedBack },
        popEnterTransition = { Motion.pop },
        popExitTransition = { if (initialState.isAdd()) Motion.sink else Motion.popped },
    ) {
        composable(MAIN) {
            MainTabs(
                latestState.value, latestAccess.value, tab,
                onTab = { tab = it },
                go = ::go,
                onJar = { collect -> act { if (collect) repository.startCollecting() else repository.releaseSavings() } },
                onNotMonthlyMoney = { act { repository.dismissMonthlyMoney(it) } },
                dismissedSubscriptions = dismissedSubscriptions,
                onAddSubscription = { found -> act { repository.addSubscription(found) } },
                onDismissSubscription = { key ->
                    dismissedSubscriptions = dismissedSubscriptions + key
                    prefs.edit().putStringSet("subscriptions", dismissedSubscriptions).apply()
                },
                onSaveFund = { fund -> act { repository.saveFund(fund) } },
                onDeleteFund = { fund -> act { repository.deleteFund(fund) } },
                onAddWish = { name, price -> act { repository.addWish(name, price) } },
                onDeleteWish = { wish -> act { repository.deleteWish(wish) } },
            )
        }

        composable(
            ADD,
            arguments = listOf(
                navArgument("type") { type = NavType.StringType; defaultValue = TxnType.EXPENSE.name },
                navArgument("txnId") { type = NavType.LongType; defaultValue = 0L },
                navArgument("personId") { type = NavType.LongType; defaultValue = 0L },
                navArgument("wishId") { type = NavType.LongType; defaultValue = 0L },
                navArgument("essentialId") { type = NavType.LongType; defaultValue = 0L },
                navArgument("listen") { type = NavType.BoolType; defaultValue = false },
                navArgument("amount") { type = NavType.LongType; defaultValue = 0L },
            ),
        ) { entry ->
            val state = latestState.value
            val args = entry.arguments
            val txnId = args?.getLong("txnId") ?: 0L
            // Read once: the screen keeps its own edits.
            val existing = remember(txnId) { state.txns.firstOrNull { it.id == txnId } }
            val wish = remember(args) { state.wishes.firstOrNull { it.id == args?.getLong("wishId") } }
            if (txnId != 0L && existing == null) {
                LaunchedEffect(Unit) { back() }
            } else key(args.toString()) {
                // A new key resets the form when a notification swaps in another payment.
                EntryScreen(
                    state = state,
                    existing = existing,
                    startType = TxnType.valueOf(args?.getString("type") ?: TxnType.EXPENSE.name),
                    startPerson = args?.getLong("personId")?.takeIf { it > 0 },
                    startAmount = wish?.price ?: args?.getLong("amount") ?: 0,
                    startNote = wish?.name.orEmpty(),
                    startCategory = if (wish != null) "Shopping" else null,
                    startEssential = args?.getLong("essentialId") ?: 0L,
                    startListening = args?.getBoolean("listen") == true,
                    onSaveMany = { entries ->
                        // One job in order, so a new name used twice becomes one person.
                        act {
                            entries.forEach { (txn, newPerson) ->
                                val personId = newPerson?.let { repository.personId(it) } ?: txn.personId
                                repository.save(txn.copy(personId = personId))
                            }
                        }
                        back()
                    },
                    onSave = { txn, newPerson ->
                        save(txn, newPerson)
                        // Buying a wished-for thing ends the wait.
                        if (wish != null) act { repository.deleteWish(wish) }
                        back()
                    },
                    onDelete = { delete(it); back() },
                    onBack = ::back,
                )
            }
        }

        // Typing or saying an entry is now part of the Add screen.
        composable(
            "afford?amount={amount}",
            arguments = listOf(navArgument("amount") { type = NavType.LongType; defaultValue = 0L }),
        ) { entry ->
            AffordScreen(latestState.value, entry.arguments?.getLong("amount") ?: 0L, ::go, ::back)
        }

        composable("newpassword") { NewPasswordScreen(::go, ::back) }

        composable("quick") {
            LaunchedEffect(Unit) {
                nav.popBackStack()
                nav.navigate("add?type=EXPENSE&listen=true")
            }
        }

        composable("import") {
            ImportScreen(latestState.value, onImport = { repository.importStatement(it) }, onBack = ::back)
        }
        composable("account") { AccountScreen(::back) }
        composable("livestatus") { LiveStatusScreen(latestState.value, ::go, ::back) }
        composable("companion") { CompanionScreen(latestState.value, ::go, ::back) }

        composable("review") {
            ReviewScreen(latestState.value, ::go, onSave = { save(it) }, onDelete = ::delete, onBack = ::back)
        }

        composable("friend/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            FriendScreen(
                latestState.value, id, ::go, ::saveIdentity,
                onRename = { person, name -> act { repository.rename(person, name) } },
                onDueDate = { type, date -> act { repository.setDueDate(id, date, type) } },
                onBack = ::back,
            )
        }

        composable(
            "setup?mode={mode}",
            arguments = listOf(navArgument("mode") { type = NavType.StringType; defaultValue = SetupMode.ONBOARD.name }),
        ) { entry ->
            val mode = SetupMode.valueOf(entry.arguments?.getString("mode") ?: SetupMode.ONBOARD.name)
            SetupScreen(
                latestState.value, mode,
                onDone = { result ->
                    act {
                        when (mode) {
                            SetupMode.ONBOARD -> repository.onboard(result.money, result.cash, result.plan)
                            SetupMode.PAYDAY -> repository.startCycle(result.money, result.plan)
                            SetupMode.EDIT -> repository.editPlan(result.plan)
                        }
                    }
                    when (mode) {
                        // A new user goes on to switch tracking on, with Home behind it.
                        SetupMode.ONBOARD -> {
                            nav.navigate(MAIN) { popUpTo(nav.graph.id) { inclusive = false } }
                            nav.navigate("tracking")
                        }
                        SetupMode.PAYDAY -> {
                            tab = Tab.HOME
                            if (!nav.popBackStack(MAIN, inclusive = false)) nav.navigate(MAIN)
                        }
                        SetupMode.EDIT -> back()
                    }
                },
                onBack = if (mode == SetupMode.ONBOARD) null else ::back,
            )
        }

        composable("scan") {
            ScanScreen(
                onFound = { text ->
                    nav.navigate("pay?code=${Uri.encode(text)}") { popUpTo("scan") { inclusive = true } }
                },
                onBack = ::back,
            )
        }
        composable("pay?code={code}", arguments = listOf(navArgument("code") { type = NavType.StringType; defaultValue = "" })) { entry ->
            val link = remember(entry) { UpiLink.parse(entry.arguments?.getString("code").orEmpty()) }
            if (link == null) LaunchedEffect(Unit) { back() }
            else PayScreen(latestState.value, link, onBack = ::back, onHandedOver = ::back)
        }

        composable("split") { SplitHomeScreen(::go, ::back) }
        composable("split/new") {
            NewGroupScreen(latestState.value, ::go, onCreated = { id -> nav.navigate("split/$id") { popUpTo("split/new") { inclusive = true } } }, onBack = ::back)
        }
        composable("split/join") {
            JoinGroupScreen(latestState.value, ::go, onJoined = { id -> nav.navigate("split/$id") { popUpTo("split/join") { inclusive = true } } }, onBack = ::back)
        }
        composable("split/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            SplitGroup(entry, ::splitHome) { view -> GroupScreen(view, latestState.value.today, ::go, ::back) }
        }
        composable(
            "split/{id}/bill?expenseId={expenseId}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("expenseId") { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            val expenseId = entry.arguments?.getString("expenseId").orEmpty()
            SplitGroup(entry, ::splitHome) { view ->
                // Read once, so a refresh does not reset the form.
                val existing = remember { view.expenses.firstOrNull { it.id == expenseId } }
                if (expenseId.isNotEmpty() && existing == null) LaunchedEffect(Unit) { back() }
                else BillScreen(view, existing, onDone = ::back, onBack = ::back)
            }
        }
        composable(
            "split/{id}/settle?from={from}&to={to}",
            arguments = listOf("id", "from", "to").map { navArgument(it) { type = NavType.StringType; defaultValue = "" } },
        ) { entry ->
            SplitGroup(entry, ::splitHome) { view ->
                SettleScreen(view, entry.arguments?.getString("from").orEmpty(), entry.arguments?.getString("to").orEmpty(), ::back)
            }
        }
        composable("split/{id}/settings", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            SplitGroup(entry, ::splitHome) { view -> GroupSettingsScreen(view, onGone = ::splitHome, onBack = ::back) }
        }

        composable("week") {
            WeekScreen(
                latestState.value,
                onDone = { act { repository.markReviewed() }; back() },
                onBack = ::back,
            )
        }

        composable("checkin") {
            CheckInScreen(
                latestState.value,
                onSave = { bank, cash -> act { repository.checkIn(bank, cash) }; back() },
                onBack = ::back,
            )
        }

        composable("settings") {
            SettingsScreen(
                latestState.value, latestAccess.value, unread.value.size,
                go = ::go,
                onSaveIdentity = ::saveIdentity,
                onPinned = { on -> act { repository.updateConfig { it.copy(pinnedNotification = on) } } },
                onReleaseSavings = { act { repository.releaseSavings() } },
                onBack = ::back,
            )
        }
        composable("tracking") { TrackingScreen(latestAccess.value, latestState.value.lastNoticed, ::askNotifications, ::go, ::back) }
        composable("sources") { SourcesScreen(app.sources, added.value, ::back) }
        composable("payees") { PayeesScreen(rules.value, { act { repository.forgetRule(it) } }, ::back) }
        composable("unread") { UnreadScreen(unread.value, { act { repository.clearUnread() } }, ::back) }
    }
}

/** The three tabs share one bar, which stays put while their content changes. */
@Composable
private fun MainTabs(
    state: AppState,
    access: Access,
    tab: Tab,
    onTab: (Tab) -> Unit,
    go: (String) -> Unit,
    onJar: (Boolean) -> Unit,
    onNotMonthlyMoney: (Long) -> Unit,
    dismissedSubscriptions: Set<String>,
    onAddSubscription: (Recurring) -> Unit,
    onDismissSubscription: (String) -> Unit,
    onSaveFund: (Essential) -> Unit,
    onDeleteFund: (Essential) -> Unit,
    onAddWish: (String, Long) -> Unit,
    onDeleteWish: (Wish) -> Unit,
) {
    // Keeps each tab's scroll position and filters.
    val saved = rememberSaveableStateHolder()
    BackHandler(enabled = tab != Tab.HOME) { onTab(Tab.HOME) }

    Scaffold(
        bottomBar = {
            val items = listOf(
                NavItem("Home", Ic.TabHome, Ic.TabHomeOn),
                NavItem("Activity", Ic.TabActivity, Ic.TabActivityOn),
                NavItem("People", Ic.TabPeople, Ic.TabPeopleOn),
                NavItem("Goals", Ic.TabGoals, Ic.TabGoalsOn),
            )
            TabBar(
                items, tab.ordinal,
                center = NavItem("Scan", Ic.QrCodeScanner, Ic.QrCodeScanner),
                onCenter = { go("scan") },
            ) { onTab(Tab.entries[it]) }
        },
        floatingActionButton = {
            // Home, People and Goals have their own buttons on the page; Activity only has a list.
            AnimatedVisibility(tab == Tab.ACTIVITY, enter = scaleIn(), exit = scaleOut()) {
                ExtendedFloatingActionButton(
                    text = { Text("Add entry") },
                    icon = { Icon(Ic.Add, null) },
                    onClick = { go("add?type=EXPENSE") },
                    containerColor = pocket.brand,
                    contentColor = pocket.onBrand,
                    shape = MaterialTheme.shapes.medium,
                )
            }
        },
    ) { padding ->
        AnimatedContent(
            targetState = tab,
            transitionSpec = { Motion.tab() },
            modifier = Modifier.fillMaxSize().padding(padding),
            label = "tab",
        ) { shown ->
            saved.SaveableStateProvider(shown.name) {
                when (shown) {
                    Tab.HOME -> HomeScreen(
                        state,
                        trackingOff = access.trackingSupported && !access.tracking,
                        trackingOn = access.trackingSupported && access.tracking,
                        go = go,
                        onJar = onJar,
                        onNotMonthlyMoney = onNotMonthlyMoney,
                        dismissedSubscriptions = dismissedSubscriptions,
                        onAddSubscription = onAddSubscription,
                        onDismissSubscription = onDismissSubscription,
                    )
                    Tab.ACTIVITY -> ActivityScreen(state, go)
                    Tab.FRIENDS -> FriendsScreen(state, go)
                    Tab.GOALS -> GoalsScreen(state, go, onSaveFund, onDeleteFund, onAddWish, onDeleteWish)
                }
            }
        }
    }
}

/** Shows a split group's screen once groups are loaded. A group that is gone sends you back to the list. */
@Composable
private fun SplitGroup(entry: NavBackStackEntry, onMissing: () -> Unit, content: @Composable (GroupView) -> Unit) {
    val id = entry.arguments?.getString("id").orEmpty()
    val data = Splits.data
    LaunchedEffect(Unit) { if (Splits.data == null) runCatching { Splits.refresh() } }
    val view = data?.group(id)
    when {
        view != null -> content(view)
        data != null -> LaunchedEffect(id) { onMissing() }
        else -> SubScreen("Split", onMissing) { modifier ->
            Muted("Loading...", modifier.padding(horizontal = Margin, vertical = 16.dp))
        }
    }
}
