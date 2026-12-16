package com.naos.pikminbee.data

internal object SavedCategory {
    const val MAX_LENGTH = 40

    fun normalize(raw: String?): String? = raw?.trim()?.takeIf(String::isNotEmpty)?.also { name ->
        require(name.length <= MAX_LENGTH && name.none(Char::isISOControl)) {
            "分類名稱最多 40 字，請勿輸入控制字元"
        }
    }
}
