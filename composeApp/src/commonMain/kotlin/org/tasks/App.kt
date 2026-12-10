package org.tasks

import org.tasks.compose.edit.FloatingToolbarBottomMargin
import org.tasks.data.dao.tasksOrgAccount
import org.tasks.themes.TasksIcons
import org.tasks.compose.components.SymbolIcon
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDragHandle
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.PaneExpansionState
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.rememberPaneExpansionState
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.defaultPredictivePopTransitionSpec
import androidx.navigation3.ui.defaultPopTransitionSpec
import androidx.navigation3.ui.defaultTransitionSpec
import androidx.savedstate.serialization.SavedStateConfiguration
import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.todoroo.astrid.alarms.AlarmService
import org.tasks.compose.pickers.DueDatePickerSheet
import org.tasks.compose.pickers.SnoozeDialog
import org.tasks.compose.pickers.alarmFromSelection
import org.tasks.compose.pickers.alarmToSelection
import org.tasks.preferences.AppPreferences
import org.tasks.preferences.DatePickerPreferences
import org.tasks.selection.SelectedTaskStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin
import org.koin.compose.koinInject
import org.tasks.data.SubtaskTreeRegistry
import org.tasks.data.deletions
import org.koin.compose.viewmodel.koinViewModel
import org.tasks.analytics.AnalyticsEvents
import org.tasks.analytics.Reporting
import org.tasks.analytics.rememberPaywallAnalytics
import org.tasks.auth.OAuthProvider
import org.tasks.auth.TasksServerEnvironment
import org.tasks.billing.BillingProvider
import org.tasks.billing.DesktopLinkClient
import org.tasks.billing.GitHubSponsorClient
import org.tasks.billing.EntitlementProvider
import org.tasks.billing.modifySubscription
import org.tasks.billing.paywallOpened
import org.tasks.billing.restoreSources
import org.tasks.billing.StoreBillingProvider
import org.tasks.billing.StripePurchases
import org.tasks.billing.SubscriptionProvider
import org.tasks.billing.SubscriptionSkus
import org.tasks.caldav.TasksAccountDataRepository
import org.tasks.compose.components.AnimatedBanner
import org.tasks.compose.components.SEARCH_BAR_HEIGHT
import org.tasks.compose.components.SearchBar
import org.tasks.compose.APP_STORE_SIGN_IN_PROVIDERS
import org.tasks.compose.DEFAULT_SIGN_IN_PROVIDERS
import org.tasks.compose.NavigationBarScrim
import org.tasks.compose.PlatformBackHandler
import org.tasks.compose.SignInProvider
import org.tasks.compose.SignInProviderDialog
import org.tasks.compose.StatusBarScrim
import org.tasks.compose.UpgradingScreen
import org.tasks.compose.WelcomeScreenLayout
import org.tasks.compose.accounts.AddAccountScreen
import org.tasks.compose.accounts.AddAccountViewModel
import org.tasks.compose.accounts.Platform
import org.tasks.compose.accounts.requiresPro
import org.tasks.compose.chips.ChipDataProvider
import org.tasks.compose.tasklist.CaldavTaskReorderer
import org.tasks.compose.tasklist.SubtaskFoldMenuButton
import org.tasks.compose.tasklist.UndoMenuButton
import org.tasks.compose.split.SplitDragCoordinator
import org.tasks.compose.split.SplitDivider
import org.tasks.compose.split.SplitLayout
import org.tasks.compose.split.SplitPaneEditor
import org.tasks.compose.split.SplitTransitions
import org.tasks.compose.split.TaskPaneRole
import org.tasks.compose.tasklist.RowState
import org.tasks.compose.tasklist.SyncPullRefreshIndicator
import org.tasks.extensions.isAndroid
import org.tasks.extensions.isDesktop
import org.tasks.compose.tasklist.TaskList
import org.tasks.compose.tasklist.TaskRow
import org.tasks.compose.tasklist.indexOf
import org.tasks.compose.tasklist.planManualSortMove
import org.tasks.compose.tasklist.rowState
import org.tasks.compose.drawer.DrawerItem
import org.tasks.compose.drawer.DrawerRowStyle
import org.tasks.compose.drawer.DrawerItemInset
import org.tasks.compose.drawer.rememberDrawerContentWidth
import org.tasks.compose.drawer.SearchButtonSize
import org.tasks.compose.drawer.TaskListDrawer
import org.tasks.compose.horizontalResizeCursor
import org.tasks.compose.platformNavigationBarsPadding
import org.tasks.compose.platformSidebarInsets
import org.tasks.compose.platformStatusBarInsets
import org.tasks.compose.pricing.PricingMode
import org.tasks.compose.SubscriptionOnboardingScreen
import org.tasks.compose.pricing.PricingScreen
import org.tasks.compose.pricing.SOURCE_MANAGE_SUBSCRIPTION
import org.tasks.compose.pricing.supporterFeatures
import org.tasks.compose.pricing.cardCheckout
import org.tasks.compose.pricing.cardPortalLauncher
import org.tasks.compose.pricing.rememberPaywallSatisfied
import org.tasks.compose.pricing.unlocksFeature
import org.tasks.compose.filters.FilterSettingsScreen
import org.tasks.compose.filters.NewFilterTemplateDialog
import org.tasks.compose.settings.CaldavAccountSettingsDetail
import org.tasks.compose.accounts.SignInErrorDialog
import org.tasks.compose.settings.CaldavAccountSettingsPane
import org.tasks.compose.settings.DesktopLinkCallbacks
import org.tasks.compose.settings.RestorePurchasesScreen
import org.tasks.compose.settings.StripeRestoreCallbacks
import org.tasks.compose.settings.EtebaseAccountSettingsDetail
import org.tasks.compose.settings.EtebaseAccountSettingsPane
import org.tasks.compose.settings.GoogleTasksAccountSettingsDetail
import org.tasks.compose.settings.GoogleTasksAccountSettingsPane
import org.tasks.compose.settings.MicrosoftAccountSettingsDetail
import org.tasks.compose.settings.MicrosoftAccountSettingsPane
import org.tasks.compose.settings.HelpAndFeedbackDetail
import org.tasks.compose.settings.NavigationDrawerDetail
import org.tasks.compose.settings.NotificationsDetail
import org.tasks.compose.settings.TaskDefaultsDetail
import org.tasks.compose.settings.LinkDesktopScreen
import org.tasks.compose.settings.ListSettingsScreen
import org.tasks.compose.settings.TagSettingsScreen
import org.tasks.compose.settings.LocalAccountSettingsDetail
import org.tasks.compose.settings.LocalAccountSettingsPane
import org.tasks.compose.settings.DateAndTimeDetail
import org.tasks.compose.settings.LookAndFeelDetail
import org.tasks.compose.settings.MainSettingsScreen
import org.tasks.compose.settings.ManageSubscriptionSheetContent
import org.tasks.compose.settings.OpenTaskAccountSettingsDetail
import org.tasks.compose.settings.OpenTaskAccountSettingsPane
import org.tasks.compose.settings.ProCardState
import org.tasks.compose.settings.SettingsMenuButton
import org.tasks.compose.settings.SettingsPane
import org.tasks.compose.settings.TasksAccountSettingsDetail
import org.tasks.compose.settings.TasksAccountSettingsPane
import org.tasks.compose.settings.WorksWithDetail
import org.tasks.compose.sort.BottomSheetContent
import org.tasks.compose.sort.SortPicker
import org.tasks.compose.sort.SortSheetContent
import org.tasks.compose.sort.completedOptions
import org.tasks.compose.sort.groupOptions
import org.tasks.compose.sort.subtaskOptions
import org.tasks.data.TaskContainer
import org.tasks.data.UUIDHelper
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.FilterDao
import org.tasks.data.dao.TagDataDao
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.TagData
import org.tasks.data.getAccountForNewList
import org.tasks.data.getLocalList
import org.tasks.jobs.BackgroundWork
import org.tasks.sync.SyncSource
import org.tasks.extensions.guarded
import org.tasks.filters.CaldavFilter
import org.tasks.filters.CustomFilter
import org.tasks.filters.EmptyFilter
import org.tasks.filters.Filter
import org.tasks.filters.FilterProvider.Companion.REQUEST_NEW_FILTER
import org.tasks.filters.FilterProvider.Companion.REQUEST_NEW_TAGS
import org.tasks.filters.FilterSettingsViewModel
import org.tasks.filters.key
import org.tasks.filters.FilterPreferenceCodec
import org.tasks.filters.MyTasksFilter
import org.tasks.filters.PickAllFilter
import org.tasks.filters.SearchFilter
import org.tasks.preferences.TasksPreferences
import org.tasks.filters.TagFilter
import org.tasks.kmp.org.tasks.themes.ColorProvider
import org.tasks.compose.rememberDateFormatter
import org.tasks.service.UndoRedoExecutor
import org.tasks.service.UndoRedoStore
import org.tasks.service.UpgradeState
import org.tasks.tasklist.SectionedDataSource
import org.tasks.tasklist.TasksResults
import org.tasks.kmp.org.tasks.themes.ColorProvider.BLUE_500
import org.tasks.themes.BaseTheme
import org.tasks.themes.ThemeColorSpring
import org.tasks.themes.floatingBarColors
import org.tasks.themes.rememberThemeColor
import org.tasks.themes.isDarkTheme
import org.tasks.themes.TasksTheme
import org.tasks.time.DateTimeUtils2.currentTimeMillis
import org.tasks.reminders.SNOOZE_PICKER_OFFSET
import org.tasks.viewmodel.AppViewModel
import org.tasks.viewmodel.CaldavCalendarSettingsViewModel
import org.tasks.viewmodel.DrawerViewModel
import org.tasks.viewmodel.EtebaseCalendarSettingsViewModel
import org.tasks.viewmodel.LocalListSettingsViewModel
import org.tasks.viewmodel.TagSettingsViewModel
import org.tasks.viewmodel.FilterPickerViewModel
import org.tasks.viewmodel.ListSettingsViewModel
import org.tasks.viewmodel.GoogleTaskListSettingsViewModel
import org.tasks.viewmodel.MicrosoftListSettingsViewModel
import org.tasks.viewmodel.MainSettingsViewModel
import org.tasks.viewmodel.PendingTaskSaves
import org.tasks.viewmodel.ProCardViewModel
import org.tasks.viewmodel.OnboardingNavigation
import org.tasks.viewmodel.OnboardingScreen
import org.tasks.viewmodel.OnboardingState
import org.tasks.viewmodel.routeOnboarding
import org.tasks.viewmodel.SubscriptionOnboardingViewModel
import org.tasks.viewmodel.SortSettingsViewModel
import org.tasks.viewmodel.TaskEditViewModel
import org.tasks.viewmodel.TaskListViewModel
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.blocked_by_sequence
import tasks.kmp.generated.resources.blocked_by_subtasks
import tasks.kmp.generated.resources.blocked_waiting_on
import tasks.kmp.generated.resources.sync_now
import tasks.kmp.generated.resources.no_task_selected
import tasks.kmp.generated.resources.add_account
import tasks.kmp.generated.resources.add_platform_account
import tasks.kmp.generated.resources.back
import tasks.kmp.generated.resources.dismiss
import tasks.kmp.generated.resources.local_list_description
import tasks.kmp.generated.resources.local_list_title
import tasks.kmp.generated.resources.caldav
import tasks.kmp.generated.resources.etesync
import tasks.kmp.generated.resources.failed_to_save_task
import tasks.kmp.generated.resources.gtasks_GPr_header
import tasks.kmp.generated.resources.not_available_desktop
import tasks.kmp.generated.resources.resize_panes
import tasks.kmp.generated.resources.settings
import tasks.kmp.generated.resources.url_sponsor
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun App(
    openUrl: (String) -> Unit = {},
    environments: List<TasksServerEnvironment.Environment> = emptyList(),
    currentEnvironment: String = TasksServerEnvironment.ENV_PRODUCTION,
    onSelectEnvironment: (String) -> Unit = {},
) {
    val uriHandler = remember(openUrl) {
        object : androidx.compose.ui.platform.UriHandler {
            override fun openUri(uri: String) {
                val normalized = when {
                    uri.contains("://") || uri.startsWith("mailto:") -> uri
                    else -> "https://$uri"
                }
                openUrl(normalized)
            }
        }
    }
    val tasksPreferences = koinInject<TasksPreferences>()
    // Mirror the date/time display flags into the global DateFormatPreferences so the
    // DateFormatter (and every surface formatting through it) reflects toggles live,
    // including the initial value at startup.
    LaunchedEffect(tasksPreferences) {
        tasksPreferences.flow(TasksPreferences.alwaysDisplayFullDate, false)
            .onEach { org.tasks.kmp.org.tasks.time.DateFormatPreferences.alwaysDisplayFullDate.value = it }
            .launchIn(this)
        tasksPreferences.flow(TasksPreferences.timeBlindLabels, false)
            .onEach { org.tasks.kmp.org.tasks.time.DateFormatPreferences.timeBlindLabels.value = it }
            .launchIn(this)
    }
    val baseTheme by remember { tasksPreferences.flow(TasksPreferences.theme, BaseTheme.DEFAULT) }
        .collectAsState(initial = BaseTheme.DEFAULT)
    val storedColor by remember { tasksPreferences.flow(TasksPreferences.themeColor, BLUE_500) }
        .collectAsState(initial = BLUE_500)
    // Setting: swap scenes instantly instead of animating the pane slide and the sidebar
    // expand/shrink. Read reactively so toggling it in settings takes effect immediately.
    val reduceAnimations by remember { tasksPreferences.flow(TasksPreferences.reduceAnimations, false) }
        .collectAsState(initial = false)
    // The setting also drives the device animation scale, so library-internal animations we
    // don't own (drawer settle spring, switch, dropdown fades) snap too. Restores the saved
    // values when turned off; no-op on platforms without such a setting.
    val systemAnimationScale = koinInject<org.tasks.compose.SystemAnimationScaleWriter>()
    LaunchedEffect(reduceAnimations) {
        systemAnimationScale.applyReducedMotion(reduceAnimations)
    }
    val themeColor = ColorProvider.getColor(storedColor, isDarkTheme(baseTheme), adjust = true)
    TasksTheme(theme = baseTheme, primary = themeColor) {
        val upgradeState = koinInject<UpgradeState>()
        val upgraded by produceState(upgradeState.isReady) {
            upgradeState.awaitReady("App")
            value = true
        }
        if (!upgraded) {
            UpgradingScreen()
            return@TasksTheme
        }
        val repeatRuleToString = koinInject<org.tasks.repeats.RepeatRuleToString>()
        val tagDataDao = koinInject<org.tasks.data.dao.TagDataDao>()
        val syncAdapters = koinInject<org.tasks.sync.SyncAdapters>()
        val is24Hour = org.tasks.time.is24HourFormat()
        val taskEditDependencies = remember(repeatRuleToString, tagDataDao, syncAdapters, is24Hour) {
            org.tasks.compose.edit.TaskEditDependencies(
                repeatRuleToString = repeatRuleToString,
                createTagPickerViewModel = { org.tasks.tags.TagPickerViewModel(tagDataDao, syncAdapters) },
                is24HourFormat = is24Hour,
            )
        }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalUriHandler provides uriHandler,
            org.tasks.compose.edit.LocalTaskEditDependencies provides taskEditDependencies,
            org.tasks.compose.LocalReduceAnimations provides reduceAnimations,
        ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            val appViewModel = koinViewModel<AppViewModel>()
            val configuration = koinInject<PlatformConfiguration>()
            val reporting = koinInject<Reporting>()
            val pendingSaves = koinInject<PendingTaskSaves>()
            val completionRefusals = koinInject<org.tasks.service.CompletionRefusals>()
            val subtaskTrees = koinInject<SubtaskTreeRegistry>()
            val hasAccount by appViewModel.hasAccount.collectAsState()
            val subscriptionProvider = koinInject<SubscriptionProvider>()
            val stripePurchases = koinInject<StripePurchases>()
            val koin = getKoin()
            val storeBillingProvider = remember(koin) { koin.getOrNull<StoreBillingProvider>() }
            val subscriptionInfo by subscriptionProvider.subscription.collectAsState(initial = null)
            var cloudSignInSource by rememberSaveable { mutableStateOf<String?>(null) }
            var cloudSignInProvider by rememberSaveable { mutableStateOf<SignInProvider?>(null) }
            val signInProviders = if (configuration.appStore == AppStore.APP_STORE) {
                APP_STORE_SIGN_IN_PROVIDERS
            } else {
                DEFAULT_SIGN_IN_PROVIDERS
            }
            var platformSignIn by rememberSaveable { mutableStateOf<String?>(null) }
            var wasInOnboarding by rememberSaveable { mutableStateOf(false) }
            var wasInCloudOnboarding by rememberSaveable { mutableStateOf(false) }

            // Layout geometry is read off the main thread; hold the first frame until it lands
            // rather than drawing defaults and animating to the stored values a frame later. Read
            // from AppViewModel, which is built either way - gating on a view model that also runs
            // the drawer's filter queries meant running those queries behind the welcome screen.
            //
            // It only ever goes from null to a value, so this gate cannot close again: everything
            // below - the back stack, and every view model hanging off it - lives inside this
            // branch, and re-entering the gate would dispose the lot.
            val layout = appViewModel.layout.collectAsState().value

            SnoozeRequests()

            if (hasAccount == null || layout == null) {
                return@Surface
            }

            val backStack = rememberNavBackStack(
                SavedStateConfiguration {
                    serializersModule = SerializersModule {
                        polymorphic(NavKey::class) {
                            subclass(WelcomeDestination::class, WelcomeDestination.serializer())
                            subclass(AddAccountDestination::class, AddAccountDestination.serializer())
                            subclass(CaldavSignInDestination::class, CaldavSignInDestination.serializer())
                            subclass(EtebaseSignInDestination::class, EtebaseSignInDestination.serializer())
                            subclass(TaskListDestination::class, TaskListDestination.serializer())
                            subclass(TaskEditDestination::class, TaskEditDestination.serializer())
                            subclass(SettingsDestination::class, SettingsDestination.serializer())
                            subclass(LinkDesktopDestination::class, LinkDesktopDestination.serializer())
                            subclass(RestorePurchasesDestination::class, RestorePurchasesDestination.serializer())
                            subclass(PricingDestination::class, PricingDestination.serializer())
                            subclass(
                                SubscriptionOnboardingDestination::class,
                                SubscriptionOnboardingDestination.serializer(),
                            )
                        }
                    }
                },
                if (hasAccount == true) TaskListDestination else WelcomeDestination,
            )

            // The back stack only lives in this composition, but the in-app MCP server needs to
            // answer "which task is the user looking at?" - so mirror the open task's id into a
            // long-lived store. Opening a task sets it, closing the edit pane (or leaving the app)
            // clears it.
            val selectedTaskStore = koinInject<SelectedTaskStore>()
            LaunchedEffect(selectedTaskStore) {
                snapshotFlow {
                    backStack.filterIsInstance<TaskEditDestination>().lastOrNull()?.taskId
                }
                    .distinctUntilChanged()
                    .collect { selectedTaskStore.update(it) }
            }

            // This also runs on a fresh composition after the activity is recreated, when the back
            // stack has already been restored and hasAccount hasn't actually changed. So it has to
            // decide from the stack's contents, not from "is the top the one screen I expect":
            // anything else wipes a restored settings, pricing or sign-in screen on every rotation.
            // Driven off the stack as well as off hasAccount, not keyed on hasAccount alone. The
            // Add Account exemption below defers the decision, and hasAccount comes from a
            // watch-the-database flow that cannot re-emit the same value - so keying on it left the
            // deferred case never revisited: backing out of Add Account with no account landed on a
            // task list with no view models, nothing rendered in either pane and no way back to
            // onboarding.
            LaunchedEffect(Unit) {
                combine(
                    snapshotFlow { hasAccount },
                    snapshotFlow { backStack.isAddingAccount() },
                    tasksPreferences.flow(TasksPreferences.needsCloudOnboarding, false),
                ) { account, addingAccount, needsCloud ->
                    Triple(account, addingAccount, needsCloud)
                }
                    .distinctUntilChanged()
                    .collect { (account, addingAccount, needsCloud) ->
                        val routing = routeOnboarding(
                            state = OnboardingState(wasInOnboarding, wasInCloudOnboarding),
                            hasAccount = account,
                            needsCloudOnboarding = needsCloud,
                            isImporting = false,
                            isAddingAccount = addingAccount,
                        )
                        wasInOnboarding = routing.state.wasInOnboarding
                        wasInCloudOnboarding = routing.state.wasInCloudOnboarding
                        when (val navigation = routing.navigation) {
                            is OnboardingNavigation.Push ->
                                backStack.push(navigation.screen.destination)
                            is OnboardingNavigation.ClearBackStack ->
                                backStack.replaceAllWith(navigation.screen.destination)
                            null -> Unit
                        }
                    }
            }

            // Not built during onboarding. All three start querying the moment they are constructed
            // - the task list from its own state flow, the drawer and the picker from init - and
            // none of them has an account to query for yet, so building them unconditionally had
            // them running the task list, drawer and list-picker queries behind the welcome screen.
            val accountScope = rememberAccountViewModelStoreOwner(hasAccount == true)
            val taskListViewModel = if (hasAccount == true) {
                koinViewModel<TaskListViewModel>(viewModelStoreOwner = accountScope)
            } else {
                null
            }
            val drawerViewModel = if (hasAccount == true) {
                koinViewModel<DrawerViewModel>(viewModelStoreOwner = accountScope)
            } else {
                null
            }
            // Scoped to the app rather than to the task edit nav entry. Inside the entry it was
            // rebuilt on every task open, re-running listPickerItems() and allLists() each time.
            val listPickerViewModel = if (hasAccount == true) {
                koinViewModel<FilterPickerViewModel>(
                    viewModelStoreOwner = accountScope,
                    key = "list_picker",
                    parameters = { org.koin.core.parameter.parametersOf(true) },
                )
            } else {
                null
            }

            val topDestination = backStack.lastOrNull()
            val showChrome = topDestination is TaskListDestination || topDestination is TaskEditDestination
            val hasDetailOpen = topDestination is TaskEditDestination

            // One-way link from navigation to the list: opening a task anywhere (list row,
            // subtask link, chip) selects it in the list. The selection itself lives in the
            // list's state (M3 selection list) and persists while the list is visible -
            // closing the editor keeps the highlight; switching lists clears it.
            LaunchedEffect(topDestination) {
                (topDestination as? TaskEditDestination)
                    ?.let { taskListViewModel?.selectTask(it.taskId) }
            }

            val density = LocalDensity.current
            val layoutDirection = LocalLayoutDirection.current
            val windowWidth = currentWindowDpSize().width
            val wideLayout = windowWidth >= 600.dp

            val storedSidebarWidth = layout.sidebarWidth
            val storedPaneWidth = layout.taskListPaneWidth
            val sidebarExpanded = layout.sidebarExpanded
            // The start edge, not the left one. The sidebar is laid out at the start, so in RTL it
            // has to reserve the right-hand inset - and this is no longer only padding: every width
            // decision below is computed from it, so taking the wrong side told the app it had space
            // it didn't and let it pick a two-pane layout that squeezed the editor under its minimum.
            val sidebarCutout = platformSidebarInsets().calculateStartPadding(layoutDirection)

            // With a task open the panes come first, and the sidebar gives way in steps rather than
            // all at once: expanded sidebar, then rail, then nothing. Every step has to leave room
            // for both panes - a sidebar of any width beside a lone editor is clutter, not
            // navigation - so the only thing that changes between the steps is the footprint.
            val sidebarNeeds = if (hasDetailOpen) TwoPaneMinWidth else TaskListPaneMinWidth
            // Widths are clamped for display only. The stored preference is never overwritten by a
            // window too narrow to honour it, so it comes back when there's room again.
            val maxSidebarWidth =
                (windowWidth - sidebarCutout - PanelGutterWidth - sidebarNeeds)
                    .coerceAtLeast(SidebarMinWidth)
            // Non-null only while the user is dragging the sidebar handle.
            var draggedSidebarWidth by remember { mutableStateOf<Dp?>(null) }
            val sidebarWidth = (draggedSidebarWidth ?: storedSidebarWidth)
                .coerceIn(SidebarMinWidth, maxSidebarWidth)

            val expandedSidebarSpace = sidebarCutout + sidebarWidth + PanelGutterWidth
            val railSidebarSpace = sidebarCutout + SidebarRailWidth
            // The rail is the cheapest footprint there is, so if the panes don't fit beside it they
            // don't fit beside any sidebar. Both rungs have to be monotonic in the sidebar's own
            // state, or the menu button inverts: testing "does the *current* footprint fit" made
            // expanding hide the sidebar wherever the drawer didn't fit but the rail did. Which
            // rung applies never depends on sidebarExpanded, and - because maxSidebarWidth is
            // clamped against the same sidebarNeeds - never on the live drag width either.
            val showSidebar = wideLayout &&
                (!hasDetailOpen || windowWidth >= TwoPaneWindowMinWidth) &&
                windowWidth - railSidebarSpace >= sidebarNeeds
            // maxSidebarWidth is clamped up to SidebarMinWidth, so there is a band of widths - with
            // a task open, roughly 840dp to 888dp - where the rail fits beside the panes but no
            // sidebar can ever expand beside them. Everything that offers to expand has to know,
            // or it offers something that cannot happen.
            val canExpandSidebar = showSidebar &&
                windowWidth - expandedSidebarSpace >= sidebarNeeds
            val sidebarShownExpanded = canExpandSidebar && sidebarExpanded
            // Stepping between the rail and the expanded sidebar is a step, never a stretch: the
            // width jumps. An interpolated width relayouts every drawer row once per frame - on
            // the Fire that is the visible "stretch" while the drawer slides, and the reason the
            // open animation reads as bad. Whatever softness is wanted is carried by alpha (the
            // pane fade below), not by size.
            val sidebarExpandProgress = if (sidebarShownExpanded) 1f else 0f
            val currentSidebarWidth = lerp(SidebarRailWidth, sidebarWidth, sidebarExpandProgress)
            // Where the sidebar is going, never where it currently is. Everything below decides how
            // many panes there are, and the scene strategy tears the editor pane down and rebuilds
            // it whenever that answer changes - so an answer derived from a value that is mid-flight
            // flips twice per animation. Opening a task at ~850dp collapses the sidebar to a rail,
            // and reading the in-flight width there said "one pane" for the first half of the
            // collapse and "two panes" for the rest. The panes are laid out inside whatever the
            // animating sidebar leaves them either way; it is only the count that has to hold still.
            val sidebarSpace = if (showSidebar) {
                sidebarCutout +
                    if (sidebarShownExpanded) sidebarWidth + PanelGutterWidth else SidebarRailWidth
            } else {
                0.dp
            }
            val paneAreaWidth = windowWidth - sidebarSpace
            // The window size class decides whether two panes are wanted; the space actually left
            // over beside the sidebar decides whether they fit.
            val twoPaneLayout =
                windowWidth >= TwoPaneWindowMinWidth && paneAreaWidth >= TwoPaneMinWidth
            val maxListPaneWidth = (paneAreaWidth - PanelGutterWidth - TaskEditPaneMinWidth)
                .coerceAtLeast(TaskListPaneMinWidth)
            val listPaneWidth = storedPaneWidth.coerceIn(TaskListPaneMinWidth, maxListPaneWidth)

            val paneExpansionState = rememberPaneExpansionState()
            LaunchedEffect(paneExpansionState, listPaneWidth, density) {
                paneExpansionState.setFirstPaneWidth(with(density) { listPaneWidth.roundToPx() })
            }
            val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
            // Two panes only while a task is actually open. With no editor to show, the detail
            // pane would hold nothing but the no-task-selected placeholder - so the list takes the
            // whole width instead, and the partition reopens (at the stored pane width) the moment
            // a task is selected.
            val windowPaneDirective = remember(windowAdaptiveInfo, twoPaneLayout, hasDetailOpen) {
                val directive = calculatePaneScaffoldDirective(windowAdaptiveInfo)
                    .copy(horizontalPartitionSpacerSize = PanelGutterWidth)
                if (twoPaneLayout && hasDetailOpen) directive
                else directive.copy(maxHorizontalPartitions = 1)
            }
            val paneDirective = rememberHeldPaneDirective(
                directive = windowPaneDirective,
                showing = backStack.lastOrNull().let {
                    it is TaskListDestination || it is TaskEditDestination
                },
            )
            val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(
                // Fix for the dead-wheel/dead-drag regression: with maxHorizontalPartitions = 1
                // (no task open) the strategy returned a null scene, so NavDisplay rendered the
                // list through its plain fallback. That fallback composed the LazyColumn once with
                // the pre-data measure and never revalidated it — the wheel handler consulted the
                // frozen geometry (canScrollForward/Backward both false, stale total) and refused
                // every event; reorderable row lookups died the same way. Opening any task remounted
                // the list through the scaffold and "healed" it — matching Alex's discriminator
                // exactly. Letting the scaffold own the single-pane layout keeps the list in the
                // same measured path in both states.
                shouldHandleSinglePaneLayout = true,
                directive = paneDirective,
                paneExpansionState = paneExpansionState,
                paneExpansionDragHandle = { state ->
                    TaskListPaneDragHandle(
                        paneExpansionState = state,
                        width = listPaneWidth,
                        maxWidth = maxListPaneWidth,
                        storedWidth = storedPaneWidth,
                        onWidthChanged = { appViewModel.setTaskListPaneWidth(it) },
                    )
                },
            )

            val taskListState = taskListViewModel?.state?.collectAsState()?.value
            val drawerState = drawerViewModel?.let { it.state.collectAsState().value }
                ?: EmptyDrawerState
            // NOT rememberDrawerState: that is rememberSaveable, and DrawerState's
            // saver persists targetValue - a drawer left open at process death was
            // replayed open on the next start. The lifecycle save happens before
            // any ON_STOP snap can run, so persistence itself is the bug: keep the
            // state composition-only and every fresh start is Closed, by
            // construction (Alex: drawer must never greet the user on startup).
            val materialDrawerState = remember { DrawerState(DrawerValue.Closed) }
            val chromeScope = rememberCoroutineScope()
            // Alex: the drawer must never survive a background round-trip - the app
            // reopening (or being opened by a notification deep link) with the drawer
            // covering the task list is never wanted. Collapse it whenever we stop.
            val chromeLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
            DisposableEffect(chromeLifecycle) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    when (event) {
                        // Snap, never animate: while stopped there are no frames,
                        // so an animateTo suspends forever and the open value gets
                        // captured into saved-instance-state (rememberDrawerState is
                        // saveable) — process death then restores the drawer OPEN.
                        androidx.lifecycle.Lifecycle.Event.ON_STOP ->
                            if (materialDrawerState.isOpen) {
                                chromeScope.launch { materialDrawerState.snapTo(DrawerValue.Closed) }
                            }
                        // Catch-all: a restored (saved-state) or raced-open drawer
                        // must never greet the user on entry.
                        androidx.lifecycle.Lifecycle.Event.ON_START ->
                            if (materialDrawerState.isOpen) {
                                chromeScope.launch { materialDrawerState.snapTo(DrawerValue.Closed) }
                            }
                        else -> Unit
                    }
                }
                chromeLifecycle.lifecycle.addObserver(observer)
                onDispose { chromeLifecycle.lifecycle.removeObserver(observer) }
            }
            val chromeCaldavDao = koinInject<CaldavDao>()
            val tasksAccountDataRepository = koinInject<TasksAccountDataRepository>()
            val isDarkChrome = isDarkTheme()
            var newListAccountId by rememberSaveable { mutableStateOf<Long?>(null) }
            var createTaskAfterList by rememberSaveable { mutableStateOf(false) }
            var showNewTag by rememberSaveable { mutableStateOf(false) }
            var showNewFilterTemplate by rememberSaveable { mutableStateOf(false) }
            var filterEditorTemplate by rememberSaveable { mutableStateOf<Int?>(null) }
            var filterEditorKey by rememberSaveable { mutableStateOf<String?>(null) }
            val writableListFlow = remember(chromeCaldavDao) { chromeCaldavDao.watchHasWritableList() }
            val hasWritableList by writableListFlow.collectAsState(initial = true)

            // Seeded here rather than in the task list nav entry: that entry is disposed whenever a
            // task is opened in single-pane, and re-running this on back would undo the user's pick.
            val filterCodec = koinInject<FilterPreferenceCodec>()
            LaunchedEffect(taskListViewModel) {
                if (taskListViewModel != null &&
                    taskListViewModel.state.value.filter is EmptyFilter
                ) {
                    taskListViewModel.setFilter(startupFilter(tasksPreferences, filterCodec))
                }
            }

            // MCP set_current_view (SPEC-mcp-settings-sync D-M7.4): navigate the running UI to a
            // filter the agent requested. The tool records the selection preference itself; this
            // only closes the loop for the visible screen - the drawer mirror below then follows
            // automatically, because setFilter is the single source of truth.
            val mcpTaskRequests = koinInject<TaskRequests>()
            LaunchedEffect(mcpTaskRequests) {
                mcpTaskRequests.filterRequests.collect { encoded ->
                    filterCodec.decode(encoded)?.let { taskListViewModel?.setFilter(it) }
                }
            }

            // The one place the drawer's selection is set. Everywhere that changes the filter -
            // the drawer itself, the list and tag dialogs, the seed above, a restored back stack -
            // goes through the task list view model, so mirroring it here rather than at each of
            // those call sites leaves nothing to keep in sync by hand.
            LaunchedEffect(taskListState?.filter) {
                taskListState?.filter?.let { filter ->
                    drawerViewModel?.setSelectedFilter(filter)
                    if (filter !is EmptyFilter && filter !is SearchFilter) {
                        filterCodec.encode(filter)?.let {
                            tasksPreferences.set(TasksPreferences.lastViewedList, it)
                        }
                    }
                }
            }

            // Track the filter before search activates, so we can restore it when search deactivates.
            var previousFilter by remember { mutableStateOf<Filter?>(null) }
            // Track sidebar search FAB collapse (hoisted for access in search wiring LaunchedEffect)
            var sidebarSearchCollapsed by remember { mutableStateOf(false) }

            // Wire drawer search query to task list view model.
            // The drawer's menuQuery is the single source of truth for the search text.
            // When it transitions empty->non-empty, we save the current filter as previousFilter.
            // When it transitions non-empty->empty AND the search UI collapses (modal drawer closes
            // or sidebar collapses or sidebar search FAB collapses), we restore previousFilter and clear the search query.
            LaunchedEffect(taskListViewModel, drawerViewModel, materialDrawerState, sidebarShownExpanded) {
                if (taskListViewModel == null || drawerViewModel == null) return@LaunchedEffect
                var wasSearchActive = false
                drawerViewModel.state
                    .map { it.menuQuery }
                    .distinctUntilChanged()
                    .collect { query: String ->
                        val isSearchActive = query.isNotBlank()
                        // Search activation: empty -> non-empty
                        if (!wasSearchActive && isSearchActive) {
                            previousFilter = taskListViewModel.state.value.filter
                        }
                        // Search deactivation: non-empty -> empty AND search UI collapsed
                        val searchUICollapsed = !materialDrawerState.isOpen
                            || !sidebarShownExpanded
                            || sidebarSearchCollapsed
                        if (wasSearchActive && !isSearchActive && searchUICollapsed) {
                            previousFilter?.let { filter ->
                                taskListViewModel.setFilter(filter)
                                taskListViewModel.setSearchQuery(null)
                            }
                            previousFilter = null
                            sidebarSearchCollapsed = false
                        }
                        wasSearchActive = isSearchActive
                        // Always propagate query to task list view model. The drawer's query is a
                        // raw non-null String ("" when empty); the view model's contract is tri-state
                        // (null = active filter, blank = My Tasks, non-blank = search), so a blank
                        // query must map to null or every filter selection is masked by My Tasks.
                        taskListViewModel.setSearchQuery(query.ifBlank { null })
                    }
            }

            fun closeDetail() {
                if (backStack.lastOrNull() is TaskEditDestination) {
                    backStack.removeLastOrNull()
                }
            }

            fun openTask(destination: TaskEditDestination): Boolean {
                // The detail entry has to sit directly on the list entry: ListDetailSceneStrategy
                // walks back from the top and stops at the first entry belonging to another scene,
                // so anything wedged in between collapses the scene to the editor alone and leaves
                // back pointing at that screen instead of the list.
                return Snapshot.withMutableSnapshot {
                    val listIndex = backStack.indexOfLast { it is TaskListDestination }
                    // No task list on the stack at all means this request has outlived the screen it
                    // came from: the last account went away and onboarding replaced everything.
                    // Rebuilding the stack here destroyed that onboarding - or an in-flight sign-in
                    // - and dropped an accountless user onto a task list and editor that have no
                    // view models to render with.
                    if (listIndex < 0) {
                        return@withMutableSnapshot false
                    }
                    // Only ever displaces another editor. Callers can suspend on the way here - the
                    // FAB waits for a list to be created first - and the user can have opened
                    // settings in the meantime; popping that would clear its view models and saved
                    // state and drop them into an editor they never asked for. A request that stale
                    // is dropped instead.
                    if (backStack.drop(listIndex + 1).any { it !is TaskEditDestination }) {
                        return@withMutableSnapshot false
                    }
                    while (backStack.size > listIndex + 1) {
                        backStack.removeLastOrNull()
                    }
                    backStack.add(destination)
                    true
                }
            }

            //
            val taskRequests = koinInject<TaskRequests>()
            LaunchedEffect(taskRequests) {
                taskRequests.openRequests.collect { request ->
                    //
                    request.complete(
                        guarded(
                            tag = "App",
                            what = "Failed to open ${request.destination}",
                            fallback = false,
                        ) {
                            openTask(request.destination)
                        }
                    )
                }
            }

            fun applyOpen(action: OpenTask, destination: TaskEditDestination) {
                when (action) {
                    is OpenTask.Ignore -> Unit
                    is OpenTask.Replace -> openTask(destination)
                    is OpenTask.Stack -> Snapshot.withMutableSnapshot {
                        backStack.add(destination)
                    }
                    is OpenTask.Resume -> Snapshot.withMutableSnapshot {
                        while (backStack.size > action.index + 1) {
                            backStack.removeLastOrNull()
                        }
                    }
                }
            }

            fun openSubtask(destination: TaskEditDestination) {
                applyOpen(openSubtask(backStack, destination), destination)
            }

            fun openTaskFromList(destination: TaskEditDestination) {
                applyOpen(
                    openTaskFromList(
                        backStack = backStack,
                        destination = destination,
                        heldByEditor = subtaskTrees.holds(
                            destination.taskId,
                            destination.remoteId,
                        ),
                        doomedByEditor = subtaskTrees.isDoomed(
                            destination.taskId,
                            destination.remoteId,
                        ),
                    ),
                    destination,
                )
            }

            // "Move into another task" pick state: while [pickTargetTaskId] is
            // non-null the list pane runs in pick mode for that task - its
            // search is open, the search hides the task and its subtree, and
            // tapping a row picks it as the destination instead of opening it.
            var pickTargetTaskId by rememberSaveable { mutableStateOf<Long?>(null) }
            var pickedExistingTask by remember { mutableStateOf<PickedTask?>(null) }
            // The edit pane's "Find existing task..." field is the pick's
            // search input: its text live-filters the list pane's results
            // (see [TaskListPane]), which hides its own search bar while
            // pick mode runs.
            var pickQuery by rememberSaveable { mutableStateOf("") }
            // Focusing the find field widens the pick search to My Tasks:
            // typing a search means the destination is not visible in the
            // currently selected list. [pickExpandedToAll] remembers that
            // widening and [pickSnapshotFilter] remembers the filter that
            // was selected when the panel OPENED, so any cancel path (X,
            // Esc, clearing the find field, closing the edit pane) restores
            // exactly that list - even if the drawer was used to poke
            // around while searching.
            var pickExpandedToAll by rememberSaveable { mutableStateOf(false) }
            var pickSnapshotFilter by remember { mutableStateOf<Filter?>(null) }

            fun endPick() {
                pickTargetTaskId = null
                pickedExistingTask = null
                pickQuery = ""
                if (pickExpandedToAll) {
                    pickExpandedToAll = false
                    pickSnapshotFilter?.let { taskListViewModel?.setFilter(it) }
                    pickSnapshotFilter = null
                }
            }

            // The pick only exists for the edit pane it was started from: every path that closes
            // that pane (the drawer's list switch, the pane's close button, a restored back
            // stack) leaves the list pane behind, and a surviving pick would keep routing row
            // taps to onPickTask instead of opening the tapped task and keep the view model
            // masking the selected filter with the pick's all-task search - the ""-masks-the-
            // filter class of regression from upstream PR #4803. Reset the state so the pane
            // returns to the ordinary list.
            LaunchedEffect(hasDetailOpen) {
                if (!hasDetailOpen) endPick()
            }

            // The filter is passed in rather than read from taskListState: a caller that just
            // called setFilter still sees the previous value here, because the collector that
            // publishes it hasn't been dispatched yet.
            // Read through these rather than closing over the values directly. NavDisplay builds
            // its entries inside a remember keyed on the back stack, so a callback an entry
            // captured keeps whatever these were at the last navigation - and window geometry, the
            // selected filter and "is there a writable list" all change without one.
            val currentTaskListState by rememberUpdatedState(taskListState)
            val currentHasWritableList by rememberUpdatedState(hasWritableList)
            val currentCanExpandSidebar by rememberUpdatedState(canExpandSidebar)
            val currentSidebarShownExpanded by rememberUpdatedState(sidebarShownExpanded)

            fun navigateToNewTask(filter: Filter? = currentTaskListState?.filter) {
                reporting.addTask("fab")
                openTask(
                    TaskEditDestination(
                        taskId = 0L,
                        remoteId = UUIDHelper.newUUID(),
                        listId = (filter as? CaldavFilter)?.calendar?.id,
                        tagUuid = (filter as? TagFilter)?.uuid,
                    )
                )
            }

            val onCreateTask: () -> Unit = {
                chromeScope.launch {
                    if (currentHasWritableList) {
                        navigateToNewTask()
                    } else {
                        val account = chromeCaldavDao.getAccountForNewList(tasksAccountDataRepository)
                        if (account != null) {
                            createTaskAfterList = true
                            newListAccountId = account.id
                        } else {
                            chromeCaldavDao.getLocalList()
                            navigateToNewTask()
                        }
                    }
                }
            }

            // Home-screen widget "add" tap: open the new-task editor prescoped to the
            // widget's list. MainActivity retries while this collector is (re)building with
            // the back stack, mirroring the notification deep-link handshake.
            val widgetRequests = koinInject<WidgetRequests>()
            LaunchedEffect(widgetRequests) {
                widgetRequests.newTask
                    .onEach { encoded ->
                        navigateToNewTask(filterCodec.decode(encoded))
                    }
                    .launchIn(this)
            }

            val onMenuClick: () -> Unit = {
                if (currentCanExpandSidebar) {
                    // Toggles what is actually on screen, not the stored preference. Where the two
                    // disagree the preference is one this window can't honour, and writing the
                    // flipped value back inverts the button the next time it can.
                    appViewModel.setSidebarExpanded(!currentSidebarShownExpanded)
                } else {
                    // Either narrow, or wide with the sidebar pinned to the rail. A rail has
                    // nowhere to show list names, so the menu button opens the modal drawer.
                    chromeScope.launch {
                        if (materialDrawerState.isOpen) materialDrawerState.closeReducing(reduceAnimations)
                        else materialDrawerState.openReducing(reduceAnimations)
                    }
                }
            }

            // ===== Split-screen dual lists (SPEC-split-screen-lists.md, P1) =====
            // P1 caps the UI at primary + one secondary pane; the drawer transitions are
            // written as pure functions (SplitTransitions) so the N-pane unlock later changes
            // the container, not the rules. Deliberately not persisted (P3 owns DataStore).
            var splitSecondary by remember { mutableStateOf<Filter?>(null) }
            // In-pane editors: each pane swaps its own list for its own editor, never the
            // scaffold's (the single-column click contract keeps working inside split).
            var splitEditA by remember { mutableStateOf<TaskEditDestination?>(null) }
            var splitEditB by remember { mutableStateOf<TaskEditDestination?>(null) }
            // Window back/Escape goes to the editor opened last, not to both panes at once.
            var splitEditorFocusB by remember { mutableStateOf(false) }
            // The proven second-instance escape hatch (the `list_picker` precedent): without
            // the key koin hands back the primary's instance and both panes show one list.
            val splitSecondaryViewModel = if (hasAccount == true) {
                koinViewModel<TaskListViewModel>(
                    viewModelStoreOwner = accountScope,
                    key = "split_secondary",
                )
            } else {
                null
            }
            // Hoisted like the primary list state, so the secondary pane's scroll survives
            // in-pane editor round trips and split toggles.
            val splitSecondaryListState = rememberLazyListState()

            val exitSplit: () -> Unit = {
                splitSecondary = null
                splitEditA = null
                splitEditB = null
            }

            LaunchedEffect(splitSecondary) {
                val filter = splitSecondary
                if (filter != null) {
                    splitSecondaryViewModel?.setFilter(filter)
                }
                // An open in-pane editor belongs to the pane's previous view: replacing or
                // removing the pane retires it with the list it was opened from.
                splitEditB = null
                // Drawer highlight for the secondary role (mirrored state, no requery of the
                // primary's semantics).
                drawerViewModel?.setSplitFilter(filter)
            }

            // Whatever moves the primary filter (chip taps, MCP, pick-mode restores), keeping
            // the same list in both panes is never intended - the split collapses.
            LaunchedEffect(taskListState?.filter) {
                // An open in-pane editor belongs to the pane's previous view: when the
                // primary filter moves under it, the editor retires with the list it was
                // opened from (mirrors closeDetail's single-pane behaviour).
                splitEditA = null
                val primary = taskListState?.filter
                val secondary = splitSecondary
                if (primary != null && secondary != null && primary.areItemsTheSame(secondary)) {
                    exitSplit()
                }
            }

            // Split renders inside the list scene; it stands down for the scaffold editor
            // (a deep link/MCP open), for pick mode (the list pane is the pick's result
            // surface), and below the two-pane width - the state survives every one of
            // those and returns when it does.
            val splitActive = splitSecondary != null &&
                twoPaneLayout &&
                !hasDetailOpen &&
                pickTargetTaskId == null
            val currentSplitActive by rememberUpdatedState(splitActive)

            // Draggable + persisted divider (Alex tweak 2026-11-29): the primary
            // pane's width share, clamped by SplitLayout; loaded once from
            // DataStore, written back when a divider drag ends.
            var splitFraction by remember { mutableFloatStateOf(SplitLayout.DEFAULT_FRACTION) }
            var splitRowWidthPx by remember { mutableFloatStateOf(0f) }
            val splitScope = rememberCoroutineScope()
            LaunchedEffect(Unit) {
                splitFraction = SplitLayout.clamp(
                    tasksPreferences.get(TasksPreferences.splitPaneFraction, SplitLayout.DEFAULT_FRACTION),
                )
            }

            // Auto "My order" while split is active (Alex tweak 2026-11-29): the
            // drag affordances and cross-pane drops require the manual sort, but
            // lists should not be left in manual sort after split ends. The VM-side
            // force is runtime-only (see TaskListViewModel.setForceManualSort): the
            // panes reorder as "My order" while split lives and fall back to each
            // list's own stored sort the moment it deactivates.
            LaunchedEffect(splitActive) {
                taskListViewModel?.setForceManualSort(splitActive)
                splitSecondaryViewModel?.setForceManualSort(splitActive)
            }

            fun createDraftInSecondary(filter: Filter) {
                reporting.addTask("fab")
                splitEditB = TaskEditDestination(
                    taskId = 0L,
                    remoteId = UUIDHelper.newUUID(),
                    listId = (filter as? CaldavFilter)?.calendar?.id,
                    tagUuid = (filter as? TagFilter)?.uuid,
                )
                splitEditorFocusB = true
            }

            // ===== Split cross-pane drag (SPEC-split-screen-lists.md P2) =====
            // One coordinator above both panes: the source pane feeds it the pointer,
            // the target pane hit-tests it, and a cross release lands here as the same
            // TaskMover.move the move-into panel uses (list change, CalDAV remote
            // parent, dirty marking, refresh broadcast — zero new data-layer code).
            val splitDragCoordinator = remember { SplitDragCoordinator() }
            val splitTaskMover = koinInject<org.tasks.data.TaskMover>()
            val splitDragScope = rememberCoroutineScope()
            fun splitMoveInto(targetFilter: Filter?, taskId: Long, parentTaskId: Long) {
                val uuid = (targetFilter as? CaldavFilter)?.uuid ?: return
                splitDragScope.launch {
                    try {
                        splitTaskMover.move(taskId, uuid, parentTaskId)
                    } catch (e: Exception) {
                        // A failed move settles back: the lists simply reload, exactly
                        // like a planner-rejected intra-pane drop.
                        Logger.withTag("App").e(e) { "Split cross-pane move failed" }
                    }
                    // Always reload both panes: a committed move shows the task in its
                    // new home, a rejected one undoes the drag's visual reorder.
                    taskListViewModel?.invalidate()
                    splitSecondaryViewModel?.invalidate()
                }
            }

            val onDrawerItemClick: (DrawerItem) -> Unit = { item ->
                when (item) {
                    is DrawerItem.Filter -> {
                        // Tapping the split secondary normally promotes it to primary anyway -
                        // the split collapses instead of showing the same list twice.
                        splitSecondary = SplitTransitions.afterPrimaryTap(splitSecondary, item.filter)
                        taskListViewModel?.setFilter(item.filter)
                        if (materialDrawerState.isOpen) {
                            chromeScope.launch { materialDrawerState.closeReducing(reduceAnimations) }
                        }
                        // Move-into pick: the drawer narrows the pick search, so the edit pane
                        // (with its open panel) stays and the new selection scopes the results.
                        // Every other drawer choice closes the detail as before.
                        if (pickTargetTaskId == null) closeDetail()
                    }
                    is DrawerItem.Header -> drawerViewModel?.toggleCollapsed(item.header)
                    is DrawerItem.SignIn -> {}
                }
            }

            // Ctrl/Cmd-click in the drawer: add/remove the split secondary instead of
            // switching the primary list (SPEC-split-screen-lists.md; P1 rules live in
            // SplitTransitions.afterCtrlClick).
            val onDrawerItemCtrlClick: (DrawerItem) -> Unit = { item ->
                if (item is DrawerItem.Filter && twoPaneLayout) {
                    splitSecondary = SplitTransitions.afterCtrlClick(
                        primary = currentTaskListState?.filter,
                        secondary = splitSecondary,
                        clicked = item.filter,
                    )
                    if (splitEditB == null) splitEditA = null
                    // Entering split while the scaffold editor is open: the pair takes the
                    // width and the editor closes, matching a plain drawer tap's close.
                    if (splitSecondary != null && hasDetailOpen) closeDetail()
                    // The modal drawer was opened to reach this row; put it away so the
                    // split is actually visible (mirrors the plain-tap behaviour).
                    if (materialDrawerState.isOpen && item is DrawerItem.Filter) {
                        chromeScope.launch { materialDrawerState.closeReducing(reduceAnimations) }
                    }
                }
            }

            val onAddClick: (DrawerItem.Header) -> Unit = { header ->
                when (header.header.addIntentRc) {
                    REQUEST_NEW_TAGS -> showNewTag = true
                    REQUEST_NEW_FILTER -> showNewFilterTemplate = true
                    else -> header.header.id.toLongOrNull()?.let { newListAccountId = it }
                }
            }

            // Lives here, not inside TaskListChrome: the branches below are disposed whenever the
            // chrome is hidden or the window crosses the narrow/wide boundary, and this is no
            // longer inside a nav entry whose saveable state the decorator would preserve.
            val sidebarListState = rememberLazyListState()
            // The modal drawer needs its own. With the sidebar pinned to a rail both are composed
            // at once, and two lists can't share one LazyListState.
            val modalDrawerListState = rememberLazyListState()
            // Hoisted for the same reason as the drawer states: in single-pane the list pane is
            // disposed the moment a task opens, and on this build that disposal was not coming back
            // with its scroll position - pressing back from the editor re-rendered the whole list
            // from the first row. A state owned above the nav display cannot be taken down with a
            // pane, so the open/close round trip lands where the user left it.
            val taskListListState = rememberLazyListState()

            // Shared search mode: the task list's search button toggles search in both the task
            // column (search bar at its bottom) and the navigation drawer (search box at the
            // drawer's bottom). Deliberately has no effect on the drawer's expand/collapse state.
            var searchActive by rememberSaveable { mutableStateOf(false) }

            TaskListChrome(
                onCloudSignIn = { cloudSignInSource = AnalyticsEvents.SOURCE_DRAWER },
                drawerViewModel = drawerViewModel,
                drawerState = drawerState,
                // The effective state, not the stored preference: when the window can't hold an
                // expanded sidebar alongside the panes it is rendered as a rail, and the drawer,
                // its resize handle and the collapse-on-back handler all have to agree with that.
                sidebarExpanded = sidebarShownExpanded,
                onSetSidebarExpanded = { appViewModel.setSidebarExpanded(it) },
                sidebarWidth = currentSidebarWidth,
                sidebarListState = sidebarListState,
                modalDrawerListState = modalDrawerListState,
                onSidebarWidthDelta = { delta ->
                    // Accumulate onto the live drag value: drag deltas are drained in batches with
                    // no recomposition between them, so anything read from the last composition
                    // would be stale by the second delta.
                    val base = draggedSidebarWidth ?: sidebarWidth
                    draggedSidebarWidth = (base + delta)
                        .coerceIn(SidebarMinWidth, maxSidebarWidth)
                },
                onSidebarResizeFinished = {
                    draggedSidebarWidth?.let {
                        appViewModel.setSidebarWidth(
                            resolvePersistedWidth(
                                dragged = it,
                                stored = storedSidebarWidth,
                                maxWidth = maxSidebarWidth,
                            )
                        )
                    }
                    draggedSidebarWidth = null
                },
                materialDrawerState = materialDrawerState,
                hasDetailOpen = hasDetailOpen,
                twoPaneLayout = twoPaneLayout,
                wideLayout = wideLayout,
                showSidebar = showSidebar,
                canExpandSidebar = canExpandSidebar,
                visible = showChrome,
                onDrawerItemClick = onDrawerItemClick,
                onFilterCtrlClick = onDrawerItemCtrlClick,
                onAddClick = onAddClick,
                onSidebarSearchCollapse = { sidebarSearchCollapsed = true },
                searchActive = searchActive,
                onSearchActiveChange = { searchActive = it },
                reduceAnimations = reduceAnimations,
            ) {
            // nav3 builds and caches decorated entries per back stack, and paneMotionMetadata is
            // an eager argument of entry(...) — the metadata map freezes whatever
            // reduceAnimations held when the entry was first created (at cold start that is
            // collectAsState's `initial = false`, before the DataStore flow emits). Scene
            // transitionSpec lambdas re-read the delegate live, which is why only the first
            // transition after a toggle was gated. key() tears down NavDisplay when the gate
            // flips, so entries — and their frozen metadata — are rebuilt with the live value.
            key(reduceAnimations) {
            NavDisplay(
                backStack = backStack,
                sceneStrategies = listOf(listDetailStrategy),
                transitionSpec = {
                    if (reduceAnimations) instantSceneTransition()
                    else defaultTransitionSpec<NavKey>().invoke(this)
                },
                popTransitionSpec = {
                    if (reduceAnimations) instantSceneTransition()
                    else defaultPopTransitionSpec<NavKey>().invoke(this)
                },
                predictivePopTransitionSpec = { swipeEdge ->
                    if (reduceAnimations) instantSceneTransition()
                    else defaultPredictivePopTransitionSpec<NavKey>().invoke(this, swipeEdge)
                },
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider {
                    entry<WelcomeDestination> {
                        LaunchedEffect(Unit) {
                            reporting.logEvent(AnalyticsEvents.SCREEN_WELCOME)
                        }
                        WelcomeScreenLayout(
                            showLegalDisclosure = !configuration.isLibre,
                            showImportBackup = configuration.supportsBackupImport,
                            onSignIn = {
                                backStack.push(AddAccountDestination)
                            },
                            onContinueWithoutSync = {
                                appViewModel.continueWithoutSync()
                            },
                            openLegalUrl = openUrl,
                            environments = environments,
                            currentEnvironment = currentEnvironment,
                            onSelectEnvironment = onSelectEnvironment,
                        )
                    }
                    entry<AddAccountDestination> {
                        LaunchedEffect(Unit) {
                            reporting.logEvent(AnalyticsEvents.SCREEN_ADD_ACCOUNT)
                        }
                        val addAccountViewModel = koinViewModel<AddAccountViewModel>()
                        LaunchedEffect(Unit) {
                            addAccountViewModel.accountAdded.collect {
                                if (backStack.lastOrNull() is AddAccountDestination) {
                                    backStack.removeLastOrNull()
                                }
                            }
                        }
                        LaunchedEffect(platformSignIn) {
                            val platform = platformSignIn ?: return@LaunchedEffect
                            platformSignIn = null
                            addAccountViewModel.signIn(Platform.valueOf(platform))
                        }
                        val signInState by addAccountViewModel.signInState.collectAsState()
                        AddAccountScreen(
                            configuration = configuration,
                            hasTasksAccount = addAccountViewModel.hasTasksAccount,
                            hasPro = addAccountViewModel.hasPro,
                            needsConsent = false,
                            onBack = { backStack.removeLastOrNull() },
                            signIn = { platform ->
                                reporting.logEvent(
                                    AnalyticsEvents.ADD_ACCOUNT,
                                    AnalyticsEvents.PARAM_SOURCE to "onboarding",
                                    AnalyticsEvents.PARAM_SELECTION to platform.name,
                                )
                                if (platform.requiresPro(configuration) && !addAccountViewModel.hasPro) {
                                    backStack.push(PricingDestination(source = platform.name))
                                    return@AddAccountScreen
                                }
                                when (platform) {
                                    Platform.TASKS_ORG -> if (
                                        subscriptionInfo?.isTasksSubscription == true
                                    ) {
                                        cloudSignInSource = platform.name
                                    } else {
                                        backStack.push(
                                            PricingDestination(
                                                mode = PricingMode.CLOUD_ONLY,
                                                source = platform.name,
                                            )
                                        )
                                    }
                                    Platform.CALDAV -> backStack.push(CaldavSignInDestination)
                                    Platform.ETEBASE -> backStack.push(EtebaseSignInDestination)
                                    else -> addAccountViewModel.signIn(platform)
                                }
                            },
                            openUrl = { platform ->
                                // TODO: handle open URL for platform
                            },
                            openLegalUrl = openUrl,
                        )
                        SignInErrorDialog(
                            signInState = signInState,
                            onDismiss = { addAccountViewModel.dismissError() },
                            onRetry = { addAccountViewModel.retry() },
                            reporting = reporting,
                            source = AnalyticsEvents.SOURCE_ADD_ACCOUNT,
                            onPaymentRequired = {
                                backStack.push(PricingDestination(mode = PricingMode.CLOUD_ONLY, source = "sign_in_402"))
                            },
                        )
                    }
                    entry<CaldavSignInDestination> {
                        org.tasks.compose.settings.CaldavSignInScreen(
                            onNavigateBack = { backStack.removeLastOrNull() },
                            onAccountCreated = {
                                if (backStack.lastOrNull() is CaldavSignInDestination) {
                                    backStack.removeLastOrNull()
                                }
                            },
                        )
                    }
                    entry<EtebaseSignInDestination> {
                        org.tasks.compose.settings.EtebaseSignInScreen(
                            onNavigateBack = { backStack.removeLastOrNull() },
                            onAccountCreated = {
                                if (backStack.lastOrNull() is EtebaseSignInDestination) {
                                    backStack.removeLastOrNull()
                                }
                            },
                        )
                    }
                    entry<TaskListDestination>(
                        metadata = ListDetailSceneStrategy.listPane(
                            detailPlaceholder = { NoTaskSelected() },
                        ) + ListDetailSceneStrategy.preferredPaneSize(
                            width = listPaneWidth,
                        ) + paneMotionMetadata(reduceAnimations),
                    ) {
                        // Null only in the frame between the last account going away and the
                        // effect above replacing this entry with onboarding. Rendering a
                        // placeholder rather than nothing at all: an empty pane with no chrome
                        // leaves the user nothing to press if that frame ever turns out to last.
                        val viewModel = taskListViewModel
                        if (viewModel != null && drawerViewModel != null) {
                            // Split renders here, as the list scene's own content: the pane
                            // directive and the scaffold are untouched (with no detail open the
                            // scaffold is a single partition, and the pair fills it). Reads below
                            // are live snapshot state; only the derived layout booleans need the
                            // rememberUpdatedState mirror, because NavDisplay caches this lambda
                            // per back stack.
                            val secondary = splitSecondary
                            val secondaryVm = splitSecondaryViewModel
                            val pickerVm = listPickerViewModel
                            if (currentSplitActive && secondary != null &&
                                secondaryVm != null && pickerVm != null
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .onSizeChanged { splitRowWidthPx = it.width.toFloat() },
                                ) {
                                    Box(modifier = Modifier.weight(splitFraction)) {
                                        val editA = splitEditA
                                        if (editA != null) {
                                            SplitPaneEditor(
                                                destination = editA,
                                                editorKey = "split_edit_A_${editA.taskId}_${editA.remoteId}",
                                                filterPickerViewModel = pickerVm,
                                                filterTint = taskListState?.filter?.tint ?: 0,
                                                backHandlerEnabled = !splitEditorFocusB,
                                                onAddAccount = { backStack.push(AddAccountDestination) },
                                                onSubscribe = { source -> backStack.push(PricingDestination(source = source)) },
                                                onListsChanged = { drawerViewModel.updateFilters() },
                                                onDismiss = { splitEditA = null },
                                            )
                                        } else {
                                            TaskListScreen(
                                                viewModel = viewModel,
                                                drawerViewModel = drawerViewModel,
                                                listState = taskListListState,
                                                onSettingsClick = { backStack.push(SettingsDestination) },
                                                onSubscribe = { source -> backStack.push(PricingDestination(source = source)) },
                                                onAddAccount = { backStack.push(AddAccountDestination) },
                                                onTaskClick = { destination ->
                                                    splitEditA = destination
                                                    splitEditorFocusB = false
                                                    viewModel.selectTask(destination.taskId)
                                                },
                                                onCreateTask = onCreateTask,
                                                onMenuClick = onMenuClick,
                                                searchActive = searchActive,
                                                onSearchActiveChange = { searchActive = it },
                                                splitDragCoordinator = splitDragCoordinator,
                                                splitPaneIndex = 0,
                                                splitAcceptsDrops = taskListState?.filter is CaldavFilter,
                                                onSplitDropHere = { taskId, parentTaskId ->
                                                    splitMoveInto(taskListState?.filter, taskId, parentTaskId)
                                                },
                                            )
                                        }
                                    }
                                    SplitDivider(
                                        onDrag = { dx ->
                                            splitFraction = SplitLayout.dragFraction(
                                                splitFraction, dx, splitRowWidthPx,
                                            )
                                        },
                                        onDragEnd = {
                                            val f = splitFraction
                                            splitScope.launch {
                                                tasksPreferences.set(TasksPreferences.splitPaneFraction, f)
                                            }
                                        },
                                    )
                                    Box(modifier = Modifier.weight(1f - splitFraction)) {
                                        val editB = splitEditB
                                        if (editB != null) {
                                            SplitPaneEditor(
                                                destination = editB,
                                                editorKey = "split_edit_B_${editB.taskId}_${editB.remoteId}",
                                                filterPickerViewModel = pickerVm,
                                                filterTint = secondary.tint,
                                                backHandlerEnabled = splitEditorFocusB,
                                                onAddAccount = { backStack.push(AddAccountDestination) },
                                                onSubscribe = { source -> backStack.push(PricingDestination(source = source)) },
                                                onListsChanged = { drawerViewModel.updateFilters() },
                                                onDismiss = { splitEditB = null },
                                            )
                                        } else {
                                            TaskListScreen(
                                                viewModel = secondaryVm,
                                                drawerViewModel = drawerViewModel,
                                                listState = splitSecondaryListState,
                                                onSettingsClick = { backStack.push(SettingsDestination) },
                                                onSubscribe = { source -> backStack.push(PricingDestination(source = source)) },
                                                onAddAccount = { backStack.push(AddAccountDestination) },
                                                onTaskClick = { destination ->
                                                    splitEditB = destination
                                                    splitEditorFocusB = true
                                                    secondaryVm.selectTask(destination.taskId)
                                                },
                                                onCreateTask = { createDraftInSecondary(secondary) },
                                                onMenuClick = onMenuClick,
                                                // Search stays primary-only in P1 (spec): avoids
                                                // the two-box ambiguity and keeps the drawer's
                                                // shared search toggle unambiguous.
                                                searchActive = false,
                                                onSearchActiveChange = {},
                                                paneRole = TaskPaneRole.Secondary(onRemove = exitSplit),
                                                splitDragCoordinator = splitDragCoordinator,
                                                splitPaneIndex = 1,
                                                splitAcceptsDrops = secondary is CaldavFilter,
                                                onSplitDropHere = { taskId, parentTaskId ->
                                                    splitMoveInto(secondary, taskId, parentTaskId)
                                                },
                                            )
                                        }
                                    }
                                }
                            } else {
                                TaskListScreen(
                                    viewModel = viewModel,
                                    drawerViewModel = drawerViewModel,
                                    listState = taskListListState,
                                    onSettingsClick = { backStack.push(SettingsDestination) },
                                    onSubscribe = { source -> backStack.push(PricingDestination(source = source)) },
                                    onAddAccount = { backStack.push(AddAccountDestination) },
                                    onTaskClick = { destination -> openTaskFromList(destination) },
                                    pickMode = pickTargetTaskId != null,
                                    pickParentFor = pickTargetTaskId,
                                    pickedTaskId = pickedExistingTask?.id,
                                    onPickTask = { task ->
                                        pickedExistingTask = PickedTask(task.id, task.title.orEmpty())
                                        // The field in the panel now shows the picked
                                        // title, not the last query typed.
                                        pickQuery = ""
                                    },
                                    pickQuery = pickQuery,
                                    onPickModeBack = { endPick() },
                                    onCreateTask = onCreateTask,
                                    onMenuClick = onMenuClick,
                                    searchActive = searchActive,
                                    onSearchActiveChange = { searchActive = it },
                                )
                            }
                        } else {
                            LoadingPane()
                        }
                    }
                    entry<TaskEditDestination>(
                        metadata = ListDetailSceneStrategy.detailPane() + paneMotionMetadata(reduceAnimations),
                    ) { destination ->
                        val filterPickerViewModel = listPickerViewModel
                        if (filterPickerViewModel != null) {
                            TaskEditEntry(
                                destination = destination,
                                filterPickerViewModel = filterPickerViewModel,
                                filterTint = taskListState?.filter?.tint ?: 0,
                                onOpenSubtask = { taskId, remoteId, isDraft ->
                                    openSubtask(
                                        TaskEditDestination(
                                            taskId = taskId,
                                            remoteId = remoteId,
                                            isSubtaskDraft = isDraft,
                                        )
                                    )
                                },
                                // The drawer's own handler is registered after this whole subtree
                                // and so takes precedence - see TaskListChrome. This stands the
                                // editor down as well, so a back press while the drawer is open
                                // cannot reach it even if that ordering ever changes.
                                backHandlerEnabled = !materialDrawerState.isOpen,
                                onAddAccount = { backStack.push(AddAccountDestination) },
                                onSubscribe = { source ->
                                    backStack.push(PricingDestination(source = source))
                                },
                                onListsChanged = { drawerViewModel?.updateFilters() },
                                onClose = { closeDetail() },
                                pickedExistingTask = pickedExistingTask,
                                onPickExistingOpen = { taskId ->
                                    if (pickTargetTaskId == null) {
                                        // Panel just opened: snapshot the
                                        // selected filter for the cancel-
                                        // time restore and arm the find-
                                        // field widening. A later re-open
                                        // (keystroke re-asserting pick mode)
                                        // keeps the original snapshot.
                                        pickSnapshotFilter = currentTaskListState?.filter
                                        pickExpandedToAll = false
                                    }
                                    pickTargetTaskId = taskId
                                },
                                onPickFindFieldFocused = {
                                    if (pickTargetTaskId != null && !pickExpandedToAll &&
                                        currentTaskListState?.filter !is PickAllFilter
                                    ) {
                                        // Widen the pane to every active task at
                                        // every depth: the pick has to be able
                                        // to target subtasks, which the My Tasks
                                        // scope (PARENT = 0) never shows.
                                        chromeScope.launch {
                                            if (currentTaskListState?.filter !is PickAllFilter) {
                                                taskListViewModel?.setFilter(PickAllFilter.create())
                                                pickExpandedToAll = true
                                            }
                                        }
                                    }
                                },
                                onPickQueryChange = { query ->
                                    pickQuery = query
                                    // A cleared find field with no pick in flight leaves
                                    // pick mode: the list pane goes back to the selected
                                    // filter. (A pick still shows in the field, so it keeps
                                    // pick mode alive until it is committed or cleared.)
                                    if (query.isEmpty() && pickedExistingTask == null) {
                                        endPick()
                                    }
                                },
                                onClearPickedExisting = { pickedExistingTask = null },
                                onPickExistingCancel = { endPick() },
                                onMoveIntoCommitted = { listUuid, _, chain ->
                                    // The move is committed: the cancel-time
                                    // restore must not clobber the new state.
                                    pickExpandedToAll = false
                                    pickSnapshotFilter = null
                                    // Show the new state: the list pane becomes
                                    // the task's new list, reusing the drawer's
                                    // own filter instance so its highlight
                                    // follows.
                                    val targetFilter = drawerViewModel?.state?.value?.drawerItems
                                        ?.filterIsInstance<DrawerItem.Filter>()
                                        ?.firstOrNull { (it.filter as? CaldavFilter)?.uuid == listUuid }
                                        ?.filter
                                    if (targetFilter != null) {
                                        taskListViewModel?.setFilter(targetFilter)
                                    }
                                    // Unfold the picked task and its ancestors
                                    // so the moved task is visible and not left
                                    // behind a folded row.
                                    chain.forEach { taskListViewModel?.toggleSubtasks(it, false) }
                                },
                            )
                        } else {
                            LoadingPane()
                        }
                    }
                    entry<SettingsDestination> {
                        val purchaseState = koinInject<org.tasks.billing.PurchaseState>()
                        // Saveable for the same reason as the pricing screen's dialog: a rotation
                        // recreates the activity, and this sheet was vanishing mid-flow.
                        var showManageSheet by rememberSaveable { mutableStateOf(false) }
                        val openCardPortal = cardPortalLauncher(
                            portalUrl = { stripePurchases.portalUrl() },
                            openUrl = openUrl,
                        )
                        SettingsScreen(
                            onBack = { backStack.removeLastOrNull() },
                            onAddAccountClick = { backStack.push(AddAccountDestination) },
                            onLinkDesktopClick = {
                                if (purchaseState.hasPro) {
                                    backStack.push(LinkDesktopDestination)
                                } else {
                                    co.touchlab.kermit.Logger.withTag("App")
                                        .e { "Link desktop clicked without pro subscription" }
                                }
                            },
                            onUpgradeClick = { source ->
                                backStack.push(PricingDestination(source = source))
                            },
                            onCloudUpgradeClick = { source ->
                                backStack.push(PricingDestination(mode = PricingMode.CLOUD_ONLY, source = source))
                            },
                            onMigrateToCloud = {
                                backStack.push(
                                    PricingDestination(
                                        mode = PricingMode.CLOUD_ONLY,
                                        source = "local_account_migrate",
                                    )
                                )
                            },
                            onSignInClick = { source ->
                                cloudSignInSource = source
                            },
                            onSubscribedClick = { showManageSheet = true },
                            onOpenTrashList = { filter ->
                                taskListViewModel?.setFilter(filter)
                                backStack.removeLastOrNull()
                            },
                        )
                        if (showManageSheet) {
                            val provider = subscriptionInfo?.provider
                            val sponsorUrl = stringResource(Res.string.url_sponsor)
                            val googlePlayUrl = TasksUrls.GOOGLE_PLAY_SUBSCRIPTIONS
                            ModalBottomSheet(
                                onDismissRequest = { showManageSheet = false },
                                containerColor = MaterialTheme.colorScheme.surface,
                            ) {
                                ManageSubscriptionSheetContent(
                                    onUpgrade = {
                                        showManageSheet = false
                                        backStack.push(PricingDestination(mode = PricingMode.CLOUD_ONLY, source = "subscribed"))
                                    },
                                    onChangePlan = {
                                        showManageSheet = false
                                        backStack.push(
                                            PricingDestination(
                                                source = SOURCE_MANAGE_SUBSCRIPTION,
                                            )
                                        )
                                    },
                                    onOpenSponsorPage = {
                                        showManageSheet = false
                                        openUrl(sponsorUrl)
                                    },
                                    onCancel = {
                                        showManageSheet = false
                                        when (provider) {
                                            EntitlementProvider.STRIPE -> openCardPortal()
                                            EntitlementProvider.GITHUB_SPONSOR -> openUrl(sponsorUrl)
                                            EntitlementProvider.PLAY, null -> openUrl(googlePlayUrl)
                                        }
                                    },
                                    modifyAction = provider.modifySubscription(),
                                )
                            }
                        }
                    }
                    entry<LinkDesktopDestination> {
                        val qrScanner = koinInject<org.tasks.billing.QrScanner>()
                        val desktopLinkService = koinInject<org.tasks.billing.DesktopLinkService>()
                        LinkDesktopScreen(
                            onBack = { backStack.removeLastOrNull() },
                            onScan = { qrScanner.scan() },
                            onConfirm = { code -> desktopLinkService.confirmLink(code) },
                        )
                    }
                    entry<RestorePurchasesDestination> { destination ->
                        val desktopLinkClient = if (configuration.supportsPlayLinkRestore) {
                            koinInject<DesktopLinkClient>()
                        } else {
                            null
                        }
                        val gitHubSponsorClient = koinInject<GitHubSponsorClient>()
                        val successButtonText = when (destination.source) {
                            Platform.CALDAV.name -> stringResource(Res.string.add_platform_account, stringResource(Res.string.caldav))
                            Platform.ETEBASE.name -> stringResource(Res.string.add_platform_account, stringResource(Res.string.etesync))
                            Platform.GOOGLE_TASKS.name -> stringResource(Res.string.add_platform_account, stringResource(Res.string.gtasks_GPr_header))
                            else -> null
                        }
                        RestorePurchasesScreen(
                            onBack = { backStack.removeLastOrNull() },
                            sources = remember(configuration) { restoreSources(configuration) },
                            stripe = StripeRestoreCallbacks(
                                onRequestCode = { email ->
                                    stripePurchases.requestRestoreCode(email)
                                },
                                onVerifyCode = { email, code ->
                                    stripePurchases.verifyRestoreCode(email, code)
                                },
                                onRestored = { purchase, covered, terms ->
                                    stripePurchases.restore(
                                        purchase = purchase,
                                        covered = covered,
                                        terms = terms,
                                        requireCloud = destination.forCloud,
                                    )
                                },
                                onUpgrade = {
                                    if (backStack.getOrNull(backStack.lastIndex - 1) is PricingDestination) {
                                        backStack.removeLastOrNull()
                                    } else {
                                        backStack.push(
                                            PricingDestination(
                                                mode = PricingMode.CLOUD_ONLY,
                                                source = "restore_upgrade",
                                            )
                                        )
                                    }
                                },
                            ),
                            desktopLink = desktopLinkClient?.let { client ->
                                DesktopLinkCallbacks(
                                    onCreateLink = { client.createLink() },
                                    onPollStatus = { code -> client.pollStatus(code) },
                                    onLinkSuccess = { jwt, refreshToken, sku, formattedPrice ->
                                        client.onLinkSuccess(jwt, refreshToken, sku, formattedPrice)
                                    },
                                )
                            },
                            onGitHubSignIn = { gitHubSponsorClient.signIn(openUrl) },
                            analytics = reporting,
                            successButtonText = successButtonText,
                        )
                    }
                    entry<SubscriptionOnboardingDestination> {
                        val onboardingViewModel = koinViewModel<SubscriptionOnboardingViewModel>()
                        val step by onboardingViewModel.step.collectAsState()
                        var onboardingListAccountId by rememberSaveable { mutableStateOf<Long?>(null) }
                        val caldavDao = koinInject<org.tasks.data.dao.CaldavDao>()
                        val scope = rememberCoroutineScope()
                        val currentStep = step
                        if (currentStep != null) {
                            SubscriptionOnboardingScreen(
                                step = currentStep,
                                showConfetti = true,
                                providers = signInProviders,
                                onSignIn = { provider ->
                                    onboardingViewModel.onSignInClicked()
                                    cloudSignInProvider = provider
                                    cloudSignInSource = AnalyticsEvents.SOURCE_ONBOARDING
                                },
                                onCreateList = {
                                    scope.launch {
                                        onboardingListAccountId = caldavDao.tasksOrgAccount()?.id
                                    }
                                },
                                onBack = { onboardingViewModel.dismiss() },
                            )
                        }
                        NewListDialogHost(
                            accountId = onboardingListAccountId,
                            isDark = isDarkTheme(),
                            onDismiss = { created ->
                                onboardingListAccountId = null
                                drawerViewModel?.updateFilters()
                                if (created != null) {
                                    onboardingViewModel.onListCreated()
                                } else {
                                    onboardingViewModel.dismiss()
                                }
                            },
                            onSubscribe = {},
                            onAddAccount = {},
                        )
                    }
                    entry<PricingDestination> { destination ->
                        // Saveable: this is the payment flow, and the provider dialog was silently
                        // disappearing on rotation because the activity is recreated while the back
                        // stack and the entry's own saved state survive.
                        var showSignInDialog by rememberSaveable { mutableStateOf(false) }
                        val addAccountViewModel = koinViewModel<AddAccountViewModel>()
                        val hasTasksAccount by remember(chromeCaldavDao) {
                            chromeCaldavDao.watchAccounts().map { accounts -> accounts.any { it.isTasksOrg } }
                        }.collectAsState(initial = addAccountViewModel.hasTasksAccount)
                        val signInState by addAccountViewModel.signInState.collectAsState()
                        // Signing in and the account landing are published by two independent
                        // queries on the same invalidation, so the onboarding redirect above can
                        // replace the whole stack before these collectors run. This entry is still
                        // composed for that frame, and popping blind from here empties the stack -
                        // which NavDisplay treats as fatal.
                        val supporterFeatures = configuration.supporterFeatures
                        val mode = destination.mode
                            ?: PricingMode.forSource(destination.source, supporterFeatures)
                        val next = afterPaywall(destination.source)
                        LaunchedEffect(Unit) { tasksPreferences.paywallOpened(destination.source) }
                        val paywallAnalytics = rememberPaywallAnalytics(
                            analytics = reporting,
                            source = destination.source,
                            mode = mode,
                            provider = configuration.billingProvider,
                        )
                        fun popPricing(): Boolean {
                            paywallAnalytics.completed()
                            return if (backStack.lastOrNull() is PricingDestination) {
                                backStack.removeLastOrNull()
                                true
                            } else {
                                false
                            }
                        }
                        LaunchedEffect(Unit) {
                            addAccountViewModel.accountAdded.collect {
                                popPricing()
                            }
                        }
                        val satisfied = rememberPaywallSatisfied(
                            mode = mode,
                            subscription = subscriptionProvider.subscription,
                            unlocksFeature = unlocksFeature(destination.source, configuration),
                        )
                        val openRestore = {
                            backStack.push(
                                RestorePurchasesDestination(
                                    source = destination.source,
                                    forCloud = mode == PricingMode.CLOUD_ONLY,
                                )
                            )
                        }
                        LaunchedEffect(satisfied, backStack.lastOrNull()) {
                            if (!satisfied || !popPricing()) {
                                return@LaunchedEffect
                            }
                            when (next) {
                                is AfterPaywall.Open -> backStack.push(next.destination)
                                is AfterPaywall.SignIn -> platformSignIn = next.platform.name
                                AfterPaywall.None -> {}
                            }
                        }
                        val suggestedPrice = subscriptionInfo
                            ?.let { SubscriptionSkus.supporterPrice(it.sku) }
                        val store = when (configuration.billingProvider) {
                            BillingProvider.STRIPE -> cardCheckout(
                                viewModel = koinViewModel(),
                                suggestedPrice = suggestedPrice,
                                openUrl = openUrl,
                                onRestorePurchases = openRestore,
                                onPlanChanged = { popPricing() },
                                portalUrl = { stripePurchases.portalUrl() },
                                browserCoversApp = configuration.isAndroid,
                            )
                            BillingProvider.GOOGLE_PLAY ->
                                checkNotNull(storeBillingProvider).storeBilling(suggestedPrice) { popPricing() }
                        }
                        PricingScreen(
                            mode = mode,
                            onBack = { backStack.removeLastOrNull() },
                            onSignIn = { showSignInDialog = true },
                            onRestorePurchases = openRestore,
                            supporterFeatures = supporterFeatures,
                            subscribedSku = subscriptionInfo?.sku,
                            showSignIn = !hasTasksAccount,
                            store = store,
                            analytics = paywallAnalytics,
                        )
                        if (showSignInDialog) {
                            BasicAlertDialog(onDismissRequest = { showSignInDialog = false }) {
                                SignInProviderDialog(
                                    providers = signInProviders,
                                    onSelected = { provider ->
                                        showSignInDialog = false
                                        val oauthProvider = when (provider) {
                                            SignInProvider.GOOGLE -> OAuthProvider.GOOGLE
                                            SignInProvider.GITHUB -> OAuthProvider.GITHUB
                                            SignInProvider.APPLE -> OAuthProvider.APPLE
                                        }
                                        reporting.logEvent(
                                            AnalyticsEvents.SIGN_IN_PROVIDER_SELECTED,
                                            AnalyticsEvents.PARAM_PROVIDER to oauthProvider.name,
                                        )
                                        addAccountViewModel.signIn(
                                            platform = Platform.TASKS_ORG,
                                            provider = oauthProvider,
                                        )
                                    },
                                    onHelp = {
                                        showSignInDialog = false
                                        openUrl("https://tasks.org/docs/sync")
                                    },
                                    onCancel = { showSignInDialog = false },
                                )
                            }
                        }
                        SignInErrorDialog(
                            signInState = signInState,
                            onDismiss = { addAccountViewModel.dismissError() },
                            onRetry = { addAccountViewModel.retry() },
                            reporting = reporting,
                            source = AnalyticsEvents.SOURCE_ADD_ACCOUNT,
                            onPaymentRequired = null,
                        )
                    }
                },
            )
            }
            }

            // These two are siblings of NavDisplay rather than children of the task list entry, so
            // they survive navigation and would otherwise stay on top of whatever they navigated
            // to. NewListDialogHost dismisses itself before calling out; this one is inline.
            NewListDialogHost(
                accountId = newListAccountId,
                isDark = isDarkChrome,
                onDismiss = { created ->
                    val shouldCreateTask = createTaskAfterList
                    newListAccountId = null
                    createTaskAfterList = false
                    drawerViewModel?.updateFilters()
                    created?.let { newFilter ->
                        taskListViewModel?.setFilter(newFilter)
                        if (shouldCreateTask) {
                            navigateToNewTask(newFilter)
                        }
                    }
                },
                onSubscribe = { source ->
                    backStack.push(PricingDestination(source = source))
                },
                onAddAccount = { backStack.push(AddAccountDestination) },
            )

            cloudSignInSource?.let { source ->
                val addAccountViewModel = koinViewModel<AddAccountViewModel>()
                val signInState by addAccountViewModel.signInState.collectAsState()
                LaunchedEffect(source) {
                    reporting.logEvent(
                        AnalyticsEvents.PRICING_SIGN_IN_CLICK,
                        AnalyticsEvents.PARAM_SOURCE to source,
                    )
                }
                LaunchedEffect(Unit) {
                    addAccountViewModel.accountAdded.collect { cloudSignInSource = null }
                }
                val signInWith: (SignInProvider) -> Unit = { provider ->
                    val oauthProvider = when (provider) {
                        SignInProvider.GOOGLE -> OAuthProvider.GOOGLE
                        SignInProvider.GITHUB -> OAuthProvider.GITHUB
                        SignInProvider.APPLE -> OAuthProvider.APPLE
                    }
                    reporting.logEvent(
                        AnalyticsEvents.SIGN_IN_PROVIDER_SELECTED,
                        AnalyticsEvents.PARAM_PROVIDER to oauthProvider.name,
                    )
                    addAccountViewModel.signIn(
                        platform = Platform.TASKS_ORG,
                        provider = oauthProvider,
                    )
                }
                LaunchedEffect(cloudSignInProvider) {
                    val provider = cloudSignInProvider ?: return@LaunchedEffect
                    cloudSignInProvider = null
                    signInWith(provider)
                }
                if (source != AnalyticsEvents.SOURCE_ONBOARDING) {
                    BasicAlertDialog(onDismissRequest = { cloudSignInSource = null }) {
                        SignInProviderDialog(
                            providers = signInProviders,
                            onSelected = signInWith,
                            onHelp = { openUrl("https://tasks.org/docs/sync") },
                            onCancel = { cloudSignInSource = null },
                        )
                    }
                }
                SignInErrorDialog(
                    signInState = signInState,
                    onDismiss = { addAccountViewModel.dismissError() },
                    onRetry = { addAccountViewModel.retry() },
                    reporting = reporting,
                    source = AnalyticsEvents.SOURCE_ADD_ACCOUNT,
                    onPaymentRequired = {
                        cloudSignInSource = null
                        backStack.push(
                            PricingDestination(mode = PricingMode.CLOUD_ONLY, source = "sign_in_402")
                        )
                    },
                )
            }

            if (showNewTag) {
                // Saveable, because TagSettingsDialog keys its view model on this uuid. A plain
                // remember handed the dialog a fresh key on every rotation, so the typed name and
                // colour were replaced by a brand-new view model's empty state.
                val newTagUuid = rememberSaveable { UUIDHelper.newUUID() }
                val newTag = remember(newTagUuid) { TagData(remoteId = newTagUuid) }
                TagSettingsDialog(
                    tagData = newTag,
                    isDark = isDarkChrome,
                    onDismiss = { created ->
                        showNewTag = false
                        drawerViewModel?.updateFilters()
                        created?.let { tag ->
                            taskListViewModel?.setFilter(TagFilter(tag))
                        }
                    },
                    onSubscribe = { source ->
                        showNewTag = false
                        backStack.push(PricingDestination(source = source))
                    },
                )
            }

            if (showNewFilterTemplate) {
                NewFilterTemplateDialog(
                    onSelected = { index ->
                        showNewFilterTemplate = false
                        filterEditorTemplate = index
                        filterEditorKey = UUIDHelper.newUUID()
                    },
                    onDismiss = { showNewFilterTemplate = false },
                )
            }

            // Full-screen editor. A fresh key per open (like the new-tag dialog's uuid) so a
            // cancelled edit doesn't hand the next open a view model full of stale state.
            filterEditorKey?.let { key ->
                val template = filterEditorTemplate
                if (template != null) {
                    val filterSettingsViewModel = koinViewModel<FilterSettingsViewModel>(
                        key = key,
                        parameters = {
                            org.koin.core.parameter.parametersOf(isDarkChrome, null, template)
                        },
                    )
                    // Hosted in a BasicAlertDialog, exactly like TagSettingsDialog: the dialog
                    // applies the common M3 width convention (min/max width, centered) so the
                    // editor pane tracks window width within those bounds instead of filling it.
                    BasicAlertDialog(
                        onDismissRequest = {
                            filterEditorTemplate = null
                            filterEditorKey = null
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        FilterSettingsScreen(
                            viewModel = filterSettingsViewModel,
                            onSave = { saved ->
                                filterEditorTemplate = null
                                filterEditorKey = null
                                drawerViewModel?.updateFilters()
                                taskListViewModel?.setFilter(CustomFilter(saved))
                            },
                            onDelete = {
                                filterEditorTemplate = null
                                filterEditorKey = null
                                drawerViewModel?.updateFilters()
                            },
                            onNavigateBack = {
                                filterEditorTemplate = null
                                filterEditorKey = null
                            },
                            onSubscribe = { source ->
                                filterEditorTemplate = null
                                filterEditorKey = null
                                backStack.push(PricingDestination(source = source))
                            },
                        )
                    }
                }
            }

            // A save started by a destroyed editor has no screen of its own left to report on, so
            // every save failure is reported here. The count is sticky rather than an event: on
            // Android the whole composition can be gone at the moment a teardown save fails, and
            // this collector with it, so a failure has to wait until something is back on screen.
            // showSnackbar suspends until the toast is gone, which keeps a second failure queued
            // behind the first rather than replacing it.
            val saveErrorMessage = stringResource(Res.string.failed_to_save_task)
            val saveErrorSnackbar = remember { SnackbarHostState() }
            // Keyed on Unit and driven off the flow, never off a Boolean derived from it. A
            // LaunchedEffect whose coroutine returns is not restarted until its key changes, and
            // the count dropping to 0 and back to 1 before the composition observes the 0 leaves
            // "count > 0" true throughout - so keying on that let the effect finish for good and
            // took save reporting down with it for the rest of the process.
            LaunchedEffect(Unit) {
                while (true) {
                    pendingSaves.saveFailures.first { it > 0 }
                    saveErrorSnackbar.showSnackbar(saveErrorMessage)
                    pendingSaves.acknowledgeSaveFailure()
                }
            }
            // A blocked completion (dependent project with open subtasks, or a
            // sequential queue with an earlier incomplete sibling) is a no-op
            // write; the refusal must still be visible (spec: refusal surfaces
            // a short explanation naming the blocker).
            // A refusal is a no-op write; it must still say what it waits on.
            // The two kinds have different fixes (open subtasks vs an earlier
            // sibling in a sequential queue), and a generic toast sent users
            // hunting for open subtasks a level below the real blocker
            // (SPEC-sequential-projects.md v10). Same sticky-host pattern as
            // save failures above.
            val blockedSubtasks = stringResource(Res.string.blocked_by_subtasks)
            val blockedSequence = stringResource(Res.string.blocked_by_sequence)
            val waitingOn = stringResource(Res.string.blocked_waiting_on)
            LaunchedEffect(Unit) {
                while (true) {
                    val refusal = completionRefusals.pending.first { it != null }
                    val base = when (refusal!!.kind) {
                        org.tasks.service.CompletionRefusals.Kind.SUBTASKS -> blockedSubtasks
                        org.tasks.service.CompletionRefusals.Kind.SEQUENCE -> blockedSequence
                    }
                    val names = refusal.blockerTitles.take(3).joinToString(", ")
                    saveErrorSnackbar.showSnackbar(
                        if (names.isBlank()) base else "$base $waitingOn $names"
                    )
                    completionRefusals.acknowledge()
                }
            }
            // Bottom-aligned, like every other snackbar in the app. Toaster centres its own host in
            // whatever it is given, which as a sibling of NavDisplay is the whole window - so a
            // failed save put a snackbar across the middle of the task list or the editor and, being
            // a Surface, ate every click behind it until it went away.
            Box(modifier = Modifier.fillMaxSize().platformNavigationBarsPadding()) {
                SnackbarHost(
                    hostState = saveErrorSnackbar,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                )
            }
        }
    }
    } // CompositionLocalProvider
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TaskListChrome(
    /** Null during onboarding, where there is no drawer to show. */
    drawerViewModel: DrawerViewModel?,
    drawerState: org.tasks.viewmodel.DrawerViewModel.State,
    sidebarExpanded: Boolean,
    onSetSidebarExpanded: (Boolean) -> Unit,
    /** Already interpolated between the rail and the expanded width by the caller. */
    sidebarWidth: Dp,
    sidebarListState: LazyListState,
    modalDrawerListState: LazyListState,
    onSidebarWidthDelta: (Dp) -> Unit,
    onSidebarResizeFinished: () -> Unit,
    materialDrawerState: DrawerState,
    hasDetailOpen: Boolean,
    twoPaneLayout: Boolean,
    wideLayout: Boolean,
    showSidebar: Boolean,
    /** False where the window is too narrow to hold an expanded sidebar beside the panes. */
    canExpandSidebar: Boolean,
    visible: Boolean,
    onDrawerItemClick: (DrawerItem) -> Unit,
    // Split-screen: Ctrl/Cmd-click contract for filter rows, forwarded to both drawer surfaces
    // (SPEC-split-screen-lists.md). Null keeps ctrl-click behaving as a plain click.
    onFilterCtrlClick: ((DrawerItem.Filter) -> Unit)? = null,
    onAddClick: (DrawerItem.Header) -> Unit,
    onCloudSignIn: () -> Unit,
    onSidebarSearchCollapse: () -> Unit = {},
    searchActive: Boolean,
    onSearchActiveChange: (Boolean) -> Unit,
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()

    // Live drawer appearance from the "Navigation drawer" settings pane's
    // font-size / row-spacing sliders (same DataStore-flow pattern as the task
    // list's appearance sliders), so both drawer surfaces restyle live.
    val drawerTasksPreferences = koinInject<TasksPreferences>()
    val drawerFontSize by drawerTasksPreferences
        .flow(TasksPreferences.drawerFontSize, DrawerRowStyle.DEFAULT_FONT_SIZE_SP)
        .distinctUntilChanged()
        .collectAsState(initial = DrawerRowStyle.DEFAULT_FONT_SIZE_SP)
    val drawerRowSpacing by drawerTasksPreferences
        .flow(TasksPreferences.drawerRowSpacing, DrawerRowStyle.DEFAULT_ROW_SPACING_DP)
        .distinctUntilChanged()
        .collectAsState(initial = DrawerRowStyle.DEFAULT_ROW_SPACING_DP)
    val drawerRowStyle = remember(drawerFontSize, drawerRowSpacing) {
        DrawerRowStyle(fontSizeSp = drawerFontSize, rowSpacingDp = drawerRowSpacing)
    }

    // Shrink the modal sheet to its widest visible row (icon + title + count/buttons),
    // capped at material3's historic slot (79% of the window, max 360dp) so long titles
    // never make the drawer fill the window. material3 1.5.0-alpha22 removed the
    // drawerWidth parameter: the sheet sizes to the caller's modifier, internally
    // clamped by sizeIn(MinimumDrawerWidth, NavigationDrawerTokens.ContainerWidth).
    val drawerContentWidth = rememberDrawerContentWidth(
        items = if (drawerState.menuQuery.isNotBlank()) drawerState.searchItems else drawerState.drawerItems,
        style = drawerRowStyle,
    )
    val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val drawerSheetWidth = drawerContentWidth.coerceAtMost(
        (windowWidthDp * 0.79f).coerceAtMost(360.dp),
    )

    // content() holds the whole NavDisplay, and the branches below move it between three call
    // sites. Without movableContentOf, every branch flip - navigating to settings, or dragging a
    // window across the narrow/wide boundary - would dispose and rebuild the navigation subtree,
    // clearing every nav entry's ViewModelStore and saved state along with it.
    val currentContent by rememberUpdatedState(content)
    val movableContent = remember { movableContentOf { currentContent() } }

    // Used wherever the permanent sidebar can't carry list names: narrow windows, and wide windows
    // where the panes leave room for the rail but never for an expanded sidebar.
    val modalDrawerSheet: @Composable () -> Unit = {
        ModalDrawerSheet(
            windowInsets = WindowInsets(0),
            modifier = Modifier.width(drawerSheetWidth),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = platformSidebarInsets()
                            .calculateStartPadding(LocalLayoutDirection.current),
                    ),
            ) {
                TaskListDrawer(
                    drawerOpen = materialDrawerState.isOpen,
                    drawerState = drawerState,
                    rowStyle = drawerRowStyle,
                    onQueryChange = { drawerViewModel?.setMenuQuery(it) },
                    onClick = onDrawerItemClick,
                    // Split entry works from either drawer surface (modal sheet or sidebar).
                    onFilterCtrlClick = onFilterCtrlClick,
                    onAddClick = onAddClick,
                    onErrorClick = { /* TODO: show sync error */ },
                    onSignIn = onCloudSignIn,
                    searchActive = searchActive,
                    onSearchActiveChange = onSearchActiveChange,
                    // Hoisted for the same reason as the sidebar's: this sheet is disposed every
                    // time the drawer closes, and it is not inside a nav entry whose saveable
                    // state the decorator would preserve.
                    listState = modalDrawerListState,
                    searchButtonInset = SearchButtonInset,
                )
                val drawerScrimColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.8f)
                StatusBarScrim(
                    color = drawerScrimColor,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
                NavigationBarScrim(
                    color = drawerScrimColor,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    // A drawer left open by a layout that no longer shows one would come back the next time one was
    // shown. That is not only the window crossing the sidebar boundary: the sheet's own sign-in row
    // pushes a screen without closing the drawer, which hides the chrome entirely, and backing out
    // of that used to land on the task list under a fully open drawer and scrim nobody asked for.
    val showsModalDrawer = visible && !(wideLayout && canExpandSidebar)
    LaunchedEffect(showsModalDrawer) {
        if (!showsModalDrawer && materialDrawerState.isOpen) {
            materialDrawerState.closeReducing(reduceAnimations)
        }
    }

    val singlePaneDetail = hasDetailOpen && !twoPaneLayout

    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val isRtl = layoutDirection == LayoutDirection.Rtl
    // Start edge, matching the padding it is applied as and the width arithmetic in App().
    val cutoutPadding = platformSidebarInsets().calculateStartPadding(layoutDirection)
    val panes: @Composable () -> Unit = {
        Row(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = showSidebar,
                // Fade, never width: expand/shrinkHorizontally walk the width through every
                // intermediate value, re-laying out the drawer contents per frame.
                enter = if (reduceAnimations) EnterTransition.None else fadeIn(tween(120)),
                exit = if (reduceAnimations) ExitTransition.None else fadeOut(tween(120)),
            ) {
                Box(
                    modifier = Modifier
                        .width(sidebarWidth + cutoutPadding)
                        .padding(start = cutoutPadding),
                ) {
                    TaskListDrawer(
                        drawerOpen = true,
                        drawerState = drawerState,
                        rowStyle = drawerRowStyle,
                        onQueryChange = { drawerViewModel?.setMenuQuery(it) },
                        onClick = onDrawerItemClick,
                        onFilterCtrlClick = onFilterCtrlClick,
                        onAddClick = onAddClick,
                        onErrorClick = { /* TODO: show sync error */ },
                        onSignIn = onCloudSignIn,
                        expanded = sidebarExpanded,
                        onExpandDrawer = {
                            // Expanding is impossible in this window, so the rail's own
                            // affordances fall back to the modal drawer too.
                            if (canExpandSidebar) {
                                onSetSidebarExpanded(true)
                            } else {
                                scope.launch { materialDrawerState.openReducing(reduceAnimations) }
                            }
                        },
                        onSearchCollapse = onSidebarSearchCollapse,
                        listState = sidebarListState,
                        searchButtonInset = SearchButtonInset,
                        searchActive = searchActive,
                        onSearchActiveChange = onSearchActiveChange,
                    )
                    val sidebarScrimColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                    StatusBarScrim(
                        color = sidebarScrimColor,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                    NavigationBarScrim(
                        color = sidebarScrimColor,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
            if (showSidebar && sidebarExpanded) {
                // A window resize can tear the handle out of the composition mid-gesture, and a
                // detached draggable never reports onDragStopped - so commit on the way out too,
                // otherwise the drag is silently discarded.
                val currentResizeFinished by rememberUpdatedState(onSidebarResizeFinished)
                DisposableEffect(Unit) {
                    onDispose { currentResizeFinished() }
                }
                HorizontalResizeHandle(
                    onDelta = { delta ->
                        onSidebarWidthDelta(
                            with(density) { (if (isRtl) -delta else delta).toDp() }
                        )
                    },
                    onDragStopped = onSidebarResizeFinished,
                    modifier = Modifier.align(Alignment.CenterVertically),
                    // Drawer items are inset, task rows are full bleed
                    startInset = DrawerItemInset,
                    endInset = 0.dp,
                )
            }
            Box(modifier = Modifier.weight(1f)) { movableContent() }
        }
    }
    // Movable for the same reason as content(): the branches below call this from two places - bare,
    // and inside the modal drawer - and a plain lambda invoked from two call sites is two separate
    // groups, so every flip would forget everything the sidebar remembers. That includes
    // TaskListDrawer's own search field, and the flip is not only a window resize: canExpandSidebar
    // turns over when a task opens, because the panes then ask for more room. In the band where that
    // happens - roughly 840dp to 888dp, which includes the default desktop window - typing a search
    // in the sidebar and then tapping a task silently discarded it.
    val currentPanes by rememberUpdatedState(panes)
    val movablePanes = remember { movableContentOf { currentPanes() } }

    // Back handlers for the chrome, registered after the navigation subtree above rather than
    // before it. NavDisplay registers its own enabled handler on the way in to composing the scene,
    // and back resolves to the most recently registered handler - so anything armed above content()
    // loses to it and pops the back stack instead. That is how back closed the task being edited
    // while the drawer sat fully open on top of it.
    val chromeBackHandlers: @Composable () -> Unit = {
        // Only armed where a sidebar is actually on screen to collapse, and never while a task is
        // open: TaskEditScreen keeps its own back handler armed for as long as it is composed, so
        // back/escape closes the editor before it collapses the sidebar.
        PlatformBackHandler(
            enabled = visible && wideLayout && showSidebar && sidebarExpanded && !hasDetailOpen,
        ) {
            onSetSidebarExpanded(false)
        }
        // Last, so the drawer wins over everything underneath it while it is open.
        PlatformBackHandler(enabled = materialDrawerState.isOpen) {
            scope.launch { materialDrawerState.closeReducing(reduceAnimations) }
        }
    }

    // (Escape-cancel drag channel retired 2026-11-29; run{} keeps the old provider's
    // block structure so the branch diff stays reviewable.)
    run {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                !visible -> movableContent()
                showsModalDrawer -> ModalNavigationDrawer(
                    drawerState = materialDrawerState,
                    drawerContent = modalDrawerSheet,
                    gesturesEnabled = materialDrawerState.isOpen || !singlePaneDetail,
                ) {
                    // Narrow windows have no permanent sidebar at all; wide ones keep theirs as a rail
                    // beside the drawer.
                    if (wideLayout) movablePanes() else movableContent()
                    chromeBackHandlers()
                }
                else -> {
                    movablePanes()
                    chromeBackHandlers()
                }
            }
        }
    }
}

/**
 * Owns the view models that only mean anything while there is an account.
 *
 * They are resolved at the top of [App] rather than inside a nav entry - hoisted so that opening a
 * task doesn't rebuild the drawer and re-run its queries - which also means nothing pops them off a
 * back stack the way the entry decorator used to. Signing out only replaces the stack, so without
 * this they outlived the account: the drawer went on polling filterProvider for an account that had
 * gone, and signing back in reused a task list still pointing at the previous account's list.
 */
@Composable
private fun rememberAccountViewModelStoreOwner(hasAccount: Boolean): ViewModelStoreOwner {
    // Held in a view model rather than in a remember, so that the store survives an Android
    // configuration change the way the nav entry's own store used to. A plain remember is disposed
    // with the composition, so rotating dropped the task list's filter back to My Tasks.
    val owner = viewModel { AccountViewModelStoreOwner() }
    // Cleared from an effect rather than during composition, which is a frame later than the callers
    // stop resolving against it - and they have already resolved to null by then, so nothing is
    // holding an instance this clears.
    LaunchedEffect(hasAccount) {
        if (!hasAccount) {
            owner.viewModelStore.clear()
        }
    }
    return owner
}

private class AccountViewModelStoreOwner : ViewModel(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    override fun onCleared() {
        viewModelStore.clear()
    }
}

/**
 * NavDisplay scene transition that swaps scenes with no animation - the list/detail pane slide
 * and its single-pane equivalent. Used when the "Reduce animations" setting is on; without it the
 * scene transition spec comes from the navigation3 library defaults, which animate on every
 * scene change.
 */
private fun instantSceneTransition(): ContentTransform =
    ContentTransform(EnterTransition.None, ExitTransition.None)

/**
 * NavEntry metadata that silences the pane animations owned by the navigation3 list/detail scene
 * strategy. [instantSceneTransition] only covers NavDisplay's own scene transitions; the scene
 * strategy renders its panes through an adaptive scaffold whose AnimatedPane reads enter/exit
 * transitions and a bounds spec from the entry's metadata, falling back to the library's default
 * PaneMotion slide when absent (that is the content slide still visible on open/close with the
 * setting on). The keys are the scaffold's metadata keys, hardcoded because they are not exposed
 * publicly; verified against navigation3-ui 1.1.7 / material3-adaptive 1.3.0 bytecode.
 */
private fun paneMotionMetadata(reduce: Boolean): Map<String, Any> =
    if (!reduce) {
        emptyMap()
    } else {
        mapOf(
            "androidx.compose.material3.adaptive.layout.PaneMotion.enterTransition" to EnterTransition.None,
            "androidx.compose.material3.adaptive.layout.PaneMotion.exitTransition" to ExitTransition.None,
            "androidx.compose.material3.adaptive.layout.PaneMotion.boundsAnimationSpec" to snap<IntRect>(),
        )
    }

/**
 * Modal-drawer open/close that honours the "Reduce animations" setting. Material3's open()/close()
 * always springs the slide and takes no animation spec on this version, so with the setting on we
 * snap straight to the resting value instead - isOpen/isClosed flip synchronously and the drawer
 * renders at its final offset on the next frame.
 */
private suspend fun DrawerState.openReducing(reduce: Boolean) {
    if (reduce) snapTo(DrawerValue.Open) else animateTo(DrawerValue.Open, tween(80))
}

private suspend fun DrawerState.closeReducing(reduce: Boolean) {
    if (reduce) snapTo(DrawerValue.Closed) else animateTo(DrawerValue.Closed, tween(80))
}

/** Placeholder for a pane whose view models are momentarily gone, so it never renders nothing. */
@Composable
private fun LoadingPane() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TaskListScreen(
    viewModel: TaskListViewModel,
    drawerViewModel: DrawerViewModel,
    listState: LazyListState,
    onSettingsClick: () -> Unit,
    onSubscribe: (String) -> Unit,
    onAddAccount: () -> Unit,
    onTaskClick: (TaskEditDestination) -> Unit,
    onCreateTask: () -> Unit,
    onMenuClick: () -> Unit,
    searchActive: Boolean,
    onSearchActiveChange: (Boolean) -> Unit,
    // Split-screen role of this pane. Secondary: slim header with a remove button, no search
    // bar, trimmed floating toolbar (SPEC-split-screen-lists.md P1).
    paneRole: TaskPaneRole = TaskPaneRole.Primary,
    // Move-into pick mode (see [pickTargetTaskId] in App): the edit pane's
    // "Find existing task..." field is the search input ([pickQuery] live-
    // filters these rows), this pane hides its own search bar, row taps pick
    // instead of open, and the picked row is highlighted.
    pickMode: Boolean = false,
    pickParentFor: Long? = null,
    pickedTaskId: Long? = null,
    onPickTask: (TaskContainer) -> Unit = {},
    pickQuery: String = "",
    onPickModeBack: () -> Unit = {},
    // Split cross-pane drag (SPEC-split-screen-lists.md P2): passed straight to TaskList.
    // Null coordinator = today's behavior verbatim.
    splitDragCoordinator: org.tasks.compose.split.SplitDragCoordinator? = null,
    splitPaneIndex: Int = 0,
    splitAcceptsDrops: Boolean = false,
    onSplitDropHere: (taskId: Long, parentTaskId: Long) -> Unit = { _, _ -> },
) {
    val state by viewModel.state.collectAsState()
    val chipDataProvider = koinInject<ChipDataProvider>()
    val reporting = koinInject<Reporting>()
    val perListSort by viewModel.perListSortEnabled.collectAsState()
    // Per-list sorting (SPEC-settings-panes.md §3.4): the sort sheet edits the
    // current filter's own override store when the per-list gate is on. The
    // key includes both the filter and the gate so the VM (and therefore the
    // store it writes) is re-created when either changes.
    val sortViewModel = koinViewModel<SortSettingsViewModel>(
        key = "${state.filter.key()}_perList${perListSort}",
        parameters = { org.koin.core.parameter.parametersOf(state.filter.key(), perListSort) },
    )
    val sortState by sortViewModel.state.collectAsState()
    var showSortSheet by remember { mutableStateOf(false) }
    // The sheet's VM is per-filter but several switches (show unstarted,
    // show completed) edit GLOBAL preferences; another pane's toggle changes
    // the live query without touching this VM's snapshot. Re-sync on open so
    // the switches can't display a stale value against a freshly-honoured list.
    LaunchedEffect(showSortSheet) {
        if (showSortSheet) sortViewModel.syncFromPreferences()
    }
    var editListCalendarId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editTagUuid by rememberSaveable { mutableStateOf<String?>(null) }
    var editFilterId by rememberSaveable { mutableStateOf<Long?>(null) }
    val caldavDao = koinInject<CaldavDao>()
    val tagDataDao = koinInject<TagDataDao>()
    val filterDao = koinInject<FilterDao>()
    val scope = rememberCoroutineScope()
    val isDark = isDarkTheme()

    val filterTint = state.filter.tint
    val themeColor = rememberThemeColor(filterTint)

    val editableCaldavFilter = state.filter as? CaldavFilter
    val editableTagFilter = state.filter as? TagFilter
    val editableCustomFilter = state.filter as? CustomFilter

    TaskListPane(
        state = state,
        listState = listState,
        chipDataProvider = chipDataProvider,
        reporting = reporting,
        viewModel = viewModel,
        themeColor = themeColor,
        onShowSortSheet = { showSortSheet = true },
        onTaskClick = onTaskClick,
        showMenuButton = true,
        onMenuClick = onMenuClick,
        onSettingsClick = onSettingsClick,
        showListSettings = editableCaldavFilter != null,
        onListSettingsClick = { editableCaldavFilter?.let { editListCalendarId = it.calendar.id } },
        showTagSettings = editableTagFilter != null,
        onTagSettingsClick = { editableTagFilter?.let { editTagUuid = it.uuid } },
        showFilterSettings = editableCustomFilter != null,
        onFilterSettingsClick = { editableCustomFilter?.let { editFilterId = it.id } },
        onCreateTask = onCreateTask,
        searchActive = searchActive,
        onSearchActiveChange = onSearchActiveChange,
        paneRole = paneRole,
        pickMode = pickMode,
        pickParentFor = pickParentFor,
        pickedTaskId = pickedTaskId,
        onPickTask = onPickTask,
        pickQuery = pickQuery,
        onPickModeBack = onPickModeBack,
        splitDragCoordinator = splitDragCoordinator,
        splitPaneIndex = splitPaneIndex,
        splitAcceptsDrops = splitAcceptsDrops,
        onSplitDropHere = onSplitDropHere,
        modifier = Modifier.fillMaxSize(),
    )

    SortSheetHost(
        showSortSheet = showSortSheet,
        onDismiss = { showSortSheet = false },
        sortState = sortState,
        sortViewModel = sortViewModel,
        completedAndHiddenEnabled = state.filter.supportsHiddenTasks(),
        filter = state.filter,
    )

    editListCalendarId?.let { calendarId ->
        val filter by produceState<CaldavFilter?>(null) {
            val calendar = caldavDao.getCalendarById(calendarId)
                ?: run { editListCalendarId = null; return@produceState }
            val account = caldavDao.getAccountByUuid(calendar.account!!)
                ?: run { editListCalendarId = null; return@produceState }
            value = CaldavFilter(calendar = calendar, account = account)
        }
        filter?.let { f ->
            ListSettingsDialog(
                account = f.account,
                calendar = f.calendar,
                isDark = isDark,
                onDismiss = { updated ->
                    editListCalendarId = null
                    drawerViewModel.updateFilters()
                    viewModel.setFilter(
                        CaldavFilter(calendar = updated ?: f.calendar, account = f.account)
                    )
                },
                onDeleted = {
                    editListCalendarId = null
                    drawerViewModel.updateFilters()
                    scope.launch { viewModel.setFilter(MyTasksFilter.create()) }
                },
                onSubscribe = onSubscribe,
                onAddAccount = onAddAccount,
            )
        }
    }

    editTagUuid?.let { uuid ->
        val tagData by produceState<TagData?>(null, uuid) {
            value = tagDataDao.getByUuid(uuid)
                ?: run { editTagUuid = null; return@produceState }
        }
        tagData?.let { tag ->
            TagSettingsDialog(
                tagData = tag,
                isDark = isDark,
                onDismiss = { updated ->
                    editTagUuid = null
                    drawerViewModel.updateFilters()
                    viewModel.setFilter(TagFilter(updated ?: tag))
                },
                onDeleted = {
                    editTagUuid = null
                    drawerViewModel.updateFilters()
                    scope.launch { viewModel.setFilter(MyTasksFilter.create()) }
                },
                onSubscribe = onSubscribe,
            )
        }
    }

    editFilterId?.let { id ->
        val filter by produceState<org.tasks.data.entity.Filter?>(null, id) {
            value = filterDao.getById(id)
                ?: run { editFilterId = null; return@produceState }
        }
        filter?.let { f ->
            FilterSettingsDialog(
                filter = f,
                isDark = isDark,
                onDismiss = {
                    editFilterId = null
                    drawerViewModel.updateFilters()
                },
                onSaved = { saved ->
                    editFilterId = null
                    drawerViewModel.updateFilters()
                    if (saved.id == f.id) {
                        viewModel.setFilter(CustomFilter(saved))
                    }
                },
                onDeleted = {
                    editFilterId = null
                    drawerViewModel.updateFilters()
                    scope.launch { viewModel.setFilter(MyTasksFilter.create()) }
                },
                onSubscribe = onSubscribe,
            )
        }
    }
}

@Composable
private fun TaskEditEntry(
    destination: TaskEditDestination,
    filterPickerViewModel: FilterPickerViewModel,
    backHandlerEnabled: Boolean,
    onAddAccount: () -> Unit,
    onSubscribe: (String) -> Unit,
    onListsChanged: () -> Unit,
    filterTint: Int = 0,
    onOpenSubtask: (taskId: Long, remoteId: String, isDraft: Boolean) -> Unit,
    onClose: () -> Unit,
    // Move-into pick state round-trip (owned in App, see the pick state there).
    pickedExistingTask: PickedTask? = null,
    onPickExistingOpen: (taskId: Long) -> Unit = {},
    onPickFindFieldFocused: () -> Unit = {},
    onPickQueryChange: (String) -> Unit = {},
    onClearPickedExisting: () -> Unit = {},
    onPickExistingCancel: () -> Unit = {},
    // The move into an existing task has committed. [chain] is the picked
    // task's own id plus its ancestors up to the root, in that order: the
    // App scope switches the list to the target's list and expands the
    // chain so the just-moved task is visible, not hidden behind folded
    // rows. (Configurable later - see the feature's "show the new state"
    // default.)
    onMoveIntoCommitted: (listUuid: String, targetId: Long, chain: List<Long>) -> Unit = { _, _, _ -> },
) {
    val taskEditViewModel = koinViewModel<TaskEditViewModel> {
        org.koin.core.parameter.parametersOf(destination)
    }
    val isDark = isDarkTheme()
    var newListAccountId by rememberSaveable { mutableStateOf<Long?>(null) }

    TaskEditScreen(
        viewModel = taskEditViewModel,
        filterPickerViewModel = filterPickerViewModel,
        onCreateList = { accountId -> newListAccountId = accountId },
        onSignIn = onAddAccount,
        backHandlerEnabled = backHandlerEnabled,
        filterTint = filterTint,
        onOpenSubtask = onOpenSubtask,
        onClose = onClose,
        pickedExistingTask = pickedExistingTask,
        onPickExistingOpen = onPickExistingOpen,
        onPickFindFieldFocused = onPickFindFieldFocused,
        onPickQueryChange = onPickQueryChange,
        onClearPickedExisting = onClearPickedExisting,
        onPickExistingCancel = onPickExistingCancel,
        onMoveIntoCommitted = onMoveIntoCommitted,
    )

    NewListDialogHost(
        accountId = newListAccountId,
        isDark = isDark,
        onDismiss = { created ->
            newListAccountId = null
            onListsChanged()
            created?.let { taskEditViewModel.setList(it) }
        },
        onSubscribe = onSubscribe,
        onAddAccount = onAddAccount,
    )
}

/**
 * Hosts the "create list" dialog for [accountId], resolving the account first. [onDismiss] receives
 * the filter for the created list, or null if the dialog was cancelled or the account is gone.
 */
@Composable
internal fun NewListDialogHost(
    accountId: Long?,
    isDark: Boolean,
    onDismiss: (CaldavFilter?) -> Unit,
    onSubscribe: (String) -> Unit,
    onAddAccount: () -> Unit,
) {
    accountId ?: return
    val caldavDao = koinInject<CaldavDao>()
    val account by produceState<CaldavAccount?>(null, accountId) {
        value = caldavDao.getAccount(accountId) ?: run { onDismiss(null); return@produceState }
    }
    account?.let { resolved ->
        // Saveable for the same reason as the new-tag uuid: ListSettingsDialog keys its view model
        // on it, so a fresh one on rotation discards whatever the user had typed.
        val newCalendarUuid = rememberSaveable(accountId) { UUIDHelper.newUUID() }
        val newCalendar = remember(newCalendarUuid) { CaldavCalendar(uuid = newCalendarUuid) }
        ListSettingsDialog(
            account = resolved,
            calendar = newCalendar,
            isDark = isDark,
            onDismiss = { created ->
                onDismiss(created?.let { CaldavFilter(calendar = it, account = resolved) })
            },
            // Both of these navigate away. The dialog has to come down first: it draws over the
            // whole window, and at the App call site it isn't inside NavDisplay at all, so it
            // would sit on top of the screen it just navigated to.
            onSubscribe = { source ->
                onDismiss(null)
                onSubscribe(source)
            },
            onAddAccount = {
                onDismiss(null)
                onAddAccount()
            },
        )
    }
}

@Composable
private fun NoTaskSelected() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(Res.string.no_task_selected),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Stands in for the drawer's state during onboarding, where there is no DrawerViewModel yet. */
private val EmptyDrawerState = DrawerViewModel.State()

/**
 * Whether the stack holds an in-progress attempt to add an account.
 *
 * The whole flow, not just its first screen: the sign-in screens are pushed on top of Add Account,
 * and an account vanishing is not a reason to take away the screen the user is signing in with.
 */
private fun List<NavKey>.isAddingAccount(): Boolean = any {
    it is AddAccountDestination ||
        it is CaldavSignInDestination ||
        it is EtebaseSignInDestination
}

private val TaskListPaneMinWidth = 280.dp
private val TaskEditPaneMinWidth = 360.dp
private val SidebarMinWidth = 200.dp
private val SidebarRailWidth = 72.dp

private val PanelGutterWidth = 24.dp

private val FloatingToolbarHeight = 64.dp


private val SearchButtonInset =
    FloatingToolbarBottomMargin + (FloatingToolbarHeight - SearchButtonSize) / 2

/** Narrowest pane area that can hold a task list and a task editor side by side. */
private val TwoPaneMinWidth = TaskListPaneMinWidth + PanelGutterWidth + TaskEditPaneMinWidth

/** Window width at which two panes become desirable, matching the Expanded window size class. */
private val TwoPaneWindowMinWidth = 840.dp

/**
 * Minimum touch target for the resize handles. The handles only occupy [PanelGutterWidth] of
 * layout, so the extra width is taken as overhang into the neighbouring panes rather than as space.
 */
private val ResizeHandleTouchTargetWidth = 48.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HorizontalResizeHandle(
    onDelta: (Float) -> Unit,
    onDragStopped: () -> Unit,
    modifier: Modifier = Modifier,
    startInset: Dp = 0.dp,
    endInset: Dp = 0.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val label = stringResource(Res.string.resize_panes)
    Box(
        modifier = modifier.width(PanelGutterWidth),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            // requiredWidth rather than width: the gutter is narrower than the minimum touch
            // target, so the draggable overhangs the panes on either side instead of widening the
            // gap between them.
            modifier = Modifier
                .requiredWidth(ResizeHandleTouchTargetWidth)
                .fillMaxHeight()
                .horizontalResizeCursor()
                .draggable(
                    state = rememberDraggableState(onDelta),
                    orientation = Orientation.Horizontal,
                    interactionSource = interactionSource,
                    onDragStopped = { onDragStopped() },
                )
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            VerticalDragHandle(
                interactionSource = interactionSource,
                modifier = Modifier.offset(x = (endInset - startInset) / 2),
            )
        }
    }
}

@Composable
private fun TaskListPaneDragHandle(
    paneExpansionState: PaneExpansionState,
    width: Dp,
    maxWidth: Dp,
    storedWidth: Dp,
    onWidthChanged: (Dp) -> Unit,
) {
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val minWidthPx = with(density) { TaskListPaneMinWidth.toPx() }
    val maxWidthPx = with(density) { maxWidth.toPx() }
    var widthPx by remember { mutableFloatStateOf(with(density) { width.toPx() }) }
    LaunchedEffect(width, density) {
        widthPx = with(density) { width.toPx() }
    }
    // Only true between the first delta and the commit, so a handle that is disposed without ever
    // being dragged doesn't overwrite the stored width with the one it happens to be showing.
    var dragged by remember { mutableStateOf(false) }
    val commitWidth by rememberUpdatedState {
        if (dragged) {
            dragged = false
            onWidthChanged(
                resolvePersistedWidth(
                    dragged = with(density) { widthPx.toDp() },
                    stored = storedWidth,
                    maxWidth = maxWidth,
                )
            )
        }
    }
    // ListDetailSceneStrategy removes this handle the moment the layout stops being two-pane, and a
    // detached draggable never reports onDragStopped - so an OS window resize, a posture change or
    // the editor closing from elsewhere mid-gesture would drop the drag. Same guard the sidebar
    // handle carries.
    DisposableEffect(Unit) {
        onDispose { commitWidth() }
    }
    HorizontalResizeHandle(
        onDelta = { delta ->
            dragged = true
            widthPx = (widthPx + if (isRtl) -delta else delta).coerceIn(minWidthPx, maxWidthPx)
            paneExpansionState.setFirstPaneWidth(widthPx.roundToInt())
        },
        onDragStopped = { commitWidth() },
        startInset = 0.dp,
        endInset = TaskEditIslandInset,
    )
}

/**
 * Picks the width to persist after a resize.
 *
 * A drag that ends pinned against [maxWidth] is the window running out of room, not a request to
 * shrink the preference, so a larger [stored] value survives. Without this a single nudge of a
 * divider in a small window permanently overwrites a preference the window can't currently honour.
 */
private fun resolvePersistedWidth(dragged: Dp, stored: Dp, maxWidth: Dp): Dp =
    if (dragged >= maxWidth && stored > dragged) stored else dragged

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TaskListPane(
    state: TaskListViewModel.State,
    listState: LazyListState,
    chipDataProvider: ChipDataProvider,
    reporting: org.tasks.analytics.Reporting,
    viewModel: TaskListViewModel,
    themeColor: org.tasks.kmp.org.tasks.themes.ThemeColor,
    showMenuButton: Boolean,
    onShowSortSheet: () -> Unit,
    onMenuClick: () -> Unit,
    onSettingsClick: () -> Unit,
    showListSettings: Boolean = false,
    onListSettingsClick: () -> Unit = {},
    showTagSettings: Boolean = false,
    onTagSettingsClick: () -> Unit = {},
    showFilterSettings: Boolean = false,
    onFilterSettingsClick: () -> Unit = {},
    onTaskClick: (TaskEditDestination) -> Unit,
    onCreateTask: () -> Unit,
    searchActive: Boolean,
    onSearchActiveChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    // Split-screen: Secondary renders the slim remove-header instead of the top bar, hides
    // the search affordances, and trims the floating toolbar (the caller also forces
    // searchActive = false for secondary panes).
    paneRole: TaskPaneRole = TaskPaneRole.Primary,
    // Move-into pick mode (see the pick state in App): [pickParentFor] is the
    // task being moved - the view model excludes it and its subtree from the
    // results - and row taps pick instead of open. The search text is owned
    // by the edit pane's "Find existing task..." field and arrives here as
    // [pickQuery]; while pick mode runs this pane's own search bar stays
    // hidden and the rows are just the live results.
    pickMode: Boolean = false,
    pickParentFor: Long? = null,
    pickedTaskId: Long? = null,
    onPickTask: (TaskContainer) -> Unit = {},
    pickQuery: String = "",
    onPickModeBack: () -> Unit = {},
    // Split cross-pane drag (SPEC-split-screen-lists.md P2): forwarded to TaskList.
    splitDragCoordinator: org.tasks.compose.split.SplitDragCoordinator? = null,
    splitPaneIndex: Int = 0,
    splitAcceptsDrops: Boolean = false,
    onSplitDropHere: (taskId: Long, parentTaskId: Long) -> Unit = { _, _ -> },
) {
    val refreshState = rememberPullToRefreshState()
    val backgroundWork = koinInject<BackgroundWork>()
    val scope = rememberCoroutineScope()

    // Undo history: tick bumps on every store mutation; steps/flags are plain
    // re-reads keyed on it.
    val undoStore = koinInject<UndoRedoStore>()
    val undoExecutor = koinInject<UndoRedoExecutor>()
    val undoTick by undoStore.tick.collectAsState()
    val undoSteps = remember(undoTick) { undoStore.undoableSteps() }
    val undoCanUndo = undoStore.canUndo
    val undoCanRedo = undoStore.canRedo
    // Manual sync. The desktop wheel "pull to refresh" that used to trigger this was
    // removed (2026-11-29): its fallback consumed every wheel event the list did not
    // claim, and whenever the list's wheel claiming glitched the fallback kept eating
    // all wheel scroll — the split-view left-pane scroll freeze. A button replaces it.
    val syncNow: () -> Unit = { scope.launch { backgroundWork.sync(SyncSource.USER_INITIATED) } }
    val floatingToolbarScrollBehavior = FloatingToolbarDefaults.exitAlwaysScrollBehavior(
        exitDirection = androidx.compose.material3.FloatingToolbarExitDirection.Bottom,
    )
    val density = androidx.compose.ui.platform.LocalDensity.current

    // Vertical manual-sort moves (same parent only). Offered only when "My order" is the
    // active sort for a CalDAV list and a task is selected; the plan is recomputed on
    // every list change, so button state tracks the visible neighbours exactly.
    val reorderer = koinInject<CaldavTaskReorderer>()
    val subtaskTrees = koinInject<SubtaskTreeRegistry>()
    val deletions by subtaskTrees.deletions.collectAsState(initial = emptyMap())
    val manualSort = state.filter.supportsManualSort() &&
        viewModel.queryPreferences(state.filter).isManualSort
    val manualSortDataSource = (state.tasks as? TasksResults.Results)?.tasks
    val selectedTaskId = state.selectedTaskId
    val canMoveUp = manualSort && selectedTaskId != null &&
        manualSortDataSource?.planManualSortMove(deletions, selectedTaskId, up = true) != null
    val canMoveDown = manualSort && selectedTaskId != null &&
        manualSortDataSource?.planManualSortMove(deletions, selectedTaskId, up = false) != null
    val moveScope = rememberCoroutineScope()
    fun moveSelectedTask(up: Boolean) {
        val dataSource = manualSortDataSource ?: return
        val taskId = selectedTaskId ?: return
        moveScope.launch {
            if (reorderer.move(dataSource, deletions, taskId, up)) {
                viewModel.invalidate()
            }
        }
    }

    // Drag-to-reorder: the handle on each row reports the drop row on release; the
    // planner + shared CaldavDao path commit it, exactly like the buttons (one move,
    // one sync), and the list reloads once afterwards.
    fun dropTask(taskId: Long, dropIndex: Int) {
        val dataSource = manualSortDataSource ?: return
        moveScope.launch {
            reorderer.dropMove(dataSource, deletions, taskId, dropIndex)
            // Always reload: a committed drop shows the new order, a rejected one
            // (own subtree, section boundary) settles back to the data's order.
            viewModel.invalidate()
        }
    }

    // Drag-to-reparent: a release in the middle band of another row makes the dragged
    // task a subtask of that row (appended to its children); the planner enforces the
    // same-calendar / same-section / no-cycle rules, and a rejected drop settles back.
    fun reparentTask(taskId: Long, targetTaskId: Long) {
        val dataSource = manualSortDataSource ?: return
        val targetIndex = dataSource.indexOf(targetTaskId) ?: return
        moveScope.launch {
            reorderer.reparentMove(dataSource, deletions, taskId, targetIndex)
            viewModel.invalidate()
        }
    }

    // Drag-to-outdent: an indented drag released to the left of the grab point moves
    // the task one indent level shallower at the settled row (top level for a direct
    // subtask); the planner enforces the same-section / own-subtree rules, and a
    // rejected drop settles back.
    fun outdentTask(taskId: Long, dropIndex: Int) {
        val dataSource = manualSortDataSource ?: return
        moveScope.launch {
            reorderer.outdentMove(dataSource, deletions, taskId, dropIndex)
            viewModel.invalidate()
        }
    }

    // Task-list search. The open/closed mode is shared with the navigation drawer's search box
    // (searchActive is owned by the task screen); the query stays local: this bar filters tasks
    // via TaskListViewModel, the drawer's box filters the drawer's lists/tags.
    var searchText by rememberSaveable { mutableStateOf("") }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    fun closeTaskSearch() {
        onSearchActiveChange(false)
    }

    // The shared mode can be turned off from either column: focus the field when it opens, and
    // when it closes clear the local query so queryFilterFor falls back to the active filter;
    // null (not "") is required by the view model's tri-state contract (blank-not-null == My
    // Tasks).
    LaunchedEffect(searchActive, pickMode) {
        if (searchActive && !pickMode) {
            searchFocusRequester.requestFocus()
        } else {
            if (searchText.isNotEmpty()) {
                searchText = ""
                viewModel.setSearchQuery(null)
            }
            keyboardController?.hide()
        }
    }

    // Pick mode drives the ordinary task search from the edit pane: the view
    // model's exclusion keeps the picked-into task (and its subtree) out of
    // the results - even before anything has been typed - so a task can
    // never be chosen as its own ancestor. The effect only acts on mode
    // transitions (and queries while in the mode): a no-op first run must not
    // clobber a search query the view model restored from a previous session.
    var wasPickMode by remember { mutableStateOf(false) }
    LaunchedEffect(pickMode, pickParentFor, pickQuery) {
        if (pickMode) {
            if (!wasPickMode) {
                wasPickMode = true
                viewModel.setPickParent(pickParentFor)
            }
            viewModel.setSearchQuery(pickQuery.ifBlank { "" })
        } else if (wasPickMode) {
            wasPickMode = false
            viewModel.setPickParent(null)
            viewModel.setSearchQuery(null)
        }
    }

    var topBarHeight by remember { mutableStateOf(0.dp) }
    var topBarHeightPx by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var topBarOffsetPx by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    // Custom scroll-to-hide for the overlaid TopAppBar. The TopAppBar is positioned as an
    // overlay via graphicsLayer (rather than in a Scaffold topBar slot) so the list content
    // draws underneath it as it scrolls off-screen. Built-in scroll behaviors require the
    // Scaffold slot, which reserves space and pushes content down instead of overlapping.
    val topBarScrollConnection = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (available.y > 0f) {
                    topBarOffsetPx = (topBarOffsetPx + available.y).coerceIn(-topBarHeightPx, 0f)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }

            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (consumed.y < 0f) {
                    topBarOffsetPx = (topBarOffsetPx + consumed.y).coerceIn(-topBarHeightPx, 0f)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }

    // When switching to another list, reveal the overlay top bar and floating toolbar
    // again — otherwise a new list that doesn't fill the screen can leave them stuck
    // hidden from a prior scroll.
    // Only a real switch counts. This effect also runs on first composition, and opening a task in
    // single-pane disposes this pane while its key stays on the back stack, so treating that first
    // run as a switch threw away the scroll position the nav entry had just restored.
    // Saved rather than remembered, and by key rather than by value: listState survives that
    // disposal via the entry's SaveableStateHolder while a plain remember does not, so a list
    // switched from the drawer over an open task - the sheet is one edge-swipe away there - came
    // back as a different list wearing the old one's scroll offset, top bar and toolbar still
    // hidden. EmptyFilter is the placeholder held before the default list is seeded, not a list to
    // return to, so it is never recorded as the one being switched away from.
    var previousFilterKey by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(state.filter) {
        val filter = state.filter
        println("SCROLLDBG filter-effect fire=${filter::class.simpleName} prev=$previousFilterKey")
        if (filter is EmptyFilter) {
            return@LaunchedEffect
        }
        val previous = previousFilterKey
        val current = filter.key()
        previousFilterKey = current
        if (previous == null || previous == current) {
            return@LaunchedEffect
        }
        println("SCROLLDBG filter-effect SCROLL-TO-TOP $previous -> $current")
        topBarOffsetPx = 0f
        floatingToolbarScrollBehavior.state.offset = 0f
        floatingToolbarScrollBehavior.state.contentOffset = 0f
        listState.scrollToItem(0)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .nestedScroll(topBarScrollConnection)
            .nestedScroll(floatingToolbarScrollBehavior),
    ) {
        // During pane transitions the listPane can briefly be composed with a zero or
        // near-zero size. Skip rendering in that window to avoid negative layout
        // constraints from padded descendants (e.g. FloatingToolbar's 16.dp padding)
        // and from the ExitAlwaysFloatingToolbarScrollBehavior layout modifier.
        if (maxWidth < 48.dp || maxHeight < 48.dp) return@BoxWithConstraints
        // Back collapses the task search bar, or - while pick mode runs and
        // the bar is hidden - leaves pick mode via the edit pane.
        PlatformBackHandler(enabled = searchActive || pickMode, onBack = {
            if (pickMode) onPickModeBack() else closeTaskSearch()
        })
        val listTopPadding = topBarHeight
        when (val results = state.tasks) {
            is TasksResults.Loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            is TasksResults.Results -> {
                // Desktop AND Android: the PullToRefreshBox is gone entirely, not
                // merely disabled.
                // Its nested-scroll connection participates in every scroll of the list
                // even with enabled = false (the connection node stays attached), and the
                // live-app trace showed wheel events reaching the list while the list's
                // own measured scroll availability (canScrollForward/Backward) read false
                // — the box is the prime suspect for corrupting that measurement. The
                // remaining sync surface is the top-bar refresh button, which spins while
                // sync runs. iOS keeps the box's native touch pull-to-refresh.
                val listContent: @Composable () -> Unit = {
                TaskList(
                    tasks = results.tasks,
                    filter = state.filter,
                    chipDataProvider = chipDataProvider,
                    listState = listState,
                    topPadding = topBarHeight,
                    bottomPadding =
                        if (searchActive) 88.dp + SEARCH_BAR_HEIGHT + 8.dp else 88.dp,
                    selectedTaskId = selectedTaskId,
                    dragEnabled = manualSort,
                    onTaskDrop = { taskId, dropIndex -> dropTask(taskId, dropIndex) },
                    onTaskReparent = { taskId, targetTaskId -> reparentTask(taskId, targetTaskId) },
                    onTaskOutdent = { taskId, dropIndex -> outdentTask(taskId, dropIndex) },
                    splitDragCoordinator = splitDragCoordinator,
                    splitPaneIndex = splitPaneIndex,
                    splitAcceptsDrops = splitAcceptsDrops,
                    onSplitDropHere = onSplitDropHere,
                    onTaskClick = { task ->
                        if (pickMode) {
                            // Pick instead of open: the tap lands the destination in
                            // the edit pane's panel; the rows stay put so another
                            // row can be tapped to re-pick.
                            onPickTask(task)
                        } else {
                            onTaskClick(TaskEditDestination(task.id, task.uuid))
                        }
                    },
                    onCompleteTask = { task, newState ->
                        viewModel.onCompleteTask(task, newState)
                        if (newState) {
                            reporting.completeTask("task_list")
                        }
                    },
                    onToggleGroup = { viewModel.toggleCollapsed(it) },
                    onToggleSubtasks = { id, collapsed ->
                        viewModel.toggleSubtasks(id, collapsed)
                    },
                    onFilterClick = { filter ->
                        viewModel.setFilter(filter)
                    },
                    is24Hour = org.tasks.time.is24HourFormat(),
                    highlightedTaskId = pickedTaskId,
                )
                }
                if (isDesktop || isAndroid) {
                    listContent()
                } else {
                    PullToRefreshBox(
                        isRefreshing = state.syncOngoing,
                        onRefresh = {
                            scope.launch { backgroundWork.sync(SyncSource.USER_INITIATED) }
                        },
                        state = refreshState,
                        modifier = Modifier.fillMaxSize(),
                        indicator = {
                            SyncPullRefreshIndicator(
                                state = refreshState,
                                isRefreshing = state.syncOngoing,
                                topBarHeight = topBarHeight,
                            )
                        },
                    ) { listContent() }
                }
            }
        }

        val statusBarTop = platformStatusBarInsets().calculateTopPadding()
        val titleColor by animateColorAsState(
            targetValue = Color(themeColor.primaryColor),
            animationSpec = if (org.tasks.compose.LocalReduceAnimations.current) snap() else ThemeColorSpring,
            label = "titleContentColor",
        )
        if (paneRole is TaskPaneRole.Secondary) {
            // Split secondary pane: slim header — list title + remove button. The full top
            // bar (settings menu, sort) belongs to the primary pane; the secondary needs
            // only identity and an exit. Height reporting keeps the list's top padding and
            // scrim geometry consistent with the primary.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = statusBarTop)
                    .onSizeChanged { size ->
                        topBarHeightPx = size.height.toFloat()
                        topBarHeight = with(density) { size.height.toDp() }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.filter.title.ifEmpty { "Tasks" },
                    style = MaterialTheme.typography.titleMedium,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { (paneRole as TaskPaneRole.Secondary).onRemove() }) {
                    SymbolIcon(TasksIcons.CLEAR, contentDescription = "Remove split pane")
                }
            }
        } else {
            TopAppBar(
                modifier = Modifier
                    .onSizeChanged { size ->
                        topBarHeightPx = size.height.toFloat()
                        topBarHeight = with(density) { size.height.toDp() }
                    }
                    .graphicsLayer { translationY = topBarOffsetPx },
                windowInsets = WindowInsets(top = statusBarTop),
                title = {
                    Text(
                        text = state.filter.title.ifEmpty { "Tasks" },
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    UndoMenuButton(
                        steps = undoSteps,
                        canUndo = undoCanUndo,
                        canRedo = undoCanRedo,
                        onUndo = { scope.launch { undoExecutor.undoNext() } },
                        onUndoThrough = { id -> scope.launch { undoExecutor.undoThrough(id) } },
                        onRedo = { scope.launch { undoExecutor.redoNext() } },
                    )
                    // Flat glyph matching SettingsMenuButton beside it (Alex: no FAB chrome on
                    // top-bar tools). IconButton's own clickable only handles tap — the sync
                    // button has no long-press/context action, so no gesture layering here.
                    IconButton(
                        onClick = { if (!state.syncOngoing) syncNow() },
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        // Spin the icon while a sync runs — this replaces the desktop
                        // pull-to-refresh indicator as the sync progress surface.
                        val spinTransition = rememberInfiniteTransition(label = "sync-spin")
                        val spinAngle by spinTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = 360f,
                            animationSpec = infiniteRepeatable(
                                tween(1000, easing = LinearEasing),
                                RepeatMode.Restart,
                            ),
                            label = "sync-spin-angle",
                        )
                        SymbolIcon(
                            TasksIcons.REFRESH,
                            contentDescription = stringResource(Res.string.sync_now),
                            modifier = if (state.syncOngoing) Modifier.rotate(spinAngle) else Modifier,
                        )
                    }
                    SubtaskFoldMenuButton(
                        onCollapseAll = viewModel::collapseAllSubtasks,
                        onExpandAll = viewModel::expandAllSubtasks,
                        onExpandToLevel = viewModel::expandSubtasksToLevel,
                    )
                    SettingsMenuButton(
                        showListSettings = showListSettings,
                        showTagSettings = showTagSettings,
                        showFilterSettings = showFilterSettings,
                        onSettingsClick = onSettingsClick,
                        onListSettingsClick = onListSettingsClick,
                        onTagSettingsClick = onTagSettingsClick,
                        onFilterSettingsClick = onFilterSettingsClick,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = titleColor,
                ),
            )
        }

        if (searchActive && !pickMode) {
            // The search bar sits at the bottom of the task column, below the tasks (which
            // reserve bottom padding for it). It is independent of the navigation drawer's
            // filter search: typing here filters tasks via TaskListViewModel.setSearchQuery
            // (-> SearchFilter over all tasks), and the view model restores the active filter
            // automatically when the query is cleared (null). It is hidden while pick mode
            // runs: the edit pane's field is the search input then.
            SearchBar(
                modifier = Modifier
                    .focusRequester(searchFocusRequester)
                    .align(Alignment.BottomCenter)
                    .platformNavigationBarsPadding()
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                text = searchText,
                onTextChange = { newText ->
                    searchText = newText
                    viewModel.setSearchQuery(newText.ifBlank { null })
                },
                placeHolder = "Search", // TODO: use stringResource when kmp composeResources work for JVM
                onCloseClicked = { closeTaskSearch() },
                onSearchClicked = { keyboardController?.hide() },
            )
        }

        if (searchActive && !pickMode) {
            // The search bar sits at the bottom of the task column, below the tasks (which
            // reserve bottom padding for it). It is independent of the navigation drawer's
            // filter search: typing here filters tasks via TaskListViewModel.setSearchQuery
            // (-> SearchFilter over all tasks), and the view model restores the active filter
            // automatically when the query is cleared (null). It is hidden while pick mode
            // runs: the edit pane's field is the search input then.
            SearchBar(
                modifier = Modifier
                    .focusRequester(searchFocusRequester)
                    .align(Alignment.BottomCenter)
                    .platformNavigationBarsPadding()
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                text = searchText,
                onTextChange = { newText ->
                    searchText = newText
                    viewModel.setSearchQuery(newText.ifBlank { null })
                },
                placeHolder = "Search", // TODO: use stringResource when kmp composeResources work for JVM
                onCloseClicked = { closeTaskSearch() },
                onSearchClicked = { keyboardController?.hide() },
            )
        }

        val scrimColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
        StatusBarScrim(color = scrimColor, modifier = Modifier.align(Alignment.TopCenter))
        NavigationBarScrim(color = scrimColor, modifier = Modifier.align(Alignment.BottomCenter))

        FloatingToolbar(
            showMenuButton = showMenuButton && paneRole !is TaskPaneRole.Secondary,
            showSearchButton = paneRole !is TaskPaneRole.Secondary,
            onMenuClick = onMenuClick,
            onSortClick = onShowSortSheet,
            onAddClick = onCreateTask,
            scrollBehavior = floatingToolbarScrollBehavior,
            fabContainerColor = Color(themeColor.primaryColor),
            fabContentColor = Color(themeColor.onPrimaryColor),
            filterTint = state.filter.tint,
            manualSort = manualSort,
            canMoveUp = canMoveUp,
            canMoveDown = canMoveDown,
            onMoveUp = { moveSelectedTask(up = true) },
            onMoveDown = { moveSelectedTask(up = false) },
            searchActive = searchActive && !pickMode,
            onSearchClick = {
                // While pick mode runs the edit pane's field is the search
                // input and this pane's bar stays hidden, so the shared
                // toggle is inert rather than opening a bar that cannot be shown.
                if (!pickMode) onSearchActiveChange(!searchActive)
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .platformNavigationBarsPadding()
                .padding(16.dp)
                .padding(bottom = if (searchActive) SEARCH_BAR_HEIGHT + 8.dp else 0.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListSettingsDialog(
    account: CaldavAccount,
    calendar: CaldavCalendar,
    isDark: Boolean,
    onDismiss: (CaldavCalendar?) -> Unit,
    onDeleted: () -> Unit = {},
    onSubscribe: (String) -> Unit,
    onAddAccount: () -> Unit = {},
    viewModelKey: String = "list_settings_${account.id}_${calendar.uuid}",
) {
    when {
        account.isGoogleTasks -> GoogleTaskListSettingsDialog(
            account = account,
            calendar = calendar,
            isDark = isDark,
            onDismiss = onDismiss,
            onDeleted = onDeleted,
            onSubscribe = onSubscribe,
            viewModelKey = viewModelKey,
        )
        account.isMicrosoft -> MicrosoftListSettingsDialog(
            account = account,
            calendar = calendar,
            isDark = isDark,
            onDismiss = onDismiss,
            onDeleted = onDeleted,
            onSubscribe = onSubscribe,
            viewModelKey = viewModelKey,
        )
        account.isEtebaseAccount -> EtebaseListSettingsDialog(
            account = account,
            calendar = calendar,
            isDark = isDark,
            onDismiss = onDismiss,
            onDeleted = onDeleted,
            onSubscribe = onSubscribe,
            viewModelKey = viewModelKey,
        )
        account.isLocalList -> LocalListSettingsDialog(
            account = account,
            calendar = calendar,
            isDark = isDark,
            onDismiss = onDismiss,
            onDeleted = onDeleted,
            onSubscribe = onSubscribe,
            onAddAccount = onAddAccount,
            viewModelKey = viewModelKey,
        )
        else -> CaldavListSettingsDialog(
            account = account,
            calendar = calendar,
            isDark = isDark,
            onDismiss = onDismiss,
            onDeleted = onDeleted,
            onSubscribe = onSubscribe,
            viewModelKey = viewModelKey,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaldavListSettingsDialog(
    account: CaldavAccount,
    calendar: CaldavCalendar,
    isDark: Boolean,
    onDismiss: (CaldavCalendar?) -> Unit,
    onDeleted: () -> Unit = {},
    onSubscribe: (String) -> Unit,
    viewModelKey: String,
) {
    val viewModel = koinViewModel<CaldavCalendarSettingsViewModel>(
        key = viewModelKey,
        parameters = { org.koin.core.parameter.parametersOf(isDark, account, calendar) },
    )
    val state by viewModel.state.collectAsState()

    val dismiss = { onDismiss(null) }

    BasicAlertDialog(
        onDismissRequest = {
            if (state.hasChanges) {
                viewModel.showDiscardDialog()
            } else {
                dismiss()
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        ListSettingsScreen(
            viewModel = viewModel,
            onSave = { viewModel.save { calendar -> onDismiss(calendar) } },
            onDelete = { viewModel.delete { onDeleted() } },
            onNavigateBack = dismiss,
            onSelectColor = {
                viewModel.selectColor(it?.originalColor ?: 0)
            },
            onColorWheelSelected = {
                viewModel.closeColorPicker()
                onSubscribe(AnalyticsEvents.SOURCE_COLORS)
            },
            onSubscribe = onSubscribe,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalListSettingsDialog(
    account: CaldavAccount,
    calendar: CaldavCalendar,
    isDark: Boolean,
    onDismiss: (CaldavCalendar?) -> Unit,
    onDeleted: () -> Unit = {},
    onSubscribe: (String) -> Unit,
    onAddAccount: () -> Unit = {},
    viewModelKey: String,
) {
    val viewModel = koinViewModel<LocalListSettingsViewModel>(
        key = viewModelKey,
        parameters = { org.koin.core.parameter.parametersOf(isDark, account, calendar) },
    )
    val state by viewModel.state.collectAsState()
    val showBanner by viewModel.showBanner.collectAsState()

    val dismiss = { onDismiss(null) }

    BasicAlertDialog(
        onDismissRequest = {
            if (state.hasChanges) {
                viewModel.showDiscardDialog()
            } else {
                dismiss()
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        ListSettingsScreen(
            viewModel = viewModel,
            onSave = {
                viewModel.save(
                    onDismiss = { onDismiss(null) },
                    onComplete = { _, calendar -> onDismiss(calendar) },
                )
            },
            onDelete = { viewModel.delete { onDeleted() } },
            onNavigateBack = dismiss,
            onSelectColor = {
                viewModel.selectColor(it?.originalColor ?: 0)
            },
            onColorWheelSelected = {
                viewModel.closeColorPicker()
                onSubscribe(AnalyticsEvents.SOURCE_COLORS)
            },
            onSubscribe = onSubscribe,
            headerContent = {
                AnimatedBanner(
                    visible = showBanner,
                    title = stringResource(Res.string.local_list_title),
                    body = stringResource(Res.string.local_list_description),
                    dismissText = stringResource(Res.string.dismiss),
                    onDismiss = { viewModel.dismissBanner() },
                    action = stringResource(Res.string.add_account),
                    onAction = {
                        onDismiss(null)
                        onAddAccount()
                    },
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoogleTaskListSettingsDialog(
    account: CaldavAccount,
    calendar: CaldavCalendar,
    isDark: Boolean,
    onDismiss: (CaldavCalendar?) -> Unit,
    onDeleted: () -> Unit = {},
    onSubscribe: (String) -> Unit,
    viewModelKey: String,
) {
    val viewModel = koinViewModel<GoogleTaskListSettingsViewModel>(
        key = viewModelKey,
        parameters = { org.koin.core.parameter.parametersOf(isDark, account, calendar) },
    )
    CaldavListSettingsDialog(viewModel, onDismiss, onDeleted, onSubscribe)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MicrosoftListSettingsDialog(
    account: CaldavAccount,
    calendar: CaldavCalendar,
    isDark: Boolean,
    onDismiss: (CaldavCalendar?) -> Unit,
    onDeleted: () -> Unit = {},
    onSubscribe: (String) -> Unit,
    viewModelKey: String,
) {
    val viewModel = koinViewModel<MicrosoftListSettingsViewModel>(
        key = viewModelKey,
        parameters = { org.koin.core.parameter.parametersOf(isDark, account, calendar) },
    )
    CaldavListSettingsDialog(viewModel, onDismiss, onDeleted, onSubscribe)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaldavListSettingsDialog(
    viewModel: ListSettingsViewModel,
    onDismiss: (CaldavCalendar?) -> Unit,
    onDeleted: () -> Unit,
    onSubscribe: (String) -> Unit,
) {
    val state by viewModel.state.collectAsState()

    val dismiss = { onDismiss(null) }

    BasicAlertDialog(
        onDismissRequest = {
            if (state.hasChanges) {
                viewModel.showDiscardDialog()
            } else {
                dismiss()
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        ListSettingsScreen(
            viewModel = viewModel,
            onSave = {
                viewModel.save(
                    onDismiss = { onDismiss(null) },
                    onComplete = { calendar -> onDismiss(calendar) },
                )
            },
            onDelete = { viewModel.delete { onDeleted() } },
            onNavigateBack = dismiss,
            onSelectColor = {
                viewModel.selectColor(it?.originalColor ?: 0)
            },
            onColorWheelSelected = {
                viewModel.closeColorPicker()
                onSubscribe(AnalyticsEvents.SOURCE_COLORS)
            },
            onSubscribe = onSubscribe,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EtebaseListSettingsDialog(
    account: CaldavAccount,
    calendar: CaldavCalendar,
    isDark: Boolean,
    onDismiss: (CaldavCalendar?) -> Unit,
    onDeleted: () -> Unit = {},
    onSubscribe: (String) -> Unit,
    viewModelKey: String,
) {
    val viewModel = koinViewModel<EtebaseCalendarSettingsViewModel>(
        key = viewModelKey,
        parameters = { org.koin.core.parameter.parametersOf(isDark, account, calendar) },
    )
    val state by viewModel.state.collectAsState()

    val dismiss = { onDismiss(null) }

    BasicAlertDialog(
        onDismissRequest = {
            if (state.hasChanges) {
                viewModel.showDiscardDialog()
            } else {
                dismiss()
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        ListSettingsScreen(
            viewModel = viewModel,
            onSave = { viewModel.save { calendar -> onDismiss(calendar) } },
            onDelete = { viewModel.delete { onDeleted() } },
            onNavigateBack = dismiss,
            onSelectColor = {
                viewModel.selectColor(it?.originalColor ?: 0)
            },
            onColorWheelSelected = {
                viewModel.closeColorPicker()
                onSubscribe(AnalyticsEvents.SOURCE_COLORS)
            },
            onSubscribe = onSubscribe,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSettingsDialog(
    filter: org.tasks.data.entity.Filter,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onSaved: (org.tasks.data.entity.Filter) -> Unit,
    onDeleted: () -> Unit,
    onSubscribe: (String) -> Unit,
) {
    val viewModel = koinViewModel<FilterSettingsViewModel>(
        key = "filter_settings_${filter.id}",
        parameters = { org.koin.core.parameter.parametersOf(isDark, filter, null) },
    )
    BasicAlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxSize(),
    ) {
        FilterSettingsScreen(
            viewModel = viewModel,
            onSave = onSaved,
            onDelete = { onDeleted() },
            onNavigateBack = onDismiss,
            onSubscribe = onSubscribe,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSettingsDialog(
    filter: org.tasks.data.entity.Filter,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onSaved: (org.tasks.data.entity.Filter) -> Unit,
    onDeleted: () -> Unit,
    onSubscribe: () -> Unit,
) {
    val viewModel = koinViewModel<FilterSettingsViewModel>(
        key = "filter_settings_${filter.id}",
        parameters = { org.koin.core.parameter.parametersOf(isDark, filter, null) },
    )
    BasicAlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxSize(),
    ) {
        FilterSettingsScreen(
            viewModel = viewModel,
            onSave = onSaved,
            onDelete = { onDeleted() },
            onNavigateBack = onDismiss,
            onSubscribe = { onSubscribe() },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagSettingsDialog(
    tagData: TagData,
    isDark: Boolean,
    onDismiss: (TagData?) -> Unit,
    onDeleted: () -> Unit = {},
    onSubscribe: (String) -> Unit,
    viewModelKey: String = "tag_settings_${tagData.remoteId}",
) {
    val viewModel = koinViewModel<TagSettingsViewModel>(
        key = viewModelKey,
        parameters = { org.koin.core.parameter.parametersOf(isDark, tagData) },
    )
    val state by viewModel.viewState.collectAsState()

    val dismiss = { onDismiss(null) }

    BasicAlertDialog(
        onDismissRequest = {
            if (state.hasChanges) {
                viewModel.showDiscardDialog()
            } else {
                dismiss()
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        TagSettingsScreen(
            viewModel = viewModel,
            onSave = {
                viewModel.save(
                    onDismiss = { onDismiss(null) },
                    onComplete = { tag -> onDismiss(tag) },
                )
            },
            onDelete = { viewModel.delete { onDeleted() } },
            onNavigateBack = dismiss,
            onSubscribe = onSubscribe,
            onColorWheelSelected = {
                viewModel.closeColorPicker()
                onSubscribe(AnalyticsEvents.SOURCE_COLORS)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortSheetHost(
    showSortSheet: Boolean,
    onDismiss: () -> Unit,
    sortState: SortSettingsViewModel.ViewState,
    sortViewModel: SortSettingsViewModel,
    completedAndHiddenEnabled: Boolean,
    filter: Filter,
) {
    if (!showSortSheet) return

    // Manual ("My order") sorting is available for filters that support it, the same gate
    // the Android app uses. The order itself is synced from other devices (it is the
    // `order` field written by apps that support drag-to-reorder); this sheet only selects
    // whether to display tasks in that order.
    val manualSortEnabled = filter.supportsManualSort()
    val manualSort = manualSortEnabled && sortState.manualSort

    var showGroupPicker by remember { mutableStateOf(false) }
    var showSortPicker by remember { mutableStateOf(false) }
    var showCompletedPicker by remember { mutableStateOf(false) }
    var showSubtaskPicker by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .fillMaxWidth()
        ) {
            BottomSheetContent(
                groupMode = sortState.groupMode,
                sortMode = sortState.sortMode,
                completedMode = sortState.completedMode,
                subtaskMode = sortState.subtaskMode,
                sortAscending = sortState.sortAscending,
                groupAscending = sortState.groupAscending,
                completedAscending = sortState.completedAscending,
                subtaskAscending = sortState.subtaskAscending,
                manualSort = manualSort,
                astridSort = false,
                completedAtBottom = sortState.completedAtBottom,
                showCompleted = sortState.showCompleted,
                showCompletedSubtasks = sortState.showCompletedSubtasks,
                showHidden = sortState.showHidden,
                showBlocked = sortState.showBlocked,
                showCompletedAndHiddenOptions = true,
                completedAndHiddenEnabled = completedAndHiddenEnabled,
                setSortAscending = { sortViewModel.setSortAscending(it) },
                setGroupAscending = { sortViewModel.setGroupAscending(it) },
                setCompletedAscending = { sortViewModel.setCompletedAscending(it) },
                setSubtaskAscending = { sortViewModel.setSubtaskAscending(it) },
                setCompletedAtBottom = { sortViewModel.setCompletedAtBottom(it) },
                setShowCompleted = { sortViewModel.setShowCompleted(it) },
                setShowCompletedSubtasks = { sortViewModel.setShowCompletedSubtasks(it) },
                setShowHidden = { sortViewModel.setShowHidden(it) },
                setShowBlocked = { sortViewModel.setShowBlocked(it) },
                clickGroupMode = { showGroupPicker = true },
                clickSortMode = { showSortPicker = true },
                clickCompletedMode = { showCompletedPicker = true },
                clickSubtaskMode = { showSubtaskPicker = true },
            )
        }
    }
    if (showGroupPicker) {
        ModalBottomSheet(
            onDismissRequest = { showGroupPicker = false },
            containerColor = MaterialTheme.colorScheme.surface,
            scrimColor = Color.Transparent,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth()
            ) {
                SortPicker(
                    selected = sortState.groupMode,
                    options = groupOptions,
                    onClick = {
                        sortViewModel.setGroupMode(it)
                        showGroupPicker = false
                    }
                )
            }
        }
    }
    if (showSortPicker) {
        ModalBottomSheet(
            onDismissRequest = { showSortPicker = false },
            containerColor = MaterialTheme.colorScheme.surface,
            scrimColor = Color.Transparent,
        ) {
            SortSheetContent(
                manualSortEnabled = manualSortEnabled,
                astridSortEnabled = false,
                manualSortSelected = manualSort,
                selected = sortState.sortMode,
                setManualSort = { sortViewModel.setManual(it) },
                setAstridSort = {},
                onSelected = {
                    sortViewModel.setSortMode(it)
                    showSortPicker = false
                }
            )
        }
    }
    if (showCompletedPicker) {
        ModalBottomSheet(
            onDismissRequest = { showCompletedPicker = false },
            containerColor = MaterialTheme.colorScheme.surface,
            scrimColor = Color.Transparent,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth()
            ) {
                SortPicker(
                    selected = sortState.completedMode,
                    options = completedOptions,
                    onClick = {
                        sortViewModel.setCompletedMode(it)
                        showCompletedPicker = false
                    }
                )
            }
        }
    }
    if (showSubtaskPicker) {
        ModalBottomSheet(
            onDismissRequest = { showSubtaskPicker = false },
            containerColor = MaterialTheme.colorScheme.surface,
            scrimColor = Color.Transparent,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth()
            ) {
                SortPicker(
                    selected = sortState.subtaskMode,
                    options = subtaskOptions,
                    onClick = {
                        sortViewModel.setSubtaskMode(it)
                        showSubtaskPicker = false
                    }
                )
            }
        }
    }
}

/**
 * Testing-only: the up/down manual-sort buttons in the floating toolbar. Drag-to-reorder
 * is the intended affordance (the maintainer is allergic to buttons), so the buttons stay
 * hidden for real users; the whole planning/commit path is identical, so flipping this
 * constant re-enables them for manual testing if ever needed - and it is the shape a
 * config option would take later, the same way "My order" is gated behind the sort sheet.
 */
internal const val SHOW_REORDER_BUTTONS_FOR_TESTING = false

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FloatingToolbar(
    showMenuButton: Boolean = true,
    // Split secondary panes hide the search toggle: task search in split is primary-only
    // in P1, and a second toggle on the right bar would make the drawer's shared search
    // mode ambiguous.
    showSearchButton: Boolean = true,
    onMenuClick: () -> Unit,
    onSortClick: () -> Unit,
    onAddClick: () -> Unit,
    scrollBehavior: androidx.compose.material3.FloatingToolbarScrollBehavior? = null,
    fabContainerColor: Color = Color.Unspecified,
    fabContentColor: Color = Color.Unspecified,
    filterTint: Int = 0,
    manualSort: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    /** True while the task-list search bar (opened by the search FAB below) is shown. */
    searchActive: Boolean = false,
    onSearchClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val barColors = floatingBarColors(filterTint)
    val resolvedFabContainer by animateColorAsState(
        targetValue = fabContainerColor.takeOrElse { MaterialTheme.colorScheme.primaryContainer },
        animationSpec = if (org.tasks.compose.LocalReduceAnimations.current) snap() else ThemeColorSpring,
        label = "fabContainerColor",
    )
    val resolvedFabContent by animateColorAsState(
        targetValue = fabContentColor.takeOrElse { MaterialTheme.colorScheme.onPrimaryContainer },
        animationSpec = if (org.tasks.compose.LocalReduceAnimations.current) snap() else ThemeColorSpring,
        label = "fabContentColor",
    )
    HorizontalFloatingToolbar(
        expanded = true,
        // The floatingActionButton slot is measured as a single 56dp square by
        // HorizontalFloatingToolbar, so it can only host one FAB. The "New task" button lives here
        // in its original location; the task-list search toggle moved to the icon-button row below
        // (next to sort). A second FAB in this slot overflowed the 56dp box and clipped the add
        // button off the right edge of the window on desktop.
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddClick,
                containerColor = resolvedFabContainer,
                contentColor = resolvedFabContent,
            ) {
                SymbolIcon(TasksIcons.ADD, contentDescription = "New task")
            }
        },
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
            toolbarContainerColor = barColors.container,
            toolbarContentColor = barColors.content,
        ),
        scrollBehavior = scrollBehavior,
        modifier = modifier,
    ) {
        if (showMenuButton) {
            IconButton(onClick = onMenuClick) {
                SymbolIcon(TasksIcons.MENU, contentDescription = "Menu")
            }
        }
        IconButton(onClick = onSortClick) {
            SymbolIcon(TasksIcons.SWAP_VERT, contentDescription = "Sort")
        }
        if (SHOW_REORDER_BUTTONS_FOR_TESTING && manualSort) {
            // Testing aid for vertical manual-sort moves (upstream may prefer drag-only).
            IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                SymbolIcon(TasksIcons.KEYBOARD_ARROW_UP, contentDescription = "Move task up")
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                SymbolIcon(TasksIcons.KEYBOARD_ARROW_DOWN, contentDescription = "Move task down")
            }
        }
        // Task-list search toggle. Kept out of the navigation drawer (whose search filters the
        // drawer's own lists/tags); this is a separate, task-list search affordance that toggles
        // the search bar hoisted to the top of the task list. Rendered as a toolbar icon button —
        // not a second FAB — so it fits the fixed-size FAB slot model without clipping the add
        // button.
        if (showSearchButton) {
            IconButton(onClick = onSearchClick) {
                SymbolIcon(
                    if (searchActive) TasksIcons.CLEAR else TasksIcons.SEARCH,
                    contentDescription =
                        if (searchActive) "Close search" else "Search tasks",
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun SettingsScreen(
    onBack: () -> Unit,
    onAddAccountClick: () -> Unit,
    onLinkDesktopClick: () -> Unit = {},
    onUpgradeClick: (String) -> Unit,
    onCloudUpgradeClick: (String) -> Unit,
    onMigrateToCloud: () -> Unit = {},
    onSignInClick: (String) -> Unit = {},
    onSubscribedClick: () -> Unit = {},
    onOpenTrashList: (org.tasks.filters.CaldavFilter) -> Unit = {},
) {
    val viewModel = koinViewModel<MainSettingsViewModel>()
    val proCardViewModel = koinViewModel<ProCardViewModel>()
    val settingsState by proCardViewModel.state.collectAsState()
    val environmentLabel by proCardViewModel.environmentLabel.collectAsState()
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val scope = rememberCoroutineScope()

    // The settings navigator is remembered via rememberSaveable with the library's default
    // autoSaver, which can't serialize SettingsPane sealed objects — every state save crashed
    // ("item at index N can't be saved: LookAndFeel"): activity onStop, and the NavDisplay
    // teardown triggered by the reduce-animations key(). The remember*PaneScaffoldNavigator
    // API exposes no custom-Saver hook (verified against material3-adaptive 1.3.0 bytecode),
    // so run the subtree without a SaveableStateRegistry: rememberSaveable degrades to plain
    // remember and the failing save never runs. Cost: the selected settings pane is not
    // restored after process death.
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides null,
    ) {
    // Composed inside the null-registry provider so the navigator's rememberSaveable never
    // registers a saver that could choke on SettingsPane values.
    val navigator = rememberListDetailPaneScaffoldNavigator<SettingsPane>()
    val selectedContent = navigator.currentDestination
        ?.takeIf { it.pane == ListDetailPaneScaffoldRole.Detail }
        ?.contentKey
    PlatformBackHandler(enabled = selectedContent != null) {
        scope.launch {
            if (!navigator.navigateBack(BackNavigationBehavior.PopLatest)) {
                onBack()
            }
        }
    }

    ListDetailPaneScaffold(
        modifier = Modifier.fillMaxSize(),
        directive = navigator.scaffoldDirective,
        value = navigator.scaffoldValue,
        listPane = {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(stringResource(Res.string.settings)) },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                SymbolIcon(
                                    name = TasksIcons.ARROW_BACK,
                                    contentDescription = stringResource(Res.string.back),
                                )
                            }
                        },
                    )
                },
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                ) {
                    val configuration = koinInject<PlatformConfiguration>()
                    val purchaseState = koinInject<org.tasks.billing.PurchaseState>()
                    settingsState?.let { settings ->
                        MainSettingsScreen(
                            accounts = settings.accounts,
                            proCardState = settings.proCard,
                            environmentLabel = environmentLabel,
                            showBackupWarning = false,
                            showWidgets = viewModel.supportsWidgets,
                            showNotifications = configuration.supportsNotifications,
                            showMcpServer = configuration.supportsMcpServer,
                            isDebug = viewModel.isDebug,
                            showDesktopLinking = configuration.supportsDesktopLinking
                                    && !purchaseState.hasTasksAccount,
                            onLinkDesktopClick = onLinkDesktopClick,
                            onAccountClick = { account ->
                                when {
                                    account.isLocalList -> {
                                        scope.launch {
                                            navigator.navigateTo(
                                                ListDetailPaneScaffoldRole.Detail,
                                                LocalAccountSettingsPane(account.id),
                                            )
                                        }
                                    }
                                    account.isCaldavAccount -> {
                                        scope.launch {
                                            navigator.navigateTo(
                                                ListDetailPaneScaffoldRole.Detail,
                                                CaldavAccountSettingsPane(account.id),
                                            )
                                        }
                                    }
                                    account.isEtebaseAccount -> {
                                        scope.launch {
                                            navigator.navigateTo(
                                                ListDetailPaneScaffoldRole.Detail,
                                                EtebaseAccountSettingsPane(account.id),
                                            )
                                        }
                                    }
                                    account.isGoogleTasks -> {
                                        scope.launch {
                                            navigator.navigateTo(
                                                ListDetailPaneScaffoldRole.Detail,
                                                GoogleTasksAccountSettingsPane(account.id),
                                            )
                                        }
                                    }
                                    account.isMicrosoft -> {
                                        scope.launch {
                                            navigator.navigateTo(
                                                ListDetailPaneScaffoldRole.Detail,
                                                MicrosoftAccountSettingsPane(account.id),
                                            )
                                        }
                                    }
                                    account.isOpenTasks -> {
                                        scope.launch {
                                            navigator.navigateTo(
                                                ListDetailPaneScaffoldRole.Detail,
                                                OpenTaskAccountSettingsPane(account.id),
                                            )
                                        }
                                    }
                                    else -> {
                                        Logger.w("App") { "Unhandled account click: ${account.accountType}" }
                                    }
                                }
                            },
                            onAddAccountClick = onAddAccountClick,
                            onSettingsClick = { destination ->
                                scope.launch {
                                    navigator.navigateTo(
                                        ListDetailPaneScaffoldRole.Detail,
                                        destination,
                                    )
                                }
                            },
                            onProCardClick = {
                                when (val card = settings.proCard) {
                                    is ProCardState.TasksOrgAccount -> {
                                        scope.launch {
                                            navigator.navigateTo(
                                                ListDetailPaneScaffoldRole.Detail,
                                                TasksAccountSettingsPane(card.account.uuid!!),
                                            )
                                        }
                                    }
                                    is ProCardState.Upgrade -> {
                                        onUpgradeClick(AnalyticsEvents.SOURCE_SETTINGS)
                                    }
                                    is ProCardState.Subscribed -> {
                                        onSubscribedClick()
                                    }
                                    is ProCardState.SignIn -> {
                                        onSignInClick(AnalyticsEvents.SOURCE_SETTINGS)
                                    }
                                }
                            },
                        )
                    }
                }
            }
        },
        detailPane = {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surface,
            ) {
                when (selectedContent) {
                    is org.tasks.compose.settings.SettingsDestination.HelpAndFeedback -> {
                        HelpAndFeedbackDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.McpServer -> {
                        org.tasks.compose.settings.McpServerDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.Notifications -> {
                        NotificationsDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.TaskDefaults -> {
                        TaskDefaultsDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                            onSignIn = onAddAccountClick,
                            onSubscribe = onUpgradeClick,
                            onAddAccount = onAddAccountClick,
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.LookAndFeel -> {
                        LookAndFeelDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                            onSubscribe = { onUpgradeClick(AnalyticsEvents.SOURCE_THEMES) },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.NavigationDrawer -> {
                        NavigationDrawerDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                            onCustomizeDrawer = {
                                scope.launch {
                                    navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, org.tasks.compose.settings.SettingsDestination.DrawerCustomization)
                                }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.DrawerCustomization -> {
                        org.tasks.compose.settings.DrawerCustomizationDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.WorksWith -> {
                        WorksWithDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                            onPricingClick = { onCloudUpgradeClick("works_with") },
                            onSignInClick = { onSignInClick("works_with") },
                            onMcpSettingsClick = {
                                scope.launch {
                                    navigator.navigateTo(
                                        ListDetailPaneScaffoldRole.Detail,
                                        org.tasks.compose.settings.SettingsDestination.McpServer,
                                    )
                                }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.Debug -> {
                        org.tasks.compose.settings.DebugSettingsDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.Backups -> {
                        org.tasks.compose.settings.BackupsDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                            onOpenTrashList = onOpenTrashList,
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.TaskList -> {
                        org.tasks.compose.settings.TaskListOptionsDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.TaskEdit -> {
                        org.tasks.compose.settings.TaskEditOptionsDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                            onCustomizeClick = {
                                scope.launch {
                                    navigator.navigateTo(
                                        ListDetailPaneScaffoldRole.Detail,
                                        org.tasks.compose.settings.SettingsDestination.EditScreenCustomize,
                                    )
                                }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.EditScreenCustomize -> {
                        org.tasks.compose.settings.EditScreenCustomizationDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination.DateAndTime -> {
                        DateAndTimeDetail(
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is org.tasks.compose.settings.SettingsDestination -> {
                        Scaffold(
                            topBar = {
                                TopAppBar(
                                    title = {
                                        Text(stringResource(selectedContent.titleRes))
                                    },
                                    navigationIcon = {
                                        IconButton(
                                            onClick = {
                                                scope.launch { navigator.navigateBack() }
                                            }
                                        ) {
                                            SymbolIcon(
                                                name = TasksIcons.ARROW_BACK,
                                                contentDescription = stringResource(Res.string.back),
                                            )
                                        }
                                    },
                                )
                            },
                        ) { padding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(padding),
                                contentAlignment = androidx.compose.ui.Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(Res.string.not_available_desktop),
                                    style = MaterialTheme.typography.headlineLarge,
                                )
                            }
                        }
                    }
                    is LocalAccountSettingsPane -> {
                        LocalAccountSettingsDetail(
                            pane = selectedContent,
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                            onPurchase = onMigrateToCloud,
                            onSignIn = { onSignInClick(AnalyticsEvents.SOURCE_SETTINGS) },
                        )
                    }
                    is TasksAccountSettingsPane -> {
                        TasksAccountSettingsDetail(
                            pane = selectedContent,
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                            onAddAccountClick = onAddAccountClick,
                            onModifySubscription = { onUpgradeClick("account_settings") },
                            onSubscribe = { onCloudUpgradeClick("account_settings") },
                        )
                    }
                    is CaldavAccountSettingsPane -> {
                        CaldavAccountSettingsDetail(
                            pane = selectedContent,
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is EtebaseAccountSettingsPane -> {
                        EtebaseAccountSettingsDetail(
                            pane = selectedContent,
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is GoogleTasksAccountSettingsPane -> {
                        GoogleTasksAccountSettingsDetail(
                            pane = selectedContent,
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is MicrosoftAccountSettingsPane -> {
                        MicrosoftAccountSettingsDetail(
                            pane = selectedContent,
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    is OpenTaskAccountSettingsPane -> {
                        OpenTaskAccountSettingsDetail(
                            pane = selectedContent,
                            onNavigateBack = {
                                scope.launch { navigator.navigateBack() }
                            },
                        )
                    }
                    null -> {}
                }
            }
        },
    )
    }
}

private fun <T> MutableList<T>.replaceAllWith(item: T) {
    Snapshot.withMutableSnapshot {
        clear()
        add(item)
    }
}

private data class SnoozeRequest(val taskId: Long, val picking: Boolean = false)

@Composable
private fun SnoozeRequests() {
    val taskRequests = koinInject<TaskRequests>()
    val alarmService = koinInject<AlarmService>()
    val appPreferences = koinInject<AppPreferences>()
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf<SnoozeRequest?>(null) }
    var datePrefs by remember { mutableStateOf(DatePickerPreferences()) }
    LaunchedEffect(taskRequests) {
        taskRequests.snoozeRequests.collect { taskId ->
            try {
                snapshotFlow { request }.first { it == null }
                request = SnoozeRequest(taskId)
            } catch (e: CancellationException) {
                taskRequests.snooze(taskId)
                throw e
            }
            datePrefs = guarded(
                tag = "App",
                what = "Failed to read date picker preferences",
                fallback = datePrefs,
                warnOnly = true,
            ) {
                appPreferences.datePickerPreferences()
            }
        }
    }
    DisposableEffect(taskRequests) {
        onDispose {
            request?.let { taskRequests.snooze(it.taskId) }
        }
    }
    val current = request ?: return
    fun snooze(timestamp: Long) {
        request = null
        scope.launch(NonCancellable) {
            guarded(
                tag = "App",
                what = "Failed to snooze ${current.taskId}",
                fallback = Unit,
                onFailure = { taskRequests.snooze(current.taskId) },
            ) {
                alarmService.snooze(timestamp, listOf(current.taskId))
            }
        }
    }
    if (current.picking) {
        val (initialDay, initialTime) = remember(current) {
            alarmToSelection(currentTimeMillis() + SNOOZE_PICKER_OFFSET)
        }
        DueDatePickerSheet(
            initialDay = initialDay,
            initialTime = initialTime,
            is24Hour = org.tasks.time.is24HourFormat(),
            showNoDate = false,
            showNoTime = false,
            times = datePrefs.quickPickTimes,
            onSelected = { day, time ->
                val timestamp = alarmFromSelection(day, time)
                if (timestamp > 0) snooze(timestamp) else request = null
            },
            onDismiss = { request = null },
        )
    } else {
        SnoozeDialog(
            visible = true,
            loadTimes = { appPreferences.datePickerPreferences().quickPickTimes },
            is24Hour = org.tasks.time.is24HourFormat(),
            onSelected = { snooze(it) },
            onPickDateTime = { request = current.copy(picking = true) },
            onDismiss = { request = null },
        )
    }
}

/**
 * Adds [key] without ever leaving two equal keys on the stack.
 *
 * Navigation 3 uses the key as the content key for both the saveable state holder and the
 * ViewModel store, so a duplicate shares - and on pop destroys - the state of the entry it
 * duplicates. An existing entry is moved to the top instead, which keeps its state intact.
 */
private fun MutableList<NavKey>.push(key: NavKey) {
    if (lastOrNull() == key) return
    Snapshot.withMutableSnapshot {
        remove(key)
        add(key)
    }
}

private suspend fun startupFilter(
    tasksPreferences: TasksPreferences,
    filterCodec: FilterPreferenceCodec,
): Filter {
    val stored = if (tasksPreferences.get(TasksPreferences.openLastViewedList, true)) {
        tasksPreferences.get(TasksPreferences.lastViewedList, "")
    } else {
        tasksPreferences.get(TasksPreferences.defaultOpenFilter, "")
    }
    return filterCodec.decode(stored.takeIf { it.isNotBlank() }) ?: MyTasksFilter.create()
}

private val OnboardingScreen.destination: NavKey
    get() = when (this) {
        OnboardingScreen.CLOUD_ONBOARDING -> SubscriptionOnboardingDestination
        OnboardingScreen.WELCOME -> WelcomeDestination
        OnboardingScreen.HOME -> TaskListDestination
    }
