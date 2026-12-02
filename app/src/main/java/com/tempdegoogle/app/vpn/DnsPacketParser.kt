package com.tempdegoogle.app.vpn

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ParsedDnsUdpPacket(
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
 * Pure-Kotlin IPv4 + UDP + DNS packet parser and response builder for the local VPN DNS sinkhole.
 */
object DnsPacketParser {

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
        return wrapIpv4Udp(
            srcIp = query.destIp,
            dstIp = query.sourceIp,
            srcPort = query.destPort,
            dstPort = query.sourcePort,
            payload = dnsResp
        )
    }

    fun buildUpstreamDnsResponse(query: ParsedDnsUdpPacket, upstreamDnsPayload: ByteArray): ByteArray {
        return wrapIpv4Udp(
            srcIp = query.destIp,
            dstIp = query.sourceIp,
            srcPort = query.destPort,
            dstPort = query.sourcePort,
            payload = upstreamDnsPayload
        )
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
