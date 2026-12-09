package com.tempdegoogle.app.vpn

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ParsedDnsUdpPacket(
    val ipVersion: Int,
    val ipHeaderLength: Int,
    val sourceIp: ByteArray,
    val destIp: ByteArray,
    val sourcePort: Int,
    val destPort: Int,
    val dnsPayload: ByteArray,
    val questionEndOffset: Int,
    val transactionId: Int,
    val queryDomain: String
)

/**
 * Pure-Kotlin IPv4/IPv6 + UDP + DNS packet parser and response builder for the local VPN DNS sinkhole.
 */
object DnsPacketParser {

    fun isMatchingDnsResponse(response: ByteArray, length: Int, expectedTransactionId: Int): Boolean {
        if (length < 12 || length > response.size) return false
        val txId = ((response[0].toInt() and 0xFF) shl 8) or (response[1].toInt() and 0xFF)
        val isResponse = (response[2].toInt() and 0x80) != 0
        return txId == expectedTransactionId && isResponse
    }

    fun parseUdpDns(packet: ByteArray, length: Int): ParsedDnsUdpPacket? {
        if (length < 1) return null
        return when ((packet[0].toInt() ushr 4) and 0x0F) {
            4 -> parseIpv4UdpDns(packet, length)
            6 -> parseIpv6UdpDns(packet, length)
            else -> null
        }
    }

