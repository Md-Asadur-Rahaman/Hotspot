package com.example.hotspot.media

import android.graphics.Bitmap
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.net.NetworkInterface

object QrPairing {
    data class PairingInfo(val host: String, val port: Int, val deviceId: String, val username: String)

    fun localIpv4(): String? = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { iface -> when { iface.name.startsWith("wlan", true) -> 0; iface.name.startsWith("ap", true) -> 1; iface.name.startsWith("wifi", true) -> 2; else -> 3 } }
        interfaces.asSequence().flatMap { it.inetAddresses.toList().asSequence() }
            .filter { it is java.net.Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            .mapNotNull { it.hostAddress }
            .firstOrNull()
    }.getOrNull()

    fun createPairingQr(host: String, port: Int, deviceId: String, username: String, size: Int = 640): Bitmap {
        require(host.isNotBlank() && port in 1..65535 && size in 128..2048)
        val payload = Uri.Builder().scheme("hotspot").authority("pair").appendQueryParameter("host", host)
            .appendQueryParameter("port", port.toString()).appendQueryParameter("device", deviceId)
            .appendQueryParameter("user", username.take(32)).build().toString()
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
            for (x in 0 until size) for (y in 0 until size) bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }

    fun parsePairingQr(raw: String): PairingInfo? = runCatching {
        val uri = Uri.parse(raw)
        require(uri.scheme == "hotspot" && uri.authority == "pair")
        val host = uri.getQueryParameter("host") ?: error("Missing host")
        val port = uri.getQueryParameter("port")?.toInt() ?: error("Missing port")
        val device = uri.getQueryParameter("device") ?: error("Missing device")
        val user = uri.getQueryParameter("user") ?: "Peer"
        require(host.isNotBlank() && port in 1..65535)
        PairingInfo(host, port, device, user)
    }.getOrNull()
}
