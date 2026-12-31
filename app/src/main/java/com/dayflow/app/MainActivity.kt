package com.dayflow.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.dayflow.app.data.DataLimits
import com.dayflow.app.domain.*
import com.dayflow.app.ui.*
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collectLatest
import java.time.LocalDate

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: DayFlowViewModel = hiltViewModel()
            val language by vm.language.collectAsStateWithLifecycle()
            val theme by vm.theme.collectAsStateWithLifecycle()
            val dark = when (theme) {
                AppTheme.DARK -> true
                AppTheme.LIGHT -> false
                AppTheme.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            DayFlowTheme(language, theme) {
                val surface = MaterialTheme.colorScheme.surface.toArgb()
                SideEffect {
                    window.statusBarColor = surface
                    window.navigationBarColor = surface
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.isAppearanceLightStatusBars = !dark
                    controller.isAppearanceLightNavigationBars = !dark
                }
                DayFlowApp(vm, language, theme)
            }
        }
    }

    @Composable
    private fun DayFlowApp(vm: DayFlowViewModel, language: AppLanguage, theme: AppTheme) {
        val nav = rememberNavController()
        val tasks by vm.tasks.collectAsStateWithLifecycle()
        val categories by vm.categories.collectAsStateWithLifecycle()
        val busy by vm.busy.collectAsStateWithLifecycle()
        val current by nav.currentBackStackEntryAsState()
        val route = current?.destination?.route
        fun closeAuxiliary() {
            if (nav.currentDestination?.route in setOf("settings", "history")) nav.popBackStack()
        }
        fun openAuxiliary(destination: String) {
            if (nav.currentDestination?.route == destination) return
            closeAuxiliary()
            nav.navigate(destination) { launchSingleTop = true }
        }
        val editor = route?.startsWith("edit/") == true
        val snackbars = remember { SnackbarHostState() }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) vm.permissionDenied()
        }
        val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            uri?.let { vm.backup(it) }
        }
        var encryptUri by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
        var restoreUri by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
        val encrypted = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
            encryptUri = it
        }
        encryptUri?.let { uri ->
            PasswordDialog(language, true, { encryptUri = null }) { password ->
                encryptUri = null
                vm.backup(uri, requireNotNull(password))
            }
        }
        restoreUri?.let { uri ->
            PasswordDialog(language, false, { restoreUri = null }) { password ->
                restoreUri = null
                vm.restore(uri, password)
            }
        }
        val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            restoreUri = uri
        }
        LaunchedEffect(vm, language) {
            vm.messages.collectLatest { message ->
                val label = when (message) {
                    UiMessage.SAVED -> tr(language, "تم الحفظ", "Saved")
                    UiMessage.DELETED -> tr(language, "تم الحذف", "Deleted")
                    UiMessage.RESTORED -> tr(language, "تم التراجع", "Action undone")
                    UiMessage.BACKED_UP -> tr(language, "تم حفظ النسخة الاحتياطية", "Backup saved")
                    UiMessage.IMPORTED -> tr(language, "تم استعادة البيانات", "Data restored")
                    UiMessage.BACKUP_LIMIT -> tr(language, "تجاوزت البيانات حد النسخ الاحتياطي. لم يتم التصدير.", "Backup limit exceeded. Nothing was exported.")
                    UiMessage.ERROR -> tr(language, "تعذّر إتمام العملية. تحقق من البيانات أو الملف وحاول مجدداً.", "Could not complete the operation. Check the data or file and retry.")
                    UiMessage.REMINDER_PERMISSION -> tr(language, "الإشعارات معطلة. يمكنك تفعيلها من إعدادات الهاتف.", "Notifications are disabled. Enable them in device settings.")
                    UiMessage.REMINDER_LIMIT -> tr(language,
                        "الحد الأقصى ${DataLimits.MAX_PENDING_REMINDERS} تذكير نشط. أوقف بعض التذكيرات أو اختر نسخة أصغر.",
                        "Limit: ${DataLimits.MAX_PENDING_REMINDERS} active reminders. Disable some reminders or choose a smaller backup.")
                }
                snackbars.showSnackbar(label)
            }
        }
        val tabs = listOf(
            Triple("counter", tr(language, "العداد", "Timer"), Icons.Filled.Timer),
            Triple("tasks", tr(language, "المهام", "Tasks"), Icons.Filled.CheckCircle),
            Triple("calendar", tr(language, "التقويم", "Calendar"), Icons.Filled.DateRange),
            Triple("statistics", tr(language, "الإحصاء", "Statistics"), Icons.Filled.BarChart),

        )
        fun openEditor(day: Long, id: String = "") {
            nav.navigate("edit/$day?id=$id") { launchSingleTop = true }
        }
        fun requestReminderPermission() {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbars) },
            topBar = {
                if (!editor) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("DayFlow", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary)
                    IconButton(onClick = { openAuxiliary("history") },
                        modifier = Modifier.testTag("history")) {
                        Icon(Icons.Filled.Notifications, tr(language, "سجل الإشعارات", "Notification history"))
                    }
                    IconButton(onClick = { openAuxiliary("settings") },
                        modifier = Modifier.testTag("tab-settings")) {
                        Icon(Icons.Filled.Settings, tr(language, "الإعدادات", "Settings"), Modifier.size(21.dp))
                    }
                }
            },
            bottomBar = {
                if (!editor) Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    BottomBanner()
                    NavigationBar {
                    tabs.forEach { (destination, label, icon) ->
                        NavigationBarItem(
                            selected = route == destination,
                            modifier = Modifier.testTag("tab-$destination"),
                            onClick = {
                                closeAuxiliary()
                                nav.navigate(destination) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(icon, contentDescription = null) },
                            label = { Text(label, maxLines = 1) }
                        )
                    }
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                NavHost(navController = nav, startDestination = "counter", modifier = Modifier.weight(1f)) {
                    composable("counter") { CounterScreen(vm, language) }
                    composable("history") { HistoryScreen(vm, language) }
                    composable("tasks") {
                        HomeScreen(
                            tasks, categories, language,
                            onAdd = { openEditor(LocalDate.now().toEpochDay()) },
                            onEdit = { openEditor(it.task.startDate, it.task.id) },
                            onDelete = vm::delete,
                            onStatus = vm::changeStatus
                        )
                    }
                    composable("calendar") {
                        CalendarScreen(tasks, categories, language,
                            onEdit = { openEditor(it.task.startDate, it.task.id) },
                            onAdd = { openEditor(it) })
                    }
                    composable("statistics") { StatisticsScreen(tasks, language) }
                    composable("settings") {
                        SettingsScreen(language, theme, categories,
                            onLanguage = vm::setLanguage, onTheme = vm::setTheme,
                            onSaveCategory = vm::saveCategory, onDeleteCategory = vm::deleteCategory,
                            onEncryptedBackup = { encrypted.launch("DayFlow-${LocalDate.now()}.dfb") },
                            onBackup = { backup.launch("DayFlow-${LocalDate.now()}.json") },
                            onRestore = { restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                        )
                    }
                    composable(
                        "edit/{day}?id={id}",
                        arguments = listOf(
                            navArgument("day") { type = NavType.LongType },
                            navArgument("id") { type = NavType.StringType; defaultValue = "" }
                        )
                    ) { entry ->
                        val day = entry.arguments?.getLong("day") ?: LocalDate.now().toEpochDay()
                        val id = entry.arguments?.getString("id").orEmpty()
                        val item = tasks.firstOrNull { it.task.id == id }
                        if (id.isNotEmpty() && item == null) {
                            Column(Modifier.fillMaxSize().padding(24.dp)) {
                                Text(tr(language, "المهمة غير متاحة", "Task unavailable"))
                                TextButton(onClick = { nav.popBackStack() }) { Text(tr(language, "رجوع", "Back")) }
                            }
                        } else {
                            TaskEditor(item, day, categories, language, busy = busy,
                                onSave = { edited ->
                                    if (!vm.busy.value) {
                                        vm.save(edited) {
                                            if (nav.currentDestination?.route?.startsWith("edit/") == true) nav.popBackStack()
                                            if (edited.task.reminderAt != null) requestReminderPermission()
                                        }
                                    }
                                },
                                onCancel = { nav.popBackStack() })
                        }
                    }
                }
            }
        }
    }
}