    fun parseIpv4UdpDns(packet: ByteArray, length: Int): ParsedDnsUdpPacket? {
        if (length < 28) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null

        val ipHeaderLen = (packet[0].toInt() and 0x0F) * 4
        if (ipHeaderLen < 20 || length < ipHeaderLen + 8 + 12) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return null // UDP only

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)
        return parseUdpPayload(4, ipHeaderLen, srcIp, dstIp, packet, length)
    }

    fun parseIpv6UdpDns(packet: ByteArray, length: Int): ParsedDnsUdpPacket? {
        if (length < 40 + 8 + 12) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 6) return null

        val nextHeader = packet[6].toInt() and 0xFF
        if (nextHeader != 17) return null // UDP only (no extension headers)

        val srcIp = packet.copyOfRange(8, 24)
        val dstIp = packet.copyOfRange(24, 40)
        return parseUdpPayload(6, 40, srcIp, dstIp, packet, length)
    }

    private fun parseUdpPayload(
        ipVersion: Int,
        ipHeaderLen: Int,
        srcIp: ByteArray,
        dstIp: ByteArray,
        packet: ByteArray,
        length: Int
    ): ParsedDnsUdpPacket? {
        val buf = ByteBuffer.wrap(packet, ipHeaderLen, length - ipHeaderLen).order(ByteOrder.BIG_ENDIAN)
        val srcPort = buf.short.toInt() and 0xFFFF
        val dstPort = buf.short.toInt() and 0xFFFF
        val udpLen = buf.short.toInt() and 0xFFFF
        buf.short // checksum

        if (dstPort != 53 || udpLen < 8 + 12 || ipHeaderLen + udpLen > length) return null

        val dnsPayload = packet.copyOfRange(ipHeaderLen + 8, ipHeaderLen + udpLen)
        val txId = ((dnsPayload[0].toInt() and 0xFF) shl 8) or (dnsPayload[1].toInt() and 0xFF)
        val qnameResult = parseQName(dnsPayload, 12) ?: return null
        val questionEndOffset = (qnameResult.second + 4).coerceAtMost(dnsPayload.size)

        return ParsedDnsUdpPacket(
            ipVersion = ipVersion,
            ipHeaderLength = ipHeaderLen,
            sourceIp = srcIp,
            destIp = dstIp,
            sourcePort = srcPort,
            destPort = dstPort,
            dnsPayload = dnsPayload,
            questionEndOffset = questionEndOffset,
            transactionId = txId,
            queryDomain = qnameResult.first
        )
    }

    fun buildNxDomainResponse(query: ParsedDnsUdpPacket): ByteArray {
        // Truncate any EDNS0 OPT / Additional section bytes when zeroing AN/NS/AR counts
        val truncatedLen = query.questionEndOffset.coerceAtLeast(12).coerceAtMost(query.dnsPayload.size)
        val dnsResp = query.dnsPayload.copyOf(truncatedLen)
        if (dnsResp.size >= 12) {
            // QR=1, keep RD/Opcode
            dnsResp[2] = (dnsResp[2].toInt() or 0x80).toByte()
            // RA=1, Z=0, RCODE=3 (NXDOMAIN)
            dnsResp[3] = ((dnsResp[3].toInt() and 0x70) or 0x83).toByte()
            // Zero out ANCOUNT, NSCOUNT, ARCOUNT
            for (i in 6 until 12) dnsResp[i] = 0
        }
        return wrapResponse(query, dnsResp)
    }

    fun buildUpstreamDnsResponse(query: ParsedDnsUdpPacket, upstreamDnsPayload: ByteArray): ByteArray {
        return wrapResponse(query, upstreamDnsPayload)
    }

    private fun wrapResponse(query: ParsedDnsUdpPacket, payload: ByteArray): ByteArray {
        return if (query.ipVersion == 6) {
            wrapIpv6Udp(
                srcIp = query.destIp,
                dstIp = query.sourceIp,
                srcPort = query.destPort,
                dstPort = query.sourcePort,
                payload = payload
            )
        } else {
            wrapIpv4Udp(
                srcIp = query.destIp,
                dstIp = query.sourceIp,
                srcPort = query.destPort,
                dstPort = query.sourcePort,
                payload = payload
            )
        }
    }

    private fun parseQName(dns: ByteArray, startOffset: Int): Pair<String, Int>? {
        val labels = mutableListOf<String>()
        var idx = startOffset
        while (idx < dns.size) {
            val len = dns[idx].toInt() and 0xFF
            idx++
            if (len == 0) break
            if ((len and 0xC0) == 0xC0) return null
            if (idx + len > dns.size) return null
            labels.add(String(dns, idx, len, Charsets.US_ASCII))
            idx += len
        }
        return if (labels.isEmpty()) null else labels.joinToString(".") to idx
    }

    private fun wrapIpv4Udp(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val udpLen = 8 + payload.size
        val totalLen = ipHeaderLen + udpLen
        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN)

        buf.put(0x45.toByte())
        buf.put(0x00)
        buf.putShort(totalLen.toShort())
        buf.putShort(0)
        buf.putShort(0x4000.toShort())
        buf.put(64)
        buf.put(17)
        buf.putShort(0)
        buf.put(srcIp)
        buf.put(dstIp)

        val ipChecksum = ipv4Checksum(packet, ipHeaderLen)
        packet[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        packet[11] = (ipChecksum and 0xFF).toByte()

        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort(udpLen.toShort())
        buf.putShort(0)
        buf.put(payload)

        return packet
    }

    private fun wrapIpv6Udp(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 40
        val udpLen = 8 + payload.size
        val packet = ByteArray(ipHeaderLen + udpLen)
        val buf = ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN)

        buf.putInt(0x60000000) // Version 6, Traffic Class 0, Flow Label 0
        buf.putShort(udpLen.toShort())
        buf.put(17) // Next Header = UDP
        buf.put(64) // Hop Limit
        buf.put(srcIp)
        buf.put(dstIp)

        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort(udpLen.toShort())
        buf.putShort(0)
        buf.put(payload)

        val checksum = ipv6UdpChecksum(srcIp, dstIp, udpLen, packet, ipHeaderLen)
        packet[ipHeaderLen + 6] = ((checksum ushr 8) and 0xFF).toByte()
        packet[ipHeaderLen + 7] = (checksum and 0xFF).toByte()

        return packet
    }

    private fun ipv6UdpChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        udpLen: Int,
        packet: ByteArray,
        udpOffset: Int
    ): Int {
        var sum = 0
        fun addBytes(bytes: ByteArray, start: Int, len: Int) {
            var i = 0
            while (i + 1 < len) {
                sum += ((bytes[start + i].toInt() and 0xFF) shl 8) or (bytes[start + i + 1].toInt() and 0xFF)
                sum = (sum and 0xFFFF) + (sum ushr 16)
                i += 2
            }
            if (i < len) {
                sum += (bytes[start + i].toInt() and 0xFF) shl 8
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
        }
        addBytes(srcIp, 0, 16)
        addBytes(dstIp, 0, 16)
        sum += (udpLen ushr 16) and 0xFFFF
        sum = (sum and 0xFFFF) + (sum ushr 16)
        sum += udpLen and 0xFFFF
        sum = (sum and 0xFFFF) + (sum ushr 16)
        sum += 17 // Next Header = UDP
        sum = (sum and 0xFFFF) + (sum ushr 16)
        addBytes(packet, udpOffset, udpLen)
        sum = (sum and 0xFFFF) + (sum ushr 16)
        val inv = sum.inv() and 0xFFFF
        return if (inv == 0) 0xFFFF else inv
    }

    private fun ipv4Checksum(buf: ByteArray, length: Int): Int {
        var sum = 0
        var i = 0
        while (i < length) {
            val word = ((buf[i].toInt() and 0xFF) shl 8) or (buf[i + 1].toInt() and 0xFF)
            sum += word
            if ((sum and 0xFFFF0000.toInt()) != 0) {
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            i += 2
        }
        return sum.inv() and 0xFFFF
    }
}
