package org.tasks.mcp

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.tasks.analytics.Analytics
import org.tasks.preferences.TasksPreferences
import org.tasks.security.KeyStoreEncryption

/**
 * Android host for the shared MCP server (SPEC-phone-mcp). Two deltas over the
 * desktop [BaseMcpServerController]:
 *
 * 1. The listener binds all interfaces (the tailnet is the perimeter and the
 *    bearer token is the boundary — O2), with DNS-rebinding protection off:
 *    loopback Host semantics do not apply to a phone address.
 * 2. Toggling the server also drives [McpServerService], the `specialUse`
 *    foreground service that keeps the process (and the socket) warm (D2/D4).
 *    The server itself stays owned by this singleton so the settings UI keeps
 *    one source of truth for state; the service contributes the FGS status.
 */
class AndroidMcpServerController(
    private val context: Context,
    private val preferences: TasksPreferences,
    encryption: KeyStoreEncryption,
    api: DatabaseTasksApi,
    filters: DatabaseFiltersApi,
    settings: DatabaseSettingsSyncApi,
    analytics: Analytics,
    private val scope: CoroutineScope,
    requests: org.tasks.TaskRequests,
    selection: org.tasks.selection.SelectedTaskStore,
) : BaseMcpServerController(
    preferences = preferences,
    encryption = encryption,
    api = api,
    filters = filters,
    settings = settings,
    analytics = analytics,
    scope = scope,
    requests = requests,
    selection = selection,
) {
    override val bindHost: String get() = McpHttpServer.ALL_HOSTS

    override val dnsRebindingProtection: Boolean get() = false

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        if (enabled) {
            McpServerService.start(context)
            promptBatteryExemptionOnce()
        } else {
            McpServerService.stop(context)
        }
    }

    /**
     * Doze/wifi policy on some OEM skins still starves a listening socket; the
     * exemption intent fixes that outright. Prompted at most once per install
     * (the toggle path runs with the app visible, so the settings dialog is a
     * legal foreground start).
     */
    @SuppressLint("BatteryLife")
    private fun promptBatteryExemptionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return
        if (powerManager.isIgnoringBatteryOptimizations(context.packageName)) return
        scope.launch {
            try {
                if (preferences.get(TasksPreferences.mcpServerBatteryPrompted, false)) return@launch
                preferences.set(TasksPreferences.mcpServerBatteryPrompted, true)
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        .setData(Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (e: Exception) {
                Logger.w(tag = TAG) { "Battery exemption prompt unavailable: ${e.message}" }
            }
        }
    }

    private companion object {
        const val TAG = "McpServer"
    }
}
