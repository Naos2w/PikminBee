package com.naos.pikminbee.lan

import org.json.JSONObject

/** Pairing and renewal keep their own HTTP messages around the same LanPairing state. */
internal class LanSessionEndpoints(
    private val pairing: LanPairing,
    private val onPending: (device: String, notice: String) -> Unit,
    private val onApproved: (LanPairing.ApprovalStatus) -> Unit,
) {
    fun initialPairing(request: LanRequest): LanReply? = when {
        request.method == "POST" && request.path == "/api/pair" -> pair(request)
        request.method == "GET" && request.path == "/api/pair/status" ->
            approval(pairing.poll(request.remoteAddress, request.pendingId), "裝置尚未核准、已拒絕或配對已過期")
        else -> null
    }

    fun renewal(request: LanRequest): LanReply? = when {
        request.method != "POST" -> null
        request.path == "/api/session/renew" -> renew(request)
        request.path == "/api/session/renew/status" -> renewalStatus(request)
        else -> null
    }

    private fun pair(request: LanRequest): LanReply {
        val json = parse(request.body) ?: return error(400, "JSON 無效")
        val pin = json.optString("pin")
        if (!pin.matches(Regex("[0-9]{6}"))) return error(400, "請輸入六位數配對碼")
        val result = pairing.pair(request.remoteAddress, pin, json.optString("deviceName"))
        if (result.locked) return error(423, "配對嘗試過多或已有待核准裝置")
        if (result.pendingId == null) return error(401, "配對碼錯誤")
        val device = pairing.pendingDevice()?.let { "${it.name} · ${it.address}" }.orEmpty()
        onPending(device, "新裝置要求連線，請在手機上核准或拒絕")
        return json(202, "pendingId", result.pendingId)
    }

    private fun renew(request: LanRequest): LanReply {
        val renewal = pairing.requestRenewal(request.token, request.remoteAddress)
        val pending = renewal.pendingId ?: return error(409, "已有待核准請求，或目前會話不允許續期")
        onPending("續期目前裝置 · ${request.remoteAddress}", "網頁要求再延長 2 小時；須在手機明確核准")
        return json(202, "pendingId", pending)
    }

    private fun renewalStatus(request: LanRequest): LanReply {
        val body = parse(request.body) ?: return error(400, "續期請求無效")
        val status = pairing.pollRenewal(request.remoteAddress, body.optString("pendingId"), request.token)
        return approval(status, "續期已拒絕、逾時或原本會話失效")
    }

    private fun approval(status: LanPairing.ApprovalStatus, rejected: String): LanReply = when (status.state) {
        "approved" -> {
            onApproved(status)
            LanReply(200, JSONObject().put("token", status.token)
                .put("expiresInSeconds", pairing.sessionDurationSeconds).toString())
        }
        "pending" -> json(202, "status", "pending")
        else -> error(403, rejected)
    }

    private fun parse(body: String): JSONObject? = runCatching { JSONObject(body) }.getOrNull()
    private fun json(status: Int, key: String, value: String) = LanReply(status, JSONObject().put(key, value).toString())
    private fun error(status: Int, message: String) = json(status, "error", message)
}
