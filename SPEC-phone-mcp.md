# SPEC: MCP server on Android (phone-direct agent access)

Status: APPROVED & IMPLEMENTED — Alex ratified all four O-questions 2026-12-11 ("go all four"). FP5 live-verified same day: enable -> FGS notification -> bearer boundary (401/200) -> `mcporter call tasks-phone` full read of 547 tasks in 0.65s. Boot-resume check pending next phone reboot.
Owner: hephaestus · 2026-12-11

## Problem & goal

Live coaching requires the agent to read (and soon write) the task list with
zero lag. Today MCP exists only on desktop (`desktopMain/mcp`). The phone holds
the freshest view. Goal: **the same MCP server, always listening on the FP5**,
reachable over the tailnet, so `mcporter`/Ariadne can query the phone directly.

Non-goals: push sync changes, desktop changes, upstream-ability polish (v1 is
ours; upstreaming later).

## Existing assets (why this is a port, not a rewrite)

- `commonMain/mcp/`: `McpToolCatalog.kt` (tool definitions + JSON schemas),
  `AccessMode.kt`, `McpServerController.kt` — protocol logic already platform-neutral.
- `desktopMain/mcp/`: `McpHttpServer.kt` (Ktor CIO — pure Kotlin, Android-compatible),
  `DesktopMcpServerController.kt` (startup/port/singleton), `Tools.kt`,
  `Database*Api.kt` (task/filter/settings bridges over SQLDelight DAOs).
- Settings plumbing (`mcp_server_token`, `mcp_server_enabled`,
  `mcp_server_access_mode`, `mcp_server_enabled_tools`) is preference-backed
  and platform-agnostic.

## Design

### D1. Move server core to `jvmCommonMain` (or commonMain+jvmCommonMain split)
`McpHttpServer.kt` + `Tools.kt` + `Database*Api.kt` have no desktop-only deps
except `AppDirectories`/`AppLauncher`-style injections, which are already
interfaces. Desktop and Android both consume; desktop keeps its singleton-port
logic unchanged.

### D2. Android host: foreground service, always listening
`McpServerService : Service` with `foregroundServiceType`:
- **O1: FGS type.** Candidates: `specialUse` (needs Play-store justification —
  irrelevant for our fdroid/self-built APK) vs `dataSync` (time-limited by
  policy since A15 — wrong shape for always-on). Recommendation: `specialUse`.
- Started at boot (`BOOT_COMPLETED`) when the user toggle is on.
- Started/stopped by the settings toggle (immediate effect).
- Persistent notification ("MCP server listening on :8808") — required by FGS,
  doubles as honest status.
- Battery optimization exemption prompt on first enable (Xiaomi/Samsung etc.
  still need it; FP5 stock is mild but Doze wifi rules vary).

### D3. Network binding & security
- Bind `0.0.0.0:8808` (same port as desktop; same singleton guard).
- Bearer token auth (same store, shown in settings with copy button).
- **O2: interface restriction.** v1 recommendation: no interface pinning —
  token is the boundary; tailnet is the deployment. Optionally add "allow
  Wi-Fi-LAN too" later; off-by-default LAN exposure note in settings UI.
- HTTP not HTTPS on v1 (tailnet-private; same posture as Radicale :5232).

### D4. Lifecycle & wake behaviour
- FGS keeps the process warm → socket accepts even during Doze (passive listen;
  no wakelock needed for TCP accept; coaching traffic itself wakes the app).
- Crash resilience: `START_STICKY` + boot receiver.
- Screen-off long waits: acceptable that the *first* request after deep sleep
  takes ~1–2 s (socket already bound, process warm). This is not the timeout
  cliff Alex flagged — the cliff was "server not started because app not open".

### D5. Concurrency & data access
Desktop tools run on its dispatcher; Android must route DAO calls through the
app's existing IO dispatcher. Writes from the agent flow through the same
`TaskSaver` path as UI writes → dirty-stamping + sync happen as if the user
typed them (this is a feature: agent edits sync outward automatically).

### D6. Tool parity
v1 ships the full desktop catalog (`list_tasks` incl. `order:"display"`,
filters, settings lanes, etc.) — all common logic already proven on desktop.
Refusals that reference desktop-only concepts ("open_task" → phone: open in
foreground app; harmless, map to local navigation).

## Testing

- Instrumented-free approach: `:composeApp:desktopTest`-style tests over
  `jvmCommonMain` server (already exist) + new Android instrumentation smoke:
  start service via adb, `curl` localhost:8808 handshake.
- Manual: FP5 install → toggle → boot FP5 → `curl tailscale-ip:8808` →
  `list_tasks` returns live rows.

## Rollout

1. D1 refactor (no behaviour change on desktop; full suites green).
2. Android service + manifest + settings UI row (reuse `McpServerDetail`).
3. FP5 install (integration APK), enable, tailnet verify.
4. Wire mcporter to a second server entry: `tasks-phone`.

## O-questions for Alex

- **O1**: FGS type `specialUse` (recommended, fdroid reality) — ratify?
- **O2**: No interface pinning in v1, token-only (recommended) — ratify?
- **O3**: Default port 8808 (same as desktop; they never run the same server
  twice on one device, but mcporter needs two entries) — ratify?
- **O4**: Read-write by default when enabled (matches desktop `access_mode`;
  read-only toggle exists) — ratify?
