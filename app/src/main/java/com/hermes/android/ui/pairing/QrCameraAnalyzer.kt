package com.hermes.android.ui.pairing

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.hermes.android.protocol.pairing.PairUriParser
import com.hermes.android.protocol.pairing.ParsedPairUri
import zxingcpp.BarcodeReader

/**
 * FOSS CameraX `ImageAnalysis.Analyzer` powered by `io.github.zxing-cpp:android` (zero Play Services ML Kit).
 * Decodes `hermes://pair?...` QR payloads via `:core:protocol`'s [PairUriParser], rejecting any
 * URI carrying a raw `access_token`.
 */
class HermesQrAnalyzer(
    private val onPairUriDecoded: (ParsedPairUri) -> Unit,
    private val onInvalidQr: ((String) -> Unit)? = null,
) : ImageAnalysis.Analyzer {

    private val reader = BarcodeReader().apply {
        options = BarcodeReader.Options(
            formats = setOf(BarcodeReader.Format.QR_CODE),
            tryHarder = true,
            tryRotate = true,
            tryInvert = true,
        )
    }

    @Volatile
    private var lastDecodedRaw: String? = null

    override fun analyze(imageProxy: ImageProxy) {
        imageProxy.use { proxy ->
            val results = runCatching { reader.read(proxy) }.getOrNull().orEmpty()
            for (result in results) {
                val raw = result.text?.trim().orEmpty()
                if (raw.isEmpty() || raw == lastDecodedRaw) continue
                lastDecodedRaw = raw
                runCatching { PairUriParser.parse(raw) }
                    .onSuccess { parsed -> onPairUriDecoded(parsed) }
                    .onFailure { err -> onInvalidQr?.invoke(err.message ?: "Invalid Hermes QR code") }
                break
            }
        }
    }

    fun resetDebounce() {
        lastDecodedRaw = null
    }
}
