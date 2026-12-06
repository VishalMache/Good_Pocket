package com.runway.app.ui

import android.Manifest
import android.content.Intent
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings as SettingsGear
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.runway.app.data.Txn
import com.runway.core.TxnType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Rounded.Home),
    ACTIVITY("activity", "Activity", Icons.Rounded.ReceiptLong),
    FRIENDS("friends", "Friends", Icons.Rounded.Group),
}

private const val MAIN = "main"
private const val ADD = "add?type={type}&txnId={txnId}&personId={personId}"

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
                onNotMonthlyMoney = { act { repository.dismissMonthlyMoney(it) } },
            )
        }

        composable(
            ADD,
            arguments = listOf(
                navArgument("type") { type = NavType.StringType; defaultValue = TxnType.EXPENSE.name },
                navArgument("txnId") { type = NavType.LongType; defaultValue = 0L },
                navArgument("personId") { type = NavType.LongType; defaultValue = 0L },
            ),
        ) { entry ->
            val state = latestState.value
            val args = entry.arguments
            val txnId = args?.getLong("txnId") ?: 0L
            // Read once: the screen keeps its own edits.
            val existing = remember(txnId) { state.txns.firstOrNull { it.id == txnId } }
            if (txnId != 0L && existing == null) {
                LaunchedEffect(Unit) { back() }
            } else key(args.toString()) {
                // A new key resets the form when a notification swaps in another payment.
                EntryScreen(
                    state = state,
                    existing = existing,
                    startType = TxnType.valueOf(args?.getString("type") ?: TxnType.EXPENSE.name),
                    startPerson = args?.getLong("personId")?.takeIf { it > 0 },
                    onSave = { txn, newPerson -> save(txn, newPerson); back() },
                    onDelete = { delete(it); back() },
                    onBack = ::back,
                )
            }
        }

        composable("review") {
            ReviewScreen(latestState.value, ::go, onSave = { save(it) }, onDelete = ::delete, onBack = ::back)
        }

        composable("friend/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            FriendScreen(
                latestState.value, id, ::go, ::saveIdentity,
                onRename = { person, name -> act { repository.rename(person, name) } },
                onDueDate = { act { repository.setDueDate(id, it) } },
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
        composable("tracking") { TrackingScreen(latestAccess.value, ::askNotifications, ::go, ::back) }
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
    onNotMonthlyMoney: (Long) -> Unit,
) {
    // Keeps each tab's scroll position and filters.
    val saved = rememberSaveableStateHolder()
    BackHandler(enabled = tab != Tab.HOME) { onTab(Tab.HOME) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (tab == Tab.HOME) "Tuckday" else tab.label, style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton({ go("settings") }) { Icon(Icons.Rounded.SettingsGear, "Settings") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Tab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { onTab(item) },
                        icon = { Icon(item.icon, null) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            // Home has its own quick actions, so the button would only cover them.
            AnimatedVisibility(tab != Tab.HOME, enter = scaleIn(), exit = scaleOut()) {
                val lending = tab == Tab.FRIENDS
                ExtendedFloatingActionButton(
                    text = { Text(if (lending) "Lend money" else "Add") },
                    icon = { Icon(Icons.Rounded.Add, if (lending) "Lend money" else "Add") },
                    onClick = { go(if (lending) "add?type=LEND" else "add?type=EXPENSE") },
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
                        go = go,
                        onNotMonthlyMoney = onNotMonthlyMoney,
                    )
                    Tab.ACTIVITY -> ActivityScreen(state, go)
                    Tab.FRIENDS -> FriendsScreen(state, go)
                }
            }
        }
    }
}
