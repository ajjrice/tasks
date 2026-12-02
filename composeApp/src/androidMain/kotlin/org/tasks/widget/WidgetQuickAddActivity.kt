package org.tasks.widget

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.koin.android.ext.android.inject
import org.koin.compose.KoinContext
import org.koin.compose.koinInject
import org.tasks.data.TaskSaver
import org.tasks.data.dao.TaskDao
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.GoogleTaskDao
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.data.getOrCreateDefaultListFilter
import org.tasks.filters.CaldavFilter
import org.tasks.filters.Filter
import org.tasks.filters.FilterPreferenceCodec
import org.tasks.kmp.org.tasks.themes.ColorProvider.BLUE_500
import org.tasks.preferences.AppPreferences
import org.tasks.preferences.TasksPreferences
import org.tasks.themes.BaseTheme
import org.tasks.themes.TasksTheme
import org.jetbrains.compose.resources.stringResource
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.save
import tasks.kmp.generated.resources.ws_quick_add_hint

/**
 * Widget quick-add (SPEC-android-widgets.md W2+): the "+" on the widget opens a
 * single focused text field floating over the home screen instead of opening the
 * app. RemoteViews has no EditText text callback (Android 12's stateful APIs only
 * cover CheckBox/Switch/RadioButton), so the capture can never happen inside the
 * widget itself — this is the closest achievable shape: Enter saves the task into
 * the widget's own list, the widget re-renders in place, the launcher never
 * leaves the screen. Complex fields stay editable via the task row afterwards.
 *
 * Save mirrors the editor's new-task path (TaskEditViewModel.saveIfNeeded):
 * createNew + list assignment honouring addTasksToTop, then taskSaver.save for
 * the afterSave side effects (list refresh, notifications).
 */
class WidgetQuickAddActivity : ComponentActivity() {

    private var widgetId = -1

    private val taskDao: TaskDao by inject()
    private val caldavDao: CaldavDao by inject()
    private val googleTaskDao: GoogleTaskDao by inject()
    private val taskSaver: TaskSaver by inject()
    private val appPreferences: AppPreferences by inject()
    private val tasksPreferences: TasksPreferences by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent.getIntExtra(EXTRA_WIDGET, -1)
        if (widgetId < 0) {
            finish()
            return
        }
        // Edge-to-edge + imePadding(): the exact IME height arrives as a window
        // inset that Compose pads the bar with. ADJUST_PAN under-panned on the FP5
        // (translucent windows compute the pan from the pre-keyboard layout), and
        // ADJUST_RESIZE is ignored outright on Android 15+ edge-to-edge windows.
        enableEdgeToEdge()
        // ADJUST_NOTHING: without an explicit mode the window defaults to PAN, and the
        // pan animation raced imePadding — the bar appeared above its final spot and
        // dropped when the IME inset (or first touch) re-laid it out. Padding alone
        // keeps the window still and the bar flush above the keyboard from frame one.
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE,
        )
        setContent {
            KoinContext {
                val tasksPreferences = koinInject<TasksPreferences>()
                val seededTheme = remember {
                    runBlocking { tasksPreferences.get(TasksPreferences.theme, BaseTheme.DEFAULT) }
                }
                val seededColor = remember {
                    runBlocking { tasksPreferences.get(TasksPreferences.themeColor, BLUE_500) }
                }
                val theme by remember {
                    tasksPreferences.flow(TasksPreferences.theme, BaseTheme.DEFAULT)
                }.collectAsState(initial = seededTheme)
                val color by remember {
                    tasksPreferences.flow(TasksPreferences.themeColor, BLUE_500)
                }.collectAsState(initial = seededColor)
                TasksTheme(theme = theme, primary = color) {
                    val codec = koinInject<FilterPreferenceCodec>()
                    val filter = remember {
                        runBlocking {
                            val stored = WidgetPreferences(tasksPreferences, widgetId).filterId
                            codec.decode(stored)
                                ?: codec.decode(tasksPreferences.get(TasksPreferences.defaultList, ""))
                        }
                    }
                    QuickAddBar(
                        onSubmit = { text ->
                            saveQuickAdd(text, filter)
                            finish()
                        },
                        onDismiss = { finish() },
                    )
                }
            }
        }
    }

    /** Create the task in the widget's list, then re-render the widget in place. */
    private fun saveQuickAdd(title: String, filter: Filter?) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) {
            return
        }
        lifecycleScope.launch(NonCancellable) {
            val list = filter as? CaldavFilter
                ?: caldavDao.getOrCreateDefaultListFilter(tasksPreferences.get(TasksPreferences.defaultList, ""))
            val addToTop = appPreferences.taskDefaults().addTasksToTop
            val task = Task(title = trimmed)
            taskDao.inTransaction {
                taskDao.createNew(task)
                if (list.isGoogleTasks) {
                    googleTaskDao.insertAndShift(
                        task = task,
                        caldavTask = CaldavTask(task = task.id, calendar = list.uuid, remoteId = null),
                        top = addToTop,
                    )
                } else {
                    caldavDao.insert(
                        task = task,
                        caldavTask = CaldavTask(task = task.id, calendar = list.uuid),
                        addToTop = addToTop,
                    )
                }
            }
            taskSaver.save(task, null)
            Logger.d(tag = TAG) { "quick-add widgetId=$widgetId taskId=${task.id} list=${list.title}" }
            TasksWidget.renderAndUpdate(applicationContext, widgetId)
        }
    }

    companion object {
        const val EXTRA_WIDGET = "extra_widget"
        private const val TAG = "WidgetQuickAdd"
    }
}

/**
 * Full-screen tap-through dismiss layer with a single focused input row styled
 * like a widget row. Enter saves; tapping the scrim dismisses. Empty title
 * dismisses without creating anything.
 */
@Composable
private fun QuickAddBar(
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var value by remember { mutableStateOf(TextFieldValue("")) }
    // Same retry pattern as SubtaskTitleField: a translucent window's first
    // focus attempts can be dropped while the window animates in.
    LaunchedEffect(Unit) {
        repeat(5) {
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
            withFrameNanos { }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
            .clickable(onClick = onDismiss),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .imePadding()
                .padding(12.dp)
                .background(
                    MaterialTheme.colorScheme.surface,
                    RoundedCornerShape(16.dp),
                )
                .clickable(onClick = {})
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 17.sp,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { onSubmit(value.text) },
                ),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.text.isEmpty()) {
                            Text(
                                stringResource(Res.string.ws_quick_add_hint),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 17.sp,
                            )
                        }
                        innerTextField()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp)
                    .focusRequester(focusRequester),
            )
            TextButton(onClick = { onSubmit(value.text) }) {
                Text(stringResource(Res.string.save))
            }
        }
    }
}
