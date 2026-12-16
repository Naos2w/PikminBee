package com.naos.pikminbee.lan

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/** Contract checks run locally with Gradle; no device, APK or GitHub Actions required. */
class LanHttpPolicyTest {
    private val address = "192.168.1.77:8765"
    private val get = mapOf("host" to address)
    private val post = get + mapOf(
        "origin" to "http://$address",
        "content-type" to "application/json; charset=utf-8",
        "content-length" to "22",
    )

    @Test fun allowsLocalBrowserGetAndAuthenticatedJsonPostHeaders() {
        assertNull(LanHttpPolicy.rejectRequest("GET", address, get))
        assertNull(LanHttpPolicy.rejectRequest("POST", address, post))
    }

    @Test fun rejectsWrongOrMissingHostAndCrossOriginPost() {
        assertEquals(403, LanHttpPolicy.rejectRequest("GET", address, emptyMap()))
        assertEquals(403, LanHttpPolicy.rejectRequest("GET", address, get + ("host" to "evil.com")))
        assertEquals(403, LanHttpPolicy.rejectRequest("POST", address,
            post + ("origin" to "http://evil.com")))
        assertEquals(403, LanHttpPolicy.rejectRequest("POST", address,
            post - "origin"))
    }

    @Test fun refusesTransferEncodingAndInvalidBodyLengths() {
        assertEquals(400, LanHttpPolicy.rejectRequest("POST", address,
            post + ("transfer-encoding" to "chunked")))
        assertEquals(413, LanHttpPolicy.rejectRequest("POST", address,
            post + ("content-length" to "999999")))
        assertEquals(413, LanHttpPolicy.rejectRequest("POST", address,
            post + ("content-length" to "0")))
        assertEquals(400, LanHttpPolicy.rejectRequest("POST", address,
            post + ("content-length" to "-1")))
    }

    @Test fun malformedContentLengthNeverBecomesAnAbsentHeader() {
        for (invalid in listOf("", "+1", "-0", "1,1", "1 2", "abc", "１")) {
            assertEquals(invalid, 400, LanHttpPolicy.rejectRequest("GET", address,
                get + ("content-length" to invalid)))
            assertEquals(invalid, 400, LanHttpPolicy.rejectRequest("POST", address,
                post + ("content-length" to invalid)))
        }
        for (method in listOf("GET", "POST")) {
            assertEquals(413, LanHttpPolicy.rejectRequest(method, address,
                post + ("content-length" to "2147483648")))
        }
    }

    @Test fun getRequestsCannotCarryBodiesAndPostRequiresExplicitLength() {
        assertNull(LanHttpPolicy.rejectRequest("GET", address, get + ("content-length" to "0")))
        assertEquals(400, LanHttpPolicy.rejectRequest("GET", address, get + ("content-length" to "1")))
        assertEquals(413, LanHttpPolicy.rejectRequest("POST", address, post - "content-length"))
        assertNull(LanHttpPolicy.rejectRequest("POST", address,
            post + ("content-length" to LanHttpPolicy.MAX_BODY_BYTES.toString())))
    }

    @Test fun acceptsJsonOnlyForWrites() {
        assertEquals(415, LanHttpPolicy.rejectRequest("POST", address,
            post + ("content-type" to "text/plain")))
        assertEquals(415, LanHttpPolicy.rejectRequest("POST", address,
            post - "content-type"))
    }

    @Test fun cspAllowsLocalExecutableCodeButNoCdn() {
        val policy = LanHttpPolicy.CONTENT_SECURITY_POLICY
        assertTrue(policy.contains("script-src 'self'"))
        assertTrue(policy.contains("object-src 'none'"))
        assertTrue(policy.contains("frame-ancestors 'none'"))
        assertFalse(policy.contains("unpkg.com"))
        assertFalse(policy.contains("script-src 'unsafe-inline'"))
        // MapLibre 6.18.x requires same-origin/Blob images and a worker URL.
        assertTrue(policy.contains("img-src 'self' data: blob:"))
        assertTrue(policy.contains("worker-src 'self' blob:"))
        assertTrue(policy.contains("connect-src 'self' https://tiles.openfreemap.org"))
    }

