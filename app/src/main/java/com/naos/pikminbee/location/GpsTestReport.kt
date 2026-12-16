package com.naos.pikminbee.location

import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.WalkingGeometry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The last Android GPS test-provider write, held in memory on the phone. */
internal sealed interface GpsTestReport {
    data object Idle : GpsTestReport
    data object WriteFailed : GpsTestReport
    data class Accepted(
        val planned: Coordinate,
        val submitted: Coordinate,
        val atMillis: Long,
        val offsetMetres: Double,
        val largestOffsetMetres: Double,
    ) : GpsTestReport
}

internal object GpsTestReports {
    private val last = MutableStateFlow<GpsTestReport>(GpsTestReport.Idle)
    val status: StateFlow<GpsTestReport> = last

    fun accepted(planned: Coordinate, submitted: Coordinate, atMillis: Long) {
        val offset = if (planned == submitted) 0.0 else WalkingGeometry.distanceMeters(planned, submitted)
        val previous = (last.value as? GpsTestReport.Accepted)?.largestOffsetMetres ?: 0.0
        last.value = GpsTestReport.Accepted(planned, submitted, atMillis, offset, maxOf(previous, offset))
    }

    fun released(afterWriteFailure: Boolean) {
        last.value = if (afterWriteFailure) GpsTestReport.WriteFailed else GpsTestReport.Idle
    }
}
