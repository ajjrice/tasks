package org.tasks.mcp

/**
 * The server core (including this controller's logic) moved to
 * `jvmCommonMain` as [BaseMcpServerController] so Android can host the same
 * MCP server (SPEC-phone-mcp D1). This alias keeps the desktop name valid; new
 * code should reference `BaseMcpServerController` directly.
 */
typealias DesktopMcpServerController = BaseMcpServerController
