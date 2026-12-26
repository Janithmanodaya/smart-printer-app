package com.swiftprint.pro.engine.snmp

import com.swiftprint.pro.domain.FaultType
import com.swiftprint.pro.domain.InkSupply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger

data class SnmpPrinterTelemetry(
    val reachable: Boolean = false,
    val deviceDescription: String? = null,
    val printerStatusCode: Int = 0,
    val detectedFault: FaultType = FaultType.NONE,
    val inkSupplies: List<InkSupply> = emptyList(),
    val hardwarePageCount: Int? = null
)

/**
 * Lightweight zero-dependency SNMPv1/v2c UDP client (Port 161) querying RFC 3805 Printer MIB
 * for live CMYK ink levels, paper-out/jam/cover-open alerts, and lifetime page counters.
 */
class SnmpPrinterClient(
    private val community: String = "public",
    private val timeoutMs: Int = 1800
) {
    private val requestIdGen = AtomicInteger(1000)

    suspend fun queryPrinterTelemetry(ipAddress: String, port: Int = 161): SnmpPrinterTelemetry =
        withContext(Dispatchers.IO) {
            try {
                val descr = getStringOid(ipAddress, port, OID_HR_DEVICE_DESCR)
                val statusInt = getIntOid(ipAddress, port, OID_HR_PRINTER_STATUS) ?: 0
                val errorBits = getOctetStringOid(ipAddress, port, OID_HR_PRINTER_ERROR_STATE)
                val pageCount = getIntOid(ipAddress, port, OID_PRT_MARKER_LIFE_COUNT)

                val fault = decodeHrErrorBits(errorBits)
                val supplies = mutableListOf<InkSupply>()

                for (idx in 1..6) {
                    val name = getStringOid(ipAddress, port, "$OID_MARKER_SUPPLY_DESC.$idx")
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() } ?: break
                    val maxCap = getIntOid(ipAddress, port, "$OID_MARKER_SUPPLY_MAX.$idx") ?: 100
                    val level = getIntOid(ipAddress, port, "$OID_MARKER_SUPPLY_LEVEL.$idx") ?: -1

                    val percent = when {
                        level >= 0 && maxCap > 0 -> ((level * 100) / maxCap).coerceIn(0, 100)
                        level == -3 -> 50 // RFC 3805: "some remaining space/supply"
                        level == 0 -> 0
                        else -> -1
                    }
                    if (percent >= 0) {
                        supplies.add(
                            InkSupply(
                                name = simplifySupplyName(name),
                                colorHex = inferSupplyColorHex(name),
                                levelPercent = percent,
                                isLow = percent <= 15
                            )
                        )
                    }
                }

                val anySuccess = descr != null || statusInt != 0 || pageCount != null || supplies.isNotEmpty()
                SnmpPrinterTelemetry(
                    reachable = anySuccess,
                    deviceDescription = descr,
                    printerStatusCode = statusInt,
                    detectedFault = fault,
                    inkSupplies = supplies,
                    hardwarePageCount = pageCount
                )
            } catch (_: Exception) {
                SnmpPrinterTelemetry(reachable = false)
            }
        }

    private fun decodeHrErrorBits(bytes: ByteArray?): FaultType {
        if (bytes == null || bytes.isEmpty()) return FaultType.NONE
        val b0 = bytes[0].toInt() and 0xFF
        // RFC 2790 hrPrinterDetectedErrorState bit positions (MSB = bit 0):
        // bit 0 (0x80): lowPaper
        // bit 1 (0x40): noPaper
        // bit 2 (0x20): lowToner
        // bit 3 (0x10): noToner
        // bit 4 (0x08): doorOpen
        // bit 5 (0x04): jammed
        // bit 6 (0x02): offline
        // bit 7 (0x01): serviceRequested
        return when {
            (b0 and 0x04) != 0 -> FaultType.PAPER_JAM
            (b0 and 0x40) != 0 -> FaultType.PAPER_EMPTY
            (b0 and 0x08) != 0 -> FaultType.COVER_OPEN
            (b0 and 0x10) != 0 -> FaultType.INK_EMPTY
            (b0 and 0x02) != 0 -> FaultType.PRINTER_OFFLINE
            else -> FaultType.NONE
        }
    }

    private fun simplifySupplyName(raw: String): String {
        val lower = raw.lowercase()
        return when {
            lower.contains("cyan") -> "Cyan"
            lower.contains("magenta") -> "Magenta"
            lower.contains("yellow") -> "Yellow"
            lower.contains("black") || lower.contains("bk") -> "Black"
            else -> raw.take(14)
        }
    }

    private fun inferSupplyColorHex(name: String): Long {
        val lower = name.lowercase()
        return when {
            lower.contains("cyan") -> 0xFF06B6D4
            lower.contains("magenta") -> 0xFFEC4899
            lower.contains("yellow") -> 0xFFEAB308
            lower.contains("black") || lower.contains("bk") -> 0xFF1E293B
            else -> 0xFF6366F1
        }
    }

    private fun getStringOid(ip: String, port: Int, oid: String): String? {
        val value = sendSnmpGet(ip, port, oid) ?: return null
        return (value as? SnmpValue.OctetString)?.asText()
    }

    private fun getOctetStringOid(ip: String, port: Int, oid: String): ByteArray? {
        val value = sendSnmpGet(ip, port, oid) ?: return null
        return (value as? SnmpValue.OctetString)?.bytes
    }

    private fun getIntOid(ip: String, port: Int, oid: String): Int? {
        val value = sendSnmpGet(ip, port, oid) ?: return null
        return (value as? SnmpValue.IntegerVal)?.value
    }

    private fun sendSnmpGet(ip: String, port: Int, oid: String): SnmpValue? {
        val reqId = requestIdGen.incrementAndGet()
        val packetBytes = encodeSnmpGetPacket(community, reqId, oid)
        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            val addr = InetAddress.getByName(ip)
            socket.send(DatagramPacket(packetBytes, packetBytes.size, addr, port))
            val rxBuf = ByteArray(1500)
            val rxPacket = DatagramPacket(rxBuf, rxBuf.size)
            socket.receive(rxPacket)
            return decodeFirstVarbindValue(rxBuf, rxPacket.length)
        }
    }

    private fun encodeSnmpGetPacket(community: String, requestId: Int, oid: String): ByteArray {
        val oidEncoded = encodeOid(oid)
        val nullVal = byteArrayOf(0x05, 0x00)
        val varbind = wrapTlv(0x30, oidEncoded + nullVal)
        val varbindList = wrapTlv(0x30, varbind)

        val pduBody = ByteArrayOutputStream().apply {
            write(encodeInteger(requestId))
            write(encodeInteger(0)) // error-status
            write(encodeInteger(0)) // error-index
            write(varbindList)
        }.toByteArray()
        val pdu = wrapTlv(0xA0, pduBody) // GetRequest-PDU

        val msgBody = ByteArrayOutputStream().apply {
            write(encodeInteger(1)) // SNMPv2c (version = 1)
            write(wrapTlv(0x04, community.toByteArray(Charsets.US_ASCII)))
            write(pdu)
        }.toByteArray()
        return wrapTlv(0x30, msgBody)
    }

    private fun encodeInteger(value: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        val tmp = ArrayList<Byte>()
        do {
            tmp.add((v and 0xFF).toByte())
            v = v shr 8
        } while (v != 0 && v != -1)
        if (value >= 0 && (tmp.last().toInt() and 0x80) != 0) {
            tmp.add(0x00)
        } else if (value < 0 && (tmp.last().toInt() and 0x80) == 0) {
            tmp.add(0xFF.toByte())
        }
        for (i in tmp.lastIndex downTo 0) {
            out.write(tmp[i].toInt())
        }
        return wrapTlv(0x02, out.toByteArray())
    }

    private fun encodeOid(oid: String): ByteArray {
        val parts = oid.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size < 2) return wrapTlv(0x06, ByteArray(0))
        val out = ByteArrayOutputStream()
        out.write(parts[0] * 40 + parts[1])
        for (i in 2 until parts.size) {
            var v = parts[i]
            val sub = ArrayList<Int>()
            sub.add(v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                sub.add((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            for (j in sub.lastIndex downTo 0) {
                out.write(sub[j])
            }
        }
        return wrapTlv(0x06, out.toByteArray())
    }

    private fun wrapTlv(tag: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = payload.size
        when {
            len < 128 -> out.write(len)
            len < 256 -> {
                out.write(0x81)
                out.write(len)
            }
            else -> {
                out.write(0x82)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(payload)
        return out.toByteArray()
    }

    private fun decodeFirstVarbindValue(data: ByteArray, length: Int): SnmpValue? {
        val reader = BerReader(data, 0, length)
        if (reader.readTag() != 0x30) return null
        reader.readLength()
        reader.skipTlv() // version
        reader.skipTlv() // community
        if (reader.readTag() != 0xA2) return null // GetResponse-PDU
        reader.readLength()
        reader.skipTlv() // request-id
        val errStatus = reader.readIntegerTlv() ?: return null
        if (errStatus != 0) return null
        reader.skipTlv() // error-index
        if (reader.readTag() != 0x30) return null // varbind list
        reader.readLength()
        if (reader.readTag() != 0x30) return null // first varbind
        reader.readLength()
        reader.skipTlv() // oid

        val valTag = reader.readTag() ?: return null
        val valLen = reader.readLength() ?: return null
        if (valLen < 0 || reader.pos + valLen > length) return null

        return when (valTag) {
            0x02, 0x41, 0x42, 0x43 -> { // INTEGER, Counter32, Gauge32, TimeTicks
                val num = reader.readSignedInt(valLen)
                SnmpValue.IntegerVal(num)
            }
            0x04 -> { // OCTET STRING
                val slice = data.copyOfRange(reader.pos, reader.pos + valLen)
                SnmpValue.OctetString(slice)
            }
            else -> null
        }
    }

    private sealed class SnmpValue {
        data class IntegerVal(val value: Int) : SnmpValue()
        data class OctetString(val bytes: ByteArray) : SnmpValue() {
            fun asText(): String = String(bytes, Charsets.UTF_8).replace("\u0000", "").trim()
        }
    }

    private class BerReader(
        private val buf: ByteArray,
        var pos: Int,
        private val limit: Int
    ) {
        fun readTag(): Int? {
            if (pos >= limit) return null
            return buf[pos++].toInt() and 0xFF
        }

        fun readLength(): Int? {
            if (pos >= limit) return null
            val first = buf[pos++].toInt() and 0xFF
            if (first < 128) return first
            val count = first and 0x7F
            if (count == 0 || count > 4 || pos + count > limit) return null
            var len = 0
            repeat(count) {
                len = (len shl 8) or (buf[pos++].toInt() and 0xFF)
            }
            return len
        }

        fun skipTlv(): Boolean {
            readTag() ?: return false
            val len = readLength() ?: return false
            if (pos + len > limit) return false
            pos += len
            return true
        }

        fun readIntegerTlv(): Int? {
            val tag = readTag() ?: return null
            if (tag != 0x02) return null
            val len = readLength() ?: return null
            if (pos + len > limit) return null
            return readSignedInt(len)
        }

        fun readSignedInt(len: Int): Int {
            if (len == 0) return 0
            var result = if ((buf[pos].toInt() and 0x80) != 0) -1 else 0
            repeat(len) {
                result = (result shl 8) or (buf[pos++].toInt() and 0xFF)
            }
            return result
        }
    }

    companion object {
        private const val OID_HR_DEVICE_DESCR = "1.3.6.1.2.1.25.3.2.1.3.1"
        private const val OID_HR_PRINTER_STATUS = "1.3.6.1.2.1.25.3.5.1.1.1"
        private const val OID_HR_PRINTER_ERROR_STATE = "1.3.6.1.2.1.25.3.5.1.2.1"
        private const val OID_PRT_MARKER_LIFE_COUNT = "1.3.6.1.2.1.43.10.2.1.4.1.1"
        private const val OID_MARKER_SUPPLY_DESC = "1.3.6.1.2.1.43.11.1.1.6.1"
        private const val OID_MARKER_SUPPLY_MAX = "1.3.6.1.2.1.43.11.1.1.8.1"
        private const val OID_MARKER_SUPPLY_LEVEL = "1.3.6.1.2.1.43.11.1.1.9.1"
    }
}
