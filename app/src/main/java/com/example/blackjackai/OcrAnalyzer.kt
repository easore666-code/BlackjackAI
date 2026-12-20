package com.example.blackjackai

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** Lightweight on-device OCR wrapper that exposes line boxes and hands the bitmap to the callback. */
class OcrAnalyzer(private val onResult: (String, List<OcrLine>, Bitmap) -> Unit) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    fun analyze(bitmap: Bitmap) {
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { block ->
                    block.lines.mapNotNull { line ->
                        val box = line.boundingBox ?: return@mapNotNull null
                        OcrLine(line.text, box.left, box.top, box.right, box.bottom)
                    }
                }
                onResult(result.text, lines, bitmap)
            }
            .addOnFailureListener { onResult("", emptyList(), bitmap) }
    }

    fun close() = recognizer.close()
}
