package com.swiftprint.pro.engine.recovery

import com.hp.jipp.model.PrinterState
import com.swiftprint.pro.domain.FaultType
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class ManualDuplexPlan(
    val pass1OddZeroBased: List<Int>,
    val pass2EvenReversedZeroBased: List<Int>,
    val requiresBlankWarning: Boolean
)

object PrintRecoveryStateMachine {

    private val backoffScheduleMs = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L)

    fun reconnectBackoffDelayMs(attemptIndex: Int): Long {
        val idx = attemptIndex.coerceIn(0, backoffScheduleMs.lastIndex)
        return backoffScheduleMs[idx]
    }

    fun classifyIppReasons(reasons: List<String>, state: PrinterState?): FaultType {
        val joined = reasons.joinToString(" ").lowercase()
        return when {
            joined.contains("media-jam") || joined.contains("jam") -> FaultType.PAPER_JAM
            joined.contains("media-empty") || joined.contains("media-needed") || joined.contains("input-tray-missing") ->
                FaultType.PAPER_EMPTY
            joined.contains("cover-open") || joined.contains("door-open") || joined.contains("interlock-open") ->
                FaultType.COVER_OPEN
            joined.contains("marker-supply-empty") || joined.contains("toner-empty") || joined.contains("ink-empty") ->
                FaultType.INK_EMPTY
            joined.contains("offline") || joined.contains("shutdown") -> FaultType.PRINTER_OFFLINE
            state == PrinterState.stopped -> FaultType.UNKNOWN
            else -> FaultType.NONE
        }
    }

    fun classifyIppStatus(statusCode: Int): FaultType {
        return when (statusCode) {
            0x0507 -> FaultType.PRINTER_BUSY // server-error-busy
            0x0506 -> FaultType.PRINTER_OFFLINE // server-error-not-accepting-jobs
            else -> FaultType.UNKNOWN
        }
    }

    fun classifyNetworkException(e: Throwable): FaultType {
        return when (e) {
            is SocketTimeoutException,
            is ConnectException,
            is NoRouteToHostException,
            is UnknownHostException,
            is IOException -> FaultType.WIFI_DROPPED
            else -> FaultType.UNKNOWN
        }
    }

    /**
     * Builds the 2-pass plan for Smart Manual Duplex on single-sided printers (e.g. Epson EcoTank L3250):
     * Pass 1 prints Odd pages (1, 3, 5...).
     * User flips the stack face-down/top-first and reinserts.
     * Pass 2 prints Even pages in reverse order (... 6, 4, 2) so final stack is in perfect order!
     */
    fun buildManualDuplexPlan(totalPages: Int): ManualDuplexPlan {
        if (totalPages <= 1) {
            return ManualDuplexPlan(
                pass1OddZeroBased = listOf(0),
                pass2EvenReversedZeroBased = emptyList(),
                requiresBlankWarning = false
            )
        }
        val odds = (0 until totalPages).filter { it % 2 == 0 }
        val evensReversed = (0 until totalPages).filter { it % 2 == 1 }.reversed()
        return ManualDuplexPlan(
            pass1OddZeroBased = odds,
            pass2EvenReversedZeroBased = evensReversed,
            requiresBlankWarning = totalPages % 2 == 1
        )
    }
}
