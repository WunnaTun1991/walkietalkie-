package com.example.data.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

object MediaAndQrUtils {

    fun normalizePhoneNumber(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[\\s\\-().]"), "")
        if (cleaned.isEmpty()) return ""
        return when {
            cleaned.startsWith("+") -> cleaned
            cleaned.startsWith("09") && cleaned.length >= 9 -> "+959" + cleaned.substring(2)
            cleaned.startsWith("959") -> "+$cleaned"
            else -> cleaned
        }
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun compressImageToBase64(
        context: Context,
        uri: Uri,
        maxDimension: Int = 640,
        quality: Int = 65,
        maxBytes: Int = 110_000
    ): String? {
        return try {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            val original = input.use { BitmapFactory.decodeStream(it) } ?: return null
            val scale = minOf(
                maxDimension.toFloat() / original.width.coerceAtLeast(1),
                maxDimension.toFloat() / original.height.coerceAtLeast(1),
                1.0f
            )
            val targetW = (original.width * scale).toInt().coerceAtLeast(1)
            val targetH = (original.height * scale).toInt().coerceAtLeast(1)
            val scaled = if (scale < 1.0f) {
                Bitmap.createScaledBitmap(original, targetW, targetH, true)
            } else {
                original
            }
            var currentQuality = quality
            var bytes: ByteArray
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, currentQuality, out)
                bytes = out.toByteArray()
                currentQuality -= 10
            } while (bytes.size > maxBytes && currentQuality >= 25)
            if (scaled != original) scaled.recycle()
            original.recycle()
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    fun decodeBase64Bitmap(base64: String): Bitmap? {
        if (base64.isBlank()) return null
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        if (content.isBlank()) return null
        return try {
            val hints = mapOf(EncodeHintType.MARGIN to 1)
            val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            for (x in 0 until sizePx) {
                for (y in 0 until sizePx) {
                    bitmap.setPixel(x, y, if (bitMatrix[x, y]) Color.BLACK else Color.WHITE)
                }
            }
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    fun parseQrUserId(rawPayload: String): String? {
        val trimmed = rawPayload.trim()
        if (trimmed.startsWith("shwedagonptt://user/")) {
            val uid = trimmed.removePrefix("shwedagonptt://user/").trim()
            return uid.takeIf { it.matches(Regex("^[a-zA-Z0-9_\\-]{3,128}$")) }
        }
        if (trimmed.matches(Regex("^[a-zA-Z0-9_\\-]{10,128}$"))) {
            return trimmed
        }
        return null
    }
}
