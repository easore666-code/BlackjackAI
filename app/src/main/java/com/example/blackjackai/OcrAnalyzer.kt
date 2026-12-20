package com.example.blackjackai

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** Lightweight on-device OCR wrapper. */
class OcrAnalyzer(private val onResult: (String, List<Int>) -> Unit) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    fun analyze(bitmap: Bitmap) {
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result -> onResult(result.text, CardTextParser.parse(result.text)) }
            .addOnFailureListener { onResult("", emptyList()) }
    }

    fun close() = recognizer.close()
}
