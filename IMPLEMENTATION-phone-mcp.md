# Implementation report — SPEC-phone-mcp

Status: **implemented, builds + suites green; device verification pending (FP5).**
Branch: `integration` @ `2bc18e4cab` (commits `38c150c541` D1, `2bc18e4cab` D2–D5).
Date: 2026-12-11.

## What was built

### D1 — server core → `jvmCommonMain` (`38c150c541`)
- Moved (git-detected renames, zero content change unless noted):
  `McpHttpServer`, `Tools`, `Models`, `Schema`, `Projection`, `DatabaseTasksApi`,
  `DatabaseFiltersApi`, `DatabaseSettingsSyncApi`, `ActivityLog`, `ClientRecipes`
  → `composeApp/src/jvmCommonMain/kotlin/org/tasks/mcp/`.
- **Deviation from spec text:** `DesktopMcpServerController` also moved, renamed
  `BaseMcpServerController` — its lifecycle/preference/token logic is exactly the
  Android host's needed base; a desktopMain copy would have been duplicated
  logic. A `typealias DesktopMcpServerController = BaseMcpServerController`
  stays in desktopMain, so no desktop call-site churn (desktopTest green).
- `McpHttpServer` gained `host: String = LOOPBACK` and
  `dnsRebindingProtection: Boolean = true` constructor params + `ALL_HOSTS`
  constant; desktop behaviour unchanged by default.
- The API data graph (`apiDao`, `ApiQueryEngine`, `ApiTaskFactory`, `ListManager`,
  `ApiWriter`, `Database*Api` singletons) moved `DesktopModule` → `CommonModule`
  (jvmCommonMain) so both platforms share one registration.
- `jvmCommonMain` is wired into both `androidMain` and `desktopMain` source-set
  hierarchy; Ktor + Room runtime deps moved accordingly in `build.gradle.kts`.

### D2–D5 — Android host (`2bc18e4cab`)
- **`AndroidMcpServerController`** (androidMain): extends the base; overrides
  `bindHost = 0.0.0.0`, `dnsRebindingProtection = false` (D3/O2 — token is the
  boundary); `setEnabled` additionally starts/stops `McpServerService`;
  first-enable battery-optimization exemption prompt guarded by the new
  `mcpServerBatteryPrompted` pref (D2, fires once per install).
- **`McpServerService`** (D2/D4): `specialUse` FGS (notification id 9102,
  channel `mcp_server`, low importance, silent, text "Listening on :8808"),
  `START_STICKY`, awaits `UpgradeState` before `initialize()` (boot can beat
  DB migrations), self-stops when prefs say disabled.
- **Boot resume:** existing composeApp `SystemEventReceiver` (Receivers.kt) —
  `BOOT_COMPLETED`/`MY_PACKAGE_REPLACED` arms call
  `McpServerService.startIfEnabled` (reads the toggle off the main thread via
  the suspend pref, so a DataStore-cold read can't false-negative at boot).
- **Cold start:** `TasksApplication` initializes the controller after
  `UpgradeState.awaitReady` and (re)starts the FGS when enabled.
- **DI (D5):** `AndroidModule` registers the controller with a dedicated
  `SupervisorJob + Dispatchers.IO` scope (DAO calls ride the IO dispatcher);
  `Analytics` mapped to `Reporting` (same as desktop). `McpServerController`
  interface binding feeds the existing `McpServerDetail` settings pane — no UI
  code changed.
- **Flavor gate (D3 note):** `supportsMcpServer = true` on **fdroid only**;
  googleplay stays false (no Play FGS-policy exposure). Manifest: service
  declaration with `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` justification +
  `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.

## Verification evidence (headless, 2026-12-11)
- `:composeApp:compileKotlinDesktop` — BUILD SUCCESSFUL.
- `:composeApp:compileFdroidDebugKotlin` — BUILD SUCCESSFUL (`/tmp/mcp-compile-fdroid.log`).
- `:composeApp:desktopTest` + `:kmp:jvmTest` — executed, BUILD SUCCESSFUL, zero
  failures (`/tmp/mcp-tests.log`); `:composeApp:testFdroidDebugUnitTest` is
  NO-SOURCE (composeApp has no android unit-test sources — by design).
- `:composeApp:assembleFdroidRelease` — BUILD SUCCESSFUL; fresh
  `composeApp/build/outputs/apk/fdroid/release/composeApp-fdroid-release.apk`
  (57 MB, 2026-12-11 18:21).

## Known limitations / follow-ups (v1 by spec, not defects)
- Settings snippets still show `http://127.0.0.1:8808` (desktop-shaped). On the
  phone the user must substitute the tailnet IP in the client config. Candidate
  polish: substitute the device's tailscale address in `withConnection`.
- HTTP not HTTPS (spec: tailnet-private posture).
- Endpoint after deep sleep may take ~1–2 s (spec-accepted).
- Instrumented smoke (`adb` service start + localhost handshake) not added —
  spec lists manual FP5 verification instead.

## FP5 test script (for Alex)
1. Install the APK above; settings → MCP server → enable.
2. Confirm persistent notification "MCP server · Listening on :8808"; battery
   exemption dialog appears once.
3. From the desktop: `curl -H "Authorization: Bearer <token>" http://<phone-tailscale-ip>:8808/mcp` (or mcporter `tasks-phone` entry) → `list_tasks` rows.
4. Reboot the phone (keep app closed) → repeat step 3.
5. Toggle off → notification disappears, port closes.
