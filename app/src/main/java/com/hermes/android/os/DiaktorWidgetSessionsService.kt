package com.hermes.android.os

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.hermes.android.R

/**
 * Backs the scrollable recent-sessions [android.widget.ListView] inside [DiaktorLauncherWidget].
 *
 * Reads only sanitized, non-sensitive session metadata (session id, profile name, truncated title)
 * from widget preferences and fills per-row click intents targeting [DiaktorLaunchIntents.ACTION_OPEN_SESSION].
 */
class DiaktorWidgetSessionsService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        DiaktorWidgetSessionsFactory(applicationContext)
}

internal class DiaktorWidgetSessionsFactory(
    private val context: Context,
) : RemoteViewsService.RemoteViewsFactory {

    @Volatile
    private var items: List<DiaktorLauncherWidget.WidgetSessionItem> = emptyList()

    override fun onCreate() {
        items = DiaktorLauncherWidget.loadRecentSessions(context)
    }

    override fun onDataSetChanged() {
        items = DiaktorLauncherWidget.loadRecentSessions(context)
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews? {
        val snapshot = items
        if (position !in snapshot.indices) return null
        return DiaktorLauncherWidget.buildSessionRowRemoteViews(context, snapshot[position])
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long {
        val snapshot = items
        if (position !in snapshot.indices) return position.toLong()
        return snapshot[position].sessionId.hashCode().toLong()
    }

    override fun hasStableIds(): Boolean = true
}