    @Test fun physicalLocationSharingDoesNotLookUpExternalTimeZoneOrExposeItInState() {
        val source = sequenceOf(File("src/main/java/com/naos/pikminbee"),
            File("app/src/main/java/com/naos/pikminbee"))
            .firstOrNull { it.isDirectory } ?: error("Missing application source")
        val controller = File(source, "lan/LanController.kt").readText()
        val lookup = File(source, "data/PlaceLookup.kt").readText()
        // The obsolete physical-coordinate lookup entry point and response
        // fields must not return; selected-place lookup is a separate feature.
        assertFalse(controller.contains("zoneForVerifiedPhysical"))
        assertFalse(controller.contains("verifiedTimeZoneReference"))
        assertFalse(controller.contains("realTimeZoneId"))
        assertFalse(controller.contains("realTimeZoneExpiresAtMillis"))
        assertFalse(lookup.contains("zoneForVerifiedPhysical"))
        val physicalFixHandler = controller.substringAfter("private fun acceptRealLocation(")
            .substringBefore("private fun walking(")
        assertTrue(physicalFixHandler.contains("physicalSnapshot = LanPhysicalSnapshot"))
        assertFalse(physicalFixHandler.contains("placeLookup"))
        assertTrue(lookup.contains("suspend fun suggest(point: Coordinate)"))
    }

