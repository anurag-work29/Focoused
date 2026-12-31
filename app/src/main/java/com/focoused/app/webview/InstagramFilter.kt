package com.focoused.app.webview

import android.content.Context
import com.focoused.app.security.InstagramRoutes
import org.json.JSONArray
import org.json.JSONObject

internal class InstagramFilter(context: Context) {
    private val options = JSONObject()
        .put("hosts", JSONArray(InstagramRoutes.instagramHosts.toList()))
        .put("homePath", InstagramRoutes.homePath)
        .put("reelsPath", InstagramRoutes.reelsPath)
        .put("authenticationPath", InstagramRoutes.authenticationPath)
        .put("inbox", InstagramRoutes.inbox)
        .toString()
    private val source = context.assets.open("instagram-filter.js").bufferedReader().use { it.readText() }

    fun script(active: Boolean) = "($source)($options, $active);"

    fun setActiveScript(active: Boolean) = "document[Symbol.for('com.focoused.app.filter')]?.($active);"
}
