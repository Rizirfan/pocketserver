package com.pocketnode.core.network.pairing

import android.graphics.Bitmap
import android.graphics.Color
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

data class QrPairingPayload(
    val v: Int = 1,
    @SerializedName("server_url") val serverUrl: String,
    @SerializedName("pairing_code") val pairingCode: String,
    @SerializedName("expires_at") val expiresAt: String,
    val username: String,
)

object QrPairingCodec {
    private val gson = Gson()

    fun encode(payload: QrPairingPayload): String = gson.toJson(payload)

    fun decode(raw: String): QrPairingPayload? {
        return try {
            val parsed = gson.fromJson(raw.trim(), QrPairingPayload::class.java)
            if (parsed.serverUrl.isNotBlank() && parsed.pairingCode.isNotBlank()) parsed else null
        } catch (_: Exception) {
            null
        }
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bitmap.setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
            }
        }
        return bitmap
    }
}
