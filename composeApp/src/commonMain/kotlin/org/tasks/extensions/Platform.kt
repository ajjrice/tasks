package org.tasks.extensions

/**
 * Whether this build runs on a desktop platform (Windows, macOS or Linux).
 *
 * Used to select the pull-to-refresh trigger for the task list: the desktop
 * disables the [androidx.compose.material3.pulltorefresh.PullToRefreshBox]'s own
 * pull path, which misbehaves with wheel and trackpad input (it triggers on
 * incidental top-edge residuals from normal scrolling); manual sync is the
 * desktop trigger (the refresh button in the top bar).
 */
expect val isDesktop: Boolean

/**
 * Whether this build runs on Android. Used to drop the touch
 * pull-to-refresh box from the task list: the top-bar refresh button spins
 * while sync runs and is the single sync surface (matching desktop). iOS
 * keeps the box's native touch path for now.
 */
expect val isAndroid: Boolean