    @Test fun binaryFlagReplyPreservesPngBytes() {
        val directory = sequenceOf(File("src/main/assets/lan"), File("app/src/main/assets/lan"))
            .firstOrNull { it.isDirectory } ?: error("Missing LAN assets")
        for (name in listOf("tw", "jp", "us", "gb", "np", "xk")) {
            val png = File(directory, "flags/$name.png").readBytes()
            assertArrayEquals(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10), png.copyOf(8))
            val reply = LanReply(200, "", "image/png", binaryBody = png)
            assertArrayEquals(png, reply.payloadBytes())
            assertEquals("image/png", reply.contentType)
        }
        assertArrayEquals("正常文字".toByteArray(Charsets.UTF_8), LanReply(200, "正常文字").payloadBytes())
    }

    @Test fun browserBundlesTheExactReviewedMaplibreAssetsLocally() {
        val directory = sequenceOf(
            File("src/main/assets/lan"),
            File("app/src/main/assets/lan"),
        ).firstOrNull { it.isDirectory }
            ?: throw AssertionError("Missing PikminBee LAN asset directory")

        val html = File(directory, "index.html").readText(Charsets.UTF_8)
        val client = File(directory, "controller.js").readText(Charsets.UTF_8)
        assertTrue(html.contains("href=\"/vendor/maplibre-gl.css\""))
        assertTrue(client.contains("import(\"/vendor/maplibre-gl.mjs\")"))
        assertTrue(client.contains("maplibre.setWorkerUrl(\"/vendor/maplibre-gl-worker.mjs\")"))
        assertFalse(html.contains("unpkg.com"))
        assertFalse(client.contains("unpkg.com"))

        val vendor = File(directory, "vendor/maplibre-gl")
        assertTrue(File(vendor, "LICENSE.txt").readText().contains(
            "Copyright (c) 2023, MapLibre contributors"))
        val js = File(vendor, "maplibre-gl.mjs")
        val css = File(vendor, "maplibre-gl.css")
        val worker = File(vendor, "maplibre-gl-worker.mjs")
        assertTrue(js.length() > 1_000_000L)
        assertTrue(css.length() > 40_000L)
        assertTrue("Exact-version MapLibre worker must be packaged", worker.length() > 400_000L)
        assertEquals(
            "1e0a68844041aec6621a10d4725c9970c3b19cf7e1605d98b01dbc993e1058b2",
            sha256(js),
        )
        assertEquals(
            "a90798a1953017790e590f7e1bd35ff103a8a4263972cb47290b78adf86f8c20",
            sha256(css),
        )
        assertEquals(
            "c8998a2616612ebc7afc3a6f83e31ad1c5f6187550a018b4fd0561779c33015b",
            sha256(worker),
        )
    }

    @Test fun browserRequiresPreviewAndExplicitStartAndPairedAuth() {
        val directory = sequenceOf(
            File("src/main/assets/lan"),
            File("app/src/main/assets/lan"),
        ).firstOrNull { it.isDirectory } ?: error("Missing LAN assets")
        val html = File(directory, "index.html").readText(Charsets.UTF_8)
        val js = File(directory, "controller.js").readText(Charsets.UTF_8)
        val css = File(directory, "controller.css").readText(Charsets.UTF_8)
        assertTrue(html.contains("href=\"/controller.css\""))
        assertTrue(html.contains("id=\"plan\""))
        assertTrue(html.contains("id=\"start\""))
        assertTrue(html.contains("id=\"set-origin\""))
        assertTrue(html.contains("id=\"mode-settings\""))
        assertTrue(html.contains("id=\"show-saved\""))
        assertTrue(html.contains("id=\"saved-dialog\""))
        assertFalse(html.contains("id=\"mode-flowers\""))
        assertFalse(html.contains("id=\"flower-catalogue\""))
        assertFalse(html.contains("id=\"flower-search\""))
        assertFalse(js.contains("/api/flowers/nearby"))
        assertFalse(js.contains("/api/flowers/add"))
        assertFalse(js.contains("/api/flowers/optimise"))
        assertTrue(js.contains("/api/saved/place/rename"))
        assertTrue(js.contains("/api/saved/place/delete"))
        assertTrue(js.contains("/api/saved/place/lookup"))
        assertTrue(js.contains("/api/saved/place/lookup/status"))
        assertTrue(js.contains("/api/saved/place/add"))
        assertTrue(js.contains("/api/saved/place/enrich"))
        assertTrue(html.contains("id=\"saved-add-button\""))
        assertTrue(html.contains("id=\"saved-enrich-button\""))
        assertTrue(html.contains("id=\"saved-new-name\""))
        assertTrue(html.contains("id=\"web-appearance\""))
        assertTrue(html.contains("網站介面主題"))
        assertTrue(html.contains("id=\"app-version\""))
        assertTrue(js.contains("latest.appVersionDisplay"))
        assertFalse(html.contains("id=\"theme-settings\""))
        assertFalse(html.contains("value=\"liberty\""))
        assertFalse(html.contains("value=\"positron\""))
        assertTrue(js.contains("return BRIGHT_STYLE_URL"))
        assertTrue(js.contains("/bright-dark-palette.json"))
        assertTrue(js.contains("originalBrightPaint"))
        assertTrue(js.contains("document.documentElement.dataset.webTheme"))
        assertTrue(js.contains("chooseWebAppearance()"))
        assertTrue(js.contains("countryFlag(place.countryCode)"))
        assertTrue(js.contains("countryFlagPath(countryCode)"))
        assertTrue(js.contains("await call(\"/api/saved/place/add\",\"POST\","))
        assertTrue(css.contains(".saved-country-flag,.saved-flag-missing{width:24px"))
        assertTrue(html.contains("id=\"saved-tab-places\""))
        assertTrue(html.contains("id=\"saved-tab-routes\""))
        assertTrue(js.contains("saved-place-more"))
        assertTrue(js.contains("saved-place-coordinate"))
        assertFalse(js.contains("收藏於 "))
        assertFalse(html.contains("時差以近期真實 GPS 時區為基準"))
        assertTrue(css.contains(".maplibregl-popup-content{"))
        assertTrue(css.contains("border-top-color:var(--surface)"))
        assertTrue(css.contains("button.maplibregl-popup-close-button{"))
        assertTrue(js.contains("只有真正失敗") ||
            js.contains("Only a genuinely failed/timed-out lookup"))
        assertFalse(js.contains("時差待確認"))
        assertFalse(js.contains("realTimeZoneExpiresAtMillis"))
        assertTrue(js.contains("refreshSavedClocks()"))
        assertFalse(html.contains("id=\"flower-optimize\""))
        assertFalse(js.contains("selectMode(\"FLOWERS\""))
        assertTrue(html.contains("id=\"confirm-snap\""))
        assertTrue(html.contains("id=\"map-status\""))
        assertTrue(html.contains("id=\"map-warning\""))
        assertTrue(html.contains("id=\"retry-map\""))
        assertTrue(html.contains("id=\"external-map\""))
        assertTrue(html.contains("id=\"mobile-state\""))
        assertTrue(html.contains("id=\"mobile-steps\""))
        assertTrue(html.contains("id=\"real-location-status\""))
        assertTrue(html.contains("id=\"find-real\""))
        assertTrue(html.contains("id=\"coordinate\""))
        assertFalse(html.contains("id=\"lat\""))
        assertFalse(html.contains("id=\"lon\""))
        assertTrue(html.contains("id=\"sheet-handle\""))
        assertTrue(html.contains("id=\"panel-toggle\""))
        assertTrue(html.contains("id=\"compact-walk-controls\""))
        assertTrue(html.contains("id=\"compact-pause\""))
        assertTrue(html.contains("id=\"compact-resume\""))
        assertTrue(html.contains("id=\"compact-stop\""))
        assertTrue(html.contains("id=\"session-panel\""))
        assertTrue(html.contains("id=\"session-renew\""))
        assertTrue(css.contains("body.remote-active #session-panel:not(.hidden)"))
        assertTrue(js.contains("/api/session/renew/status"))
        assertTrue(js.contains("const activeToken = token"))
        assertTrue(js.contains("sessionExpiresInSeconds"))
        // Walking controls stay visible with either an expanded mobile sheet or a
        // collapsed tablet/desktop panel, not only at the old collapsed breakpoint.
        assertTrue(js.contains("const show = connected && active"))
        assertTrue(js.contains("連線中斷 · 請在手機操作暫停或停止"))
        assertTrue(js.contains("remoteLinkHealthy = false"))
        assertFalse(js.contains("sheetState === \"collapsed\" && active"))
        assertTrue(css.contains("body.remote-active #compact-walk-controls:not(.hidden)"))
        assertTrue(css.contains("grid-template-columns:repeat(3,minmax(0,1fr));padding:5px"))
        assertTrue(js.contains("applyBrightPalette()"))
        assertTrue(css.contains("body.remote-active"))
        assertTrue(js.contains("trustedRealPosition()"))
        assertTrue(js.contains("realLocationSharingApproved"))
        assertTrue(js.contains("capturedAtMillis"))
        assertTrue(js.contains("expiresAtMillis"))
        assertTrue(js.contains("setSheetState("))
        assertTrue(js.contains("setSidePanel("))
        assertTrue(js.contains("compact-walk-summary"))
        assertFalse(js.contains("navigator.geolocation"))
        assertTrue(html.contains("id=\"route-order\""))
        assertTrue(css.contains("select option{background-color:#1b2a33;color:#eaf2f2}"))
        assertTrue(js.contains("/api/location/real"))
        assertTrue(js.contains("/api/points/reorder"))
        assertTrue(js.contains("/api/points/remove"))
        assertTrue(js.contains("ordinalPin(i + 1"))
        assertTrue(js.contains("line-dasharray"))
        // Teleport never pans on a rejected request; an accepted command
        // re-centres only the map, while the actual mock GPS comes from /state.
        assertTrue(js.contains("await call(\"/api/teleport\",\"POST\",destination)"))
        assertTrue(js.contains("focusMapPosition(destination,15)"))
        assertTrue(js.contains("reconcileTeleport(latest)"))
        assertTrue(js.contains("等待手機確認 GPS 位置"))
        assertFalse(js.contains("await act(\"/api/teleport\""))
        assertTrue(html.contains("id=\"current-coordinate\""))
        assertTrue(js.contains("focusTrustedReal()"))
        assertTrue(html.contains("id=\"follow\""))
        val policy = File(directory,"map-ui-policy.mjs").readText(Charsets.UTF_8)
        assertTrue(policy.contains("map.stop()"))
        assertTrue(policy.contains("map.jumpTo("))
        assertFalse(policy.contains("flyTo("))
        // Web matches native Android's blue/orange 24dp current-position dots,
        // rather than the former oversized Chinese-label markers.
        assertTrue(js.contains("element:currentPositionDot(true)"))
        assertTrue(js.contains("element:currentPositionDot(false)"))
        assertFalse(js.contains("ordinalPin(\"模\""))
        assertFalse(js.contains("ordinalPin(\"真\""))
        assertFalse(js.contains("ordinalPin(\"起\""))
        assertTrue(css.contains(".position-dot.virtual{--dot:#f8902e"))
        assertTrue(css.contains(".position-dot{--dot:#357def"))
        assertTrue(css.contains(".ordinal-pin.first{background:#159e5e}"))
        assertTrue(css.contains(".ordinal-pin.last{background:#df454d}"))
        // Map is full-viewport; the overlay drawer must not move the tools.
        assertTrue(css.contains("#map-wrap{position:absolute;inset:0;"))
        assertTrue(css.contains("#map{width:100%;height:100%;"))
        assertTrue(css.contains("position:fixed;right:var(--right);bottom:var(--tools-bottom);"))
        assertTrue(html.contains("id=\"map-zoom-in\""))
        assertTrue(html.contains("id=\"map-zoom-out\""))
        assertTrue(html.contains("data-panel=\"closed\""))
        assertTrue(js.contains("visibleMapPadding(viewport, overlays)"))
        assertFalse(css.contains("grid-template-columns:66px minmax(0,1fr) var(--panel-width)"))
        assertFalse(css.contains("grid-template-rows:minmax(0,1fr) auto auto"))
        assertTrue(css.contains(".position-dot{position:absolute;z-index:4}"))
        assertFalse(css.contains("position:relative;width:24px;height:24px"))
        assertTrue(css.contains("body.remote-active #route-order{max-height:"))
        assertTrue(js.contains("beginRouteDrag("))
        assertTrue(js.contains("expectedRevision:drag.revision"))
        assertTrue(js.contains("pointercancel"))
        assertFalse(js.contains("stop-menu hidden"))
        assertTrue(js.contains("if (index >= 0 && !busy)"))
        assertTrue(js.contains("行走中路點暫時為唯讀"))
        assertTrue(js.contains("realPosition"))
        assertTrue(js.contains("map.on(\"error\""))
        assertTrue(js.contains("map.on(\"webglcontextlost\""))
        assertTrue(js.contains("map.resize()"))
        assertTrue(css.contains("clamp(290px,45svh,500px)"))
        assertTrue(html.contains("id=\"mode-content\""))
        assertTrue(html.contains("id=\"motion-controls\""))
        // Performance-first UAT: glass blur/sampling must not return to the LAN UI.
        assertTrue(css.contains("--surface:#1c2b34"))
        assertTrue(css.contains("--surface:#ffffff"))
        assertFalse(css.contains("backdrop-filter"))
        assertFalse(css.contains("blur("))
        assertTrue(html.contains("aria-pressed=\"true\""))
        assertTrue(js.contains("setAttribute(\"aria-pressed\""))
        assertTrue(js.contains("swipeArea.addEventListener(\"touchend\""))
        assertTrue(js.contains("has-active-controls"))
        assertTrue(js.contains("/api/route/preview"))
        assertTrue(js.contains("previewId: prepared.id"))
        assertTrue(js.contains("/api/route/start"))
        assertTrue(js.contains("X-PikminBee-Token"))
        assertTrue(js.contains("/api/saved"))
        assertTrue(js.contains("confirmSnap"))
        assertFalse(js.contains("setInterval(() => act("))
    }

    @Test fun browserJsUsesOnlyDomControlIdsPresentInHtml() {
        val directory = sequenceOf(
            File("src/main/assets/lan"),
            File("app/src/main/assets/lan"),
        ).firstOrNull { it.isDirectory } ?: error("Missing LAN assets")
        val html = File(directory, "index.html").readText(Charsets.UTF_8)
        val client = File(directory, "controller.js").readText(Charsets.UTF_8)
        val ids = Regex("""\$\("([a-z0-9-]+)"\)""").findAll(client)
            .map { it.groupValues[1] }.toSet()
        assertTrue("No UI ids extracted", ids.size >= 25)
        ids.forEach { id ->
            assertTrue("Controller references missing HTML id: $id",
                html.contains("id=\"$id\""))
        }
    }

    @Test fun remoteControlUsesConnectedDeviceFgsNotMockGpsForOpening() {
        val manifest = sequenceOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        ).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("Missing manifest")
        assertTrue(manifest.contains("android:name=\".lan.LanControlService\""))
        assertTrue(manifest.contains("android:foregroundServiceType=\"connectedDevice\""))
        assertTrue(manifest.contains("FOREGROUND_SERVICE_CONNECTED_DEVICE"))
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buffer = ByteArray(8192)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
