package com.project.atlas.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.project.atlas.MainActivity
import com.project.atlas.R

open class SearchWidgetProvider : AppWidgetProvider() {

    protected open fun layoutResId(): Int = R.layout.widget_search

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_FOCUS_SEARCH, true)
        }
        val pi = PendingIntent.getActivity(
            context,
            layoutResId(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        for (id in appWidgetIds) {
            val views = RemoteViews(context.packageName, layoutResId())
            views.setOnClickPendingIntent(R.id.widgetSearchRoot, pi)
            appWidgetManager.updateAppWidget(id, views)
        }
    }

    companion object {
        const val EXTRA_FOCUS_SEARCH = "extra_focus_search"
    }
}
