package org.tasks.extensions

/**
 * Whether this build runs on a desktop platform (Windows, macOS or Linux).
 *
 * Used to select the pull-to-refresh trigger for the task list: the desktop
 * disables the [androidx.compose.material3.pulltorefresh.PullToRefreshBox]'s own
 * pull path, which misbehaves with wheel and trackpad input (it triggers on
 * incidental top-edge residuals from normal scrolling); manual sync is the
 * desktop trigger (the refresh button in the top bar). Android and iOS keep the
 * box's native touch path.
 */
expect val isDesktop: Boolean
