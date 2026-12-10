package com.example.hotspot.media

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

/** Attach to CameraX ImageAnalysis to decode Hotspot pairing QR codes. */
class QrCodeAnalyzer(private val onPairingCode: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val scanner = BarcodeScanning.getClient()
    @Volatile private var closed = false
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null || closed) { imageProxy.close(); return }
        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        scanner.process(image)
            .addOnSuccessListener { codes ->
                codes.firstOrNull { it.format == Barcode.FORMAT_QR_CODE }?.rawValue?.let { value ->
                    if (value.startsWith("hotspot://pair?")) onPairingCode(value)
                }
            }
            .addOnCompleteListener { imageProxy.close() }
    }
    fun close() { closed = true; scanner.close() }
}
