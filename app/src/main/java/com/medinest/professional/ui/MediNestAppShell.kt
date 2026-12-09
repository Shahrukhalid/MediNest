package com.medinest.professional.ui

import androidx.annotation.StringRes
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.medinest.professional.feature.patients.PatientDirectoryScreen
import com.medinest.professional.feature.patients.PatientFormScreen
import com.medinest.professional.feature.patients.PatientProfileScreen
import com.medinest.professional.feature.consultation.ConsultationScreen
import com.medinest.professional.feature.prescription.CatalogScreen
import com.medinest.professional.feature.documents.DocumentViewerScreen
import com.medinest.professional.feature.documents.LabReportScreen
import com.medinest.professional.feature.calendar.AppointmentEditorScreen
import com.medinest.professional.feature.calendar.CalendarScreen
import com.medinest.professional.feature.analytics.ClinicAnalyticsScreen
import com.medinest.professional.feature.ai.AiSettingsScreen
import com.medinest.professional.feature.ai.AssistantScreen
import com.medinest.professional.feature.analytics.PatientTrendsScreen
import com.medinest.professional.feature.prescription.PrescriptionScreen
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.filled.List
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.GradientBackground
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.feature.dashboard.DashboardActions
import com.medinest.professional.feature.dashboard.DashboardScreen
import com.medinest.professional.feature.settings.SettingsScreen
import com.medinest.professional.feature.staff.ClinicSettingsScreen
import com.medinest.professional.feature.staff.StaffScreen
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Session

enum class TopLevelDestination(val route: String, @StringRes val label: Int, val icon: ImageVector) {
    DASHBOARD("dashboard", R.string.nav_dashboard, Icons.Filled.Home),
    PATIENTS("patients", R.string.nav_patients, Icons.Filled.Person),
    CALENDAR("calendar", R.string.nav_calendar, Icons.Filled.DateRange),
    ANALYTICS("analytics", R.string.nav_analytics, Icons.Filled.Star),
    MORE("more", R.string.nav_more, Icons.Filled.Settings),
}

private const val CLINIC_ROUTE = "clinic"
private const val CATALOG_ROUTE = "catalog"
private const val PATIENT_NEW = "patients/new"
private const val STAFF_ROUTE = "staff"

private const val AI_SETTINGS_ROUTE = "ai-settings"
private const val REFERENCE_ROUTE = "reference"
private const val BACKUP_ROUTE = "backup"
private const val AUDIT_ROUTE = "audit-log"
private const val ARCHIVED_ROUTE = "archived-patients"
private const val INFO_ROUTE = "info/{page}"

