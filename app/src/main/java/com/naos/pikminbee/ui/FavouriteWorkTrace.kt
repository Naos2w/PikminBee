package com.naos.pikminbee.ui

import android.os.Trace

/** Trace synchronous UI work with fixed, non-data-bearing labels. */
internal inline fun <T> traceFavouriteWork(section: String, block: () -> T): T {
    Trace.beginSection(section)
    try {
        return block()
    } finally {
        Trace.endSection()
    }
}
