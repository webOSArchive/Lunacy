package org.webosarchive.lunacy.shell

import android.app.Activity
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import org.webosarchive.lunacy.card.AppWindow

/**
 * Where one screen's notifications are: banners, dashboards and popup alerts in its status bar
 * and the drop-down under it (the TouchPad's), or in the area along its bottom (the Pre3's,
 * [NotificationArea]) on a phone held upright. Each screen decides from its own shape: the
 * shell, and each spun-out card (SpunOut's CardActivity), which can face another way from the
 * shell or run with no shell at all. On a turn they move between the two, dashboards, alerts
 * and the banner queue alike, and a dashboard takes the boxes of where it now is
 * (AppWindow.placeDashboard).
 *
 * [area] is null on a tablet: its notifications are always the TouchPad's. [make] builds the
 * [Notifications] over the surfaces chosen, with the screen's own reactions to them.
 */
class NotificationPlacement(
    private val activity: Activity,
    private val bar: StatusBar,
    private val barMenu: DashboardMenu,
    private val barPopups: PopupLayer,
    val area: NotificationArea?,
    private val iconOf: (AppWindow) -> Bitmap?,
    private val alertHeight: (AppWindow) -> Int,
    private val make: (BannerSurface, DashboardHost, AlertHost) -> Notifications,
) {
    /** Whether the notifications are in [area] now: a phone held upright. */
    var atBottom = wanted()
        private set
    var notifications: Notifications = build()
        private set

    /**
     * A phone held upright has the Pre3's notifications along the bottom; turned on its side
     * it is short, so they go to the bar as on a tablet (a delta: the Pre3 kept them at the
     * bottom; codepoet, 2026-10-16; Docs/luna-deltas.md B12).
     */
    fun wanted() = area != null && activity.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE

    private fun build(): Notifications {
        val a = area?.takeIf { atBottom }
        return make(a ?: bar, a ?: barMenu, a ?: barPopups)
    }

    /**
     * The notifications where the screen's shape now wants them: after a turn, moved between
     * the area and the bar, [before] first (the screen closes what is open over them). False
     * when they were there already.
     */
    fun place(before: () -> Unit = {}): Boolean {
        val bottom = wanted()
        if (bottom == atBottom) return false
        before()
        val old = notifications
        val dashboards = old.dashboards
        val alerts = old.popups.windows
        val banners = old.handOverBanners()
        dashboards.forEach { old.removeDashboard(it) }
        alerts.forEach { old.popups.remove(it) }
        (if (atBottom) area!! as BannerSurface else bar).let { it.banner = null; it.redrawBanner() }
        atBottom = bottom
        notifications = build()
        give(dashboards, alerts, banners)
        bar.post { (dashboards + alerts).forEach { it.rescale() } }
        return true
    }

    /** Dashboards, alerts and banners from notifications this screen's replaced (a turn, a reshell), given to the current ones. */
    fun give(dashboards: List<AppWindow>, alerts: List<AppWindow>, banners: List<Banner>) {
        dashboards.forEach { notifications.addDashboard(it, iconOf(it)) }
        alerts.forEach { notifications.popups.show(it, alertHeight(it)) }
        notifications.takeBanners(banners)
    }

    companion object {
        /**
         * A phone's area along the bottom of [screen]. [positive], the rest of the screen,
         * gives way to it: its bottom margin is the area's height (the negative space).
         */
        fun area(activity: Activity, luna: Luna, screen: FrameLayout, positive: View, onDismiss: (AppWindow) -> Unit): NotificationArea =
            NotificationArea(activity, luna, onDismiss).also { a ->
                screen.addView(a, FrameLayout.LayoutParams(MATCH_PARENT, 0).apply { gravity = android.view.Gravity.BOTTOM })
                a.onSpace = { px ->
                    (positive.layoutParams as FrameLayout.LayoutParams).let { lp -> if (lp.bottomMargin != px) { lp.bottomMargin = px; positive.layoutParams = lp } }
                }
                a.edgeTarget = positive
            }
    }
}