@Composable
fun MediNestAppShell(session: Session) {
    val cloudAuto = androidx.hilt.navigation.compose.hiltViewModel<com.medinest.professional.feature.security.CloudAutoSyncViewModel>()
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { cloudAuto.onBackground() }
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val current = backStack?.destination
    val reduced = MediNestTheme.reducedMotion
    val workspace by androidx.hilt.navigation.compose.hiltViewModel<MainViewModel>().workspaceMode.collectAsState()

    val linked by com.medinest.professional.core.data.DeepLinks.pendingPatient.collectAsState()
    androidx.compose.runtime.LaunchedEffect(linked) {
        linked?.let { id -> com.medinest.professional.core.data.DeepLinks.pendingPatient.value = null; nav.navigate("patient/$id") }
    }
    val linkedAppt by com.medinest.professional.core.data.DeepLinks.pendingAppointment.collectAsState()
    androidx.compose.runtime.LaunchedEffect(linkedAppt) {
        linkedAppt?.let { id -> com.medinest.professional.core.data.DeepLinks.pendingAppointment.value = null; nav.navigate("appointment/$id") }
    }
    // Quick log asked for from the widget: go to the Health tab, which opens it.
    val quickLogAsked by com.medinest.professional.feature.analytics.QuickLogRequest.open.collectAsState()
    androidx.compose.runtime.LaunchedEffect(quickLogAsked, workspace) {
        if (quickLogAsked && workspace == com.medinest.professional.core.model.WorkspaceMode.FAMILY) nav.navigateTopLevel(TopLevelDestination.ANALYTICS)
    }
    var dialOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var assistOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val topLevel = TopLevelDestination.entries.indexOfFirst { d -> current?.hierarchy?.any { it.route == d.route } == true }
    // Personal & family mode calls patients "Family".
    val tabs = TopLevelDestination.entries.map { d ->
        val personal = workspace == com.medinest.professional.core.model.WorkspaceMode.FAMILY
        val label = when {
            d == TopLevelDestination.PATIENTS && workspace == com.medinest.professional.core.model.WorkspaceMode.FAMILY -> R.string.nav_family
            d == TopLevelDestination.ANALYTICS && personal -> R.string.nav_health
            else -> d.label
        }
        com.medinest.professional.core.designsystem.component.TabItem(stringResource(label), d.icon)
    }
    val createActions = buildList {
        if (session.has(Permission.EDIT_PATIENT_DEMOGRAPHICS)) add(com.medinest.professional.core.designsystem.component.SpeedDialAction(stringResource(if (workspace == com.medinest.professional.core.model.WorkspaceMode.FAMILY) R.string.qa_add_member else R.string.dial_new_patient), Icons.Filled.Person) { dialOpen = false; nav.navigate(PATIENT_NEW) })
        add(com.medinest.professional.core.designsystem.component.SpeedDialAction(stringResource(if (workspace == com.medinest.professional.core.model.WorkspaceMode.FAMILY) R.string.qa_log_visit else R.string.dial_new_consult), Icons.Filled.Edit) { dialOpen = false; nav.navigateTopLevel(TopLevelDestination.PATIENTS) })
        if (workspace == com.medinest.professional.core.model.WorkspaceMode.FAMILY) add(com.medinest.professional.core.designsystem.component.SpeedDialAction(stringResource(R.string.quick_log), Icons.Filled.Favorite) {
            dialOpen = false
            com.medinest.professional.feature.analytics.QuickLogRequest.open.value = true
            nav.navigateTopLevel(TopLevelDestination.ANALYTICS)
        })
        add(com.medinest.professional.core.designsystem.component.SpeedDialAction(stringResource(R.string.dial_book), Icons.Filled.DateRange) { dialOpen = false; nav.navigateTopLevel(TopLevelDestination.CALENDAR) })
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.medinest.professional.core.designsystem.theme.LocalPersonalMode provides (workspace == com.medinest.professional.core.model.WorkspaceMode.FAMILY),
    ) {
    GradientBackground {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                com.medinest.professional.core.designsystem.component.GlassTabBar(
                    items = tabs,
                    selected = topLevel,
                    onSelect = { i -> dialOpen = false; nav.navigateTopLevel(TopLevelDestination.entries[i]) },
                    modifier = Modifier.navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                )
            },
        ) { padding ->
            NavHost(
                navController = nav,
                startDestination = TopLevelDestination.DASHBOARD.route,
                // Leaves a dock above the tab bar for the floating Doctor AI and create buttons, so they never cover content.
                modifier = Modifier.padding(padding).padding(bottom = if (session.has(Permission.USE_AI) || topLevel in 0..2) 72.dp else 0.dp)
                    // Content fades out over its last 28 dp instead of ending at a hard edge above the dock.
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val fade = 28.dp.toPx()
                        drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fade, endY = size.height),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                        )
                    },
                // Pages slide in from the side they come from, with a slight depth change, and slide back on Back.
                enterTransition = { if (reduced) fadeIn(snapSpec()) else androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.spring(0.85f, androidx.compose.animation.core.Spring.StiffnessMediumLow)) { it / 4 } + fadeIn(androidx.compose.animation.core.tween(260)) + androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(320), initialScale = 0.96f) },
                exitTransition = { if (reduced) fadeOut(snapSpec()) else androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(260)) { -it / 6 } + fadeOut(androidx.compose.animation.core.tween(200)) },
                popEnterTransition = { if (reduced) fadeIn(snapSpec()) else androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.spring(0.85f, androidx.compose.animation.core.Spring.StiffnessMediumLow)) { -it / 4 } + fadeIn(androidx.compose.animation.core.tween(260)) },
                popExitTransition = { if (reduced) fadeOut(snapSpec()) else androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(260)) { it / 3 } + fadeOut(androidx.compose.animation.core.tween(200)) + androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(260), targetScale = 0.96f) },
            ) {
                composable(TopLevelDestination.DASHBOARD.route) {
                    DashboardScreen(
                        DashboardActions(
                            openPatients = {
                                if (session.has(Permission.EDIT_PATIENT_DEMOGRAPHICS)) nav.navigate(PATIENT_NEW)
                                else nav.navigateTopLevel(TopLevelDestination.PATIENTS)
                            },
                            openCalendar = { nav.navigateTopLevel(TopLevelDestination.CALENDAR) },
                            openConsultation = { nav.navigateTopLevel(TopLevelDestination.PATIENTS) },
                            openAssistant = { nav.navigate("assistant") },
                            openPatient = { id -> nav.navigate("patient/$id") },
                            openAiSettings = { nav.navigate(AI_SETTINGS_ROUTE) },
                            openSettings = { nav.navigateTopLevel(TopLevelDestination.MORE) },
                            openClinicReport = { nav.navigate("report/daily") },
                            openNearby = { nav.navigate("nearby") },
                            showClinicQueue = workspace == com.medinest.professional.core.model.WorkspaceMode.CLINIC,
                            family = workspace == com.medinest.professional.core.model.WorkspaceMode.FAMILY,
                            searchPatients = { nav.navigateTopLevel(TopLevelDestination.PATIENTS) },
                            openChildCare = { nav.navigate("child-care") },
                            openClinicQueue = { nav.navigate("clinic-queue") },
                            doctorName = session.displayName,
                        ),
                    )
                }
                composable(TopLevelDestination.MORE.route) {
                    SettingsScreen(
                        session = session,
                        openClinic = { nav.navigate(CLINIC_ROUTE) },
                        openStaff = { nav.navigate(STAFF_ROUTE) },
                        openCatalog = { nav.navigate(CATALOG_ROUTE) },
                        openAiSettings = { nav.navigate(AI_SETTINGS_ROUTE) },
                        openReference = { nav.navigate(REFERENCE_ROUTE) },
                        openBackup = { nav.navigate(BACKUP_ROUTE) },
                        openAudit = { nav.navigate(AUDIT_ROUTE) },
                        openArchived = { nav.navigate(ARCHIVED_ROUTE) },
                        openInfo = { page -> nav.navigate("info/$page") },
                    )
                }
                composable(TopLevelDestination.PATIENTS.route) {
                    PatientDirectoryScreen(
                        openPatient = { id -> nav.navigate("patient/$id") },
                        registerPatient = { nav.navigate(PATIENT_NEW) },
                        showAllergyBadges = session.has(Permission.VIEW_CLINICAL_NOTES),
                    )
                }
                composable(PATIENT_NEW) {
                    PatientFormScreen(
                        onSaved = { id -> nav.navigate("patient/$id") { popUpTo(PATIENT_NEW) { inclusive = true } } },
                        onCancel = { nav.popBackStack() },
                    )
                }
                composable("patient/{patientId}", arguments = listOf(navArgument("patientId") { type = NavType.StringType })) {
                    PatientProfileScreen(
                        onEdit = { id -> nav.navigate("patient/$id/edit") },
                        openEncounter = { id -> nav.navigate("encounter/$id") },
                        openPrescription = { id -> nav.navigate("prescription/$id") },
                        openDocument = { id -> nav.navigate("document/$id") },
                        openLab = { id -> nav.navigate("lab/$id") },
                        bookAppointment = { pid -> nav.navigate("appointments/new?patientId=$pid") },
                        openAppointment = { id -> nav.navigate("appointment/$id") },
                        openTrends = { id -> nav.navigate("patient/$id/trends") },
                        openAssistant = { id -> nav.navigate("assistant?patientId=$id") },
                        openDailyReport = { id -> nav.navigate("report/daily?patientId=$id") },
                        openEmergency = { id -> nav.navigate("patient/$id/emergency") },
                    )
                }
                composable(TopLevelDestination.ANALYTICS.route) {
                    // Personal and family use: each member's health trends and medicines, not clinic statistics.
                    if (workspace != com.medinest.professional.core.model.WorkspaceMode.FAMILY) ClinicAnalyticsScreen()
                    else com.medinest.professional.feature.analytics.FamilyHealthScreen()
                }
                composable("patient/{patientId}/trends", arguments = listOf(navArgument("patientId") { type = NavType.StringType })) { PatientTrendsScreen() }
                composable("patient/{patientId}/emergency", arguments = listOf(navArgument("patientId") { type = NavType.StringType })) { com.medinest.professional.feature.patients.EmergencyCardScreen() }
                composable(TopLevelDestination.CALENDAR.route) {
                    CalendarScreen(
                        openAppointment = { id -> nav.navigate("appointment/$id") },
                        newAppointment = { d -> nav.navigate("appointments/new?date=$d") },
                    )
                }
                composable(
                    "appointments/new?patientId={patientId}&date={date}",
                    arguments = listOf(
                        navArgument("patientId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("date") { type = NavType.StringType; nullable = true; defaultValue = null },
                    ),
                ) { AppointmentEditorScreen(onDone = { nav.popBackStack() }) }
                composable("appointment/{appointmentId}", arguments = listOf(navArgument("appointmentId") { type = NavType.StringType })) {
                    AppointmentEditorScreen(onDone = { nav.popBackStack() })
                }
                composable("document/{documentId}", arguments = listOf(navArgument("documentId") { type = NavType.StringType })) {
                    DocumentViewerScreen(openLab = { id -> nav.navigate("lab/$id") })
                }
                composable("lab/{reportId}", arguments = listOf(navArgument("reportId") { type = NavType.StringType })) {
                    LabReportScreen(openDocument = { id -> nav.navigate("document/$id") })
                }
                composable("encounter/{encounterId}", arguments = listOf(navArgument("encounterId") { type = NavType.StringType })) {
                    ConsultationScreen(openPrescription = { id -> nav.navigate("prescription/$id") })
                }
                composable("prescription/{prescriptionId}", arguments = listOf(navArgument("prescriptionId") { type = NavType.StringType })) {
                    PrescriptionScreen()
                }
                composable(CATALOG_ROUTE) {
                    CatalogScreen()
                }
                composable("patient/{patientId}/edit", arguments = listOf(navArgument("patientId") { type = NavType.StringType })) {
                    PatientFormScreen(onSaved = { nav.popBackStack() }, onCancel = { nav.popBackStack() })
                }
                composable(CLINIC_ROUTE) { ClinicSettingsScreen() }
                if (session.has(Permission.MANAGE_STAFF)) composable(STAFF_ROUTE) { StaffScreen() }
                composable(
                    "assistant?patientId={patientId}&action={action}",
                    arguments = listOf(
                        navArgument("patientId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("action") { type = NavType.StringType; nullable = true; defaultValue = null },
                    ),
                ) { AssistantScreen(openAiSettings = { nav.navigate(AI_SETTINGS_ROUTE) }, openOffline = { nav.navigate("ai-offline") }) }
                composable(AI_SETTINGS_ROUTE) { com.medinest.professional.feature.ai.AiHubScreen(openProvider = { id -> nav.navigate("ai-provider/$id") }, openOffline = { nav.navigate("ai-offline") }) }
                composable("ai-offline") { com.medinest.professional.feature.ai.OfflineModelScreen() }
                composable("ai-provider/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                    val pid = e.arguments?.getString("id")
                    if (pid == com.medinest.professional.core.model.AiProviders.CLINIC_GATEWAY) AiSettingsScreen()
                    else if (pid == com.medinest.professional.core.model.AiProviders.ON_DEVICE) com.medinest.professional.feature.ai.OfflineModelScreen()
                    else com.medinest.professional.feature.ai.ByokProviderScreen()
                }
                composable(BACKUP_ROUTE) { com.medinest.professional.feature.security.BackupScreen() }
                composable(AUDIT_ROUTE) { com.medinest.professional.feature.security.AuditLogScreen() }
                composable(ARCHIVED_ROUTE) { com.medinest.professional.feature.patients.ArchivedPatientsScreen() }
                composable(INFO_ROUTE, arguments = listOf(navArgument("page") { type = NavType.StringType })) { e ->
                    com.medinest.professional.feature.settings.InfoScreen(e.arguments?.getString("page").orEmpty())
                }
                composable("report/daily?patientId={patientId}", arguments = listOf(navArgument("patientId") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                    com.medinest.professional.feature.reports.DailyReportScreen()
                }
                composable("nearby") { com.medinest.professional.feature.nearby.NearbyScreen() }
                composable("child-care") { com.medinest.professional.feature.care.ChildCareScreen(openNearby = { nav.navigate("nearby") }) }
                composable("clinic-queue") {
                    com.medinest.professional.feature.care.ClinicQueueScreen(
                        openPatient = { nav.navigate("patient/$it") },
                        openLab = { nav.navigate("lab/$it") },
                    )
                }
                composable(REFERENCE_ROUTE) { com.medinest.professional.feature.reference.ReferenceScreen() }
            }
        }
        val route = current?.route.orEmpty()
        val onPatient = route.startsWith("patient/{patientId}")
        val patientId = if (onPatient) backStack?.arguments?.getString("patientId") else null
        if (session.has(Permission.USE_AI) && !route.startsWith("assistant") && !dialOpen) {
            fun ask(action: com.medinest.professional.core.model.QuickAction?) = nav.navigate(
                "assistant?patientId=${patientId.orEmpty()}&action=${action?.name.orEmpty()}",
            )
            val prompts = if (patientId != null) listOf(
                com.medinest.professional.core.designsystem.component.AssistPrompt(stringResource(R.string.assist_summary), Icons.Filled.List) { ask(com.medinest.professional.core.model.QuickAction.SUMMARY) },
                com.medinest.professional.core.designsystem.component.AssistPrompt(stringResource(R.string.assist_labs), Icons.Filled.Star) { ask(com.medinest.professional.core.model.QuickAction.LABS) },
                com.medinest.professional.core.designsystem.component.AssistPrompt(stringResource(R.string.assist_visit), Icons.Filled.Edit) { ask(com.medinest.professional.core.model.QuickAction.VISIT) },
                com.medinest.professional.core.designsystem.component.AssistPrompt(stringResource(R.string.assist_chat_patient), Icons.Filled.Person) { ask(null) },
            ) else listOf(
                com.medinest.professional.core.designsystem.component.AssistPrompt(stringResource(R.string.assist_new_chat), Icons.Filled.Star) { ask(null) },
                com.medinest.professional.core.designsystem.component.AssistPrompt(stringResource(R.string.assist_find_patient), Icons.Filled.Person) { nav.navigateTopLevel(TopLevelDestination.PATIENTS) },
                com.medinest.professional.core.designsystem.component.AssistPrompt(stringResource(R.string.assist_today), Icons.Filled.DateRange) { nav.navigateTopLevel(TopLevelDestination.CALENDAR) },
                com.medinest.professional.core.designsystem.component.AssistPrompt(stringResource(R.string.assist_nearby), Icons.Filled.Home) { nav.navigate("nearby") },
            )
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().navigationBarsPadding()) {
                com.medinest.professional.core.designsystem.component.AssistBubble(
                    name = stringResource(R.string.assist_name),
                    disclaimer = stringResource(R.string.assist_disclaimer),
                    prompts = prompts,
                    expanded = assistOpen,
                    onExpandedChange = { assistOpen = it },
                    bottomInset = 74.dp,
                )
            }
        }
        val showDial = topLevel in 0..2
        com.medinest.professional.core.designsystem.component.MenuScrim(dialOpen && showDial) { dialOpen = false }
        androidx.compose.animation.AnimatedVisibility(
            showDial,
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).navigationBarsPadding().padding(end = 18.dp, bottom = 84.dp),
            enter = if (reduced) fadeIn(snapSpec()) else androidx.compose.animation.scaleIn() + fadeIn(),
            exit = if (reduced) fadeOut(snapSpec()) else androidx.compose.animation.scaleOut() + fadeOut(),
        ) {
            com.medinest.professional.core.designsystem.component.SpeedDial(dialOpen, { assistOpen = false; dialOpen = !dialOpen }, createActions)
        }
    }
    }
}

/**
 * Bottom-bar navigation. Home is the start destination, so "save and restore state" would simply bring back the
 * page the user was on (for example AI settings) and Home appeared to do nothing; Home therefore always returns to
 * the Home page itself. Re-tapping the current tab also returns to that tab's first page.
 */
private fun NavHostController.navigateTopLevel(dest: TopLevelDestination) {
    val currentRoute = currentBackStackEntry?.destination?.route
    if (dest.route == graph.findStartDestination().route) {
        if (!popBackStack(dest.route, inclusive = false)) navigate(dest.route) { launchSingleTop = true }
        return
    }
    if (currentRoute == dest.route) return
    // The tab is already open underneath the current page (e.g. a patient opened from Patients): go back to it.
    if (popBackStack(dest.route, inclusive = false)) return
    navigate(dest.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}


private fun snapSpec() = androidx.compose.animation.core.snap<Float>()
