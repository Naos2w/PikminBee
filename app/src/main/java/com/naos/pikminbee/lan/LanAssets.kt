package com.naos.pikminbee.lan

import android.content.res.AssetManager
import org.json.JSONObject

/** The packaged browser is served from a fixed list of local assets. */
internal class LanAssets(private val assets: AssetManager) {
    fun reply(request: LanRequest): LanReply? {
        if (request.method != "GET") return null
        val path = request.path
        files[path]?.let { (name, contentType) ->
            return runCatching {
                LanReply(200, assets.open("lan/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }, contentType)
            }.getOrElse { missing("缺少控制頁面") }
        }
        if (!flagPath.matches(path)) return null
        return runCatching {
            LanReply(200, "", "image/png", binaryBody = assets.open("lan$path").use { it.readBytes() })
        }.getOrElse { missing("國旗圖片不存在") }
    }

    private fun missing(message: String) = LanReply(404, JSONObject().put("error", message).toString())

    companion object {
        private const val JS = "application/javascript; charset=utf-8"
        private const val CSS = "text/css; charset=utf-8"
        private val flagPath = Regex("/flags/[a-z]{2}\\.png")
        private val files = mapOf(
            "/" to ("index.html" to "text/html; charset=utf-8"),
            "/controller.js" to ("controller.js" to JS),
            "/controller.css" to ("controller.css" to CSS),
            "/bright-dark-palette.json" to ("bright-dark-palette.json" to "application/json; charset=utf-8"),
            "/map-ui-policy.mjs" to ("map-ui-policy.mjs" to JS),
            "/coordinate-format.mjs" to ("coordinate-format.mjs" to JS),
            "/saved-library.mjs" to ("saved-library.mjs" to JS),
            "/vendor/maplibre-gl.mjs" to ("vendor/maplibre-gl/maplibre-gl.mjs" to JS),
            "/vendor/maplibre-gl-worker.mjs" to ("vendor/maplibre-gl/maplibre-gl-worker.mjs" to JS),
            "/vendor/maplibre-gl.css" to ("vendor/maplibre-gl/maplibre-gl.css" to CSS),
        )
    }
}
