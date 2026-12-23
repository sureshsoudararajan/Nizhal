package com.nizhal.gallery.core.media.ml

enum class SmartFeatureKind {
    PEOPLE_AND_FACES,
    VISUAL_DUPLICATES,
    IMAGE_LABELS,
    QUALITY_AND_DOCUMENTS
}

data class MlModelSpec(
    val id: String,
    val fileName: String,
    val displayName: String,
    val summary: String,
    val license: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val modelVersion: Int = 1
)

/**
 * Catalog of downloadable, permissively licensed on-device TensorFlow Lite / LiteRT models.
 * Zero weights are bundled in the APK; all models are downloaded over HTTPS on user demand
 * and verified with exact byte size + SHA-256 checksums.
 */
object MlModelCatalog {
    const val MODEL_FACE_DETECTOR = "blazeface_full_range"
    const val MODEL_FACE_EMBEDDER = "mobilefacenet"
    const val MODEL_VISUAL_EMBEDDER = "mobilenet_v3_embed"
    const val MODEL_IMAGE_CLASSIFIER = "efficientnet_lite2"

    const val LEGACY_FACE_DETECTOR_FILE = "blaze_face_short_range.tflite"
    const val LEGACY_CLASSIFIER_FILE = "efficientnet_lite0.tflite"

    val models: List<MlModelSpec> = listOf(
        MlModelSpec(
            id = MODEL_FACE_DETECTOR,
            fileName = "blaze_face_full_range.tflite",
            displayName = "BlazeFace Full-Range Detector",
            summary = "Detects close and distant faces (up to ~5 m) with 6 landmarks for aligned grouping (192x192 float16)",
            license = "Apache-2.0 (MediaPipe)",
            downloadUrl = "https://storage.googleapis.com/mediapipe-models/face_detector/" +
                "blaze_face_full_range/float16/1/blaze_face_full_range.tflite",
            sizeBytes = 1083786L,
            sha256 = "3698b18f063835bc609069ef052228fbe86d9c9a6dc8dcb7c7c2d69aed2b181b",
            modelVersion = 2
        ),
        MlModelSpec(
            id = MODEL_FACE_EMBEDDER,
            fileName = "mobilefacenet.tflite",
            displayName = "MobileFaceNet Embeddings",
            summary = "Extracts 192-D AES-256-GCM encrypted face embeddings from eye-aligned crops",
            license = "BSD-3-Clause (FaceRecognitionAuth)",
            downloadUrl = "https://raw.githubusercontent.com/MCarlomagno/FaceRecognitionAuth/" +
                "82372440f26d699e13996014a01805f925dbcdbb/assets/mobilefacenet.tflite",
            sizeBytes = 5233552L,
            sha256 = "be4bc7cfc53f7bc336d0f28b1ab92535f618c913a422b683210750f6b5354854",
            modelVersion = 2
        ),
        MlModelSpec(
            id = MODEL_VISUAL_EMBEDDER,
            fileName = "mobilenet_v3_small.tflite",
            displayName = "MobileNetV3 Visual Embedder",
            summary = "Computes 1024-D visual embeddings for near-duplicate & burst detection",
            license = "Apache-2.0 (MediaPipe)",
            downloadUrl = "https://storage.googleapis.com/mediapipe-models/image_embedder/" +
                "mobilenet_v3_small/float32/1/mobilenet_v3_small.tflite",
            sizeBytes = 4117670L,
            sha256 = "bbbb4c51a55a53905af1daec995ca1aae355046f8839bb8c9f5ce9271394bc40",
            modelVersion = 2
        ),
        MlModelSpec(
            id = MODEL_IMAGE_CLASSIFIER,
            fileName = "efficientnet_lite2_int8.tflite",
            displayName = "EfficientNet-Lite2 Labels",
            summary = "Higher-accuracy 260x260 classifier for 1,000 concepts, smart search & document detection",
            license = "Apache-2.0 (MediaPipe)",
            downloadUrl = "https://storage.googleapis.com/mediapipe-models/image_classifier/" +
                "efficientnet_lite2/int8/1/efficientnet_lite2.tflite",
            sizeBytes = 7165461L,
            sha256 = "7fc3a7dbc1cd2833b162a54577afb47ab531d9c4b799ef11d90a4c56fe4ed5ad",
            modelVersion = 2
        )
    )

    private val byId: Map<String, MlModelSpec> = models.associateBy { it.id }

    fun findById(id: String): MlModelSpec? = byId[id]

    fun requiredModelIdsFor(feature: SmartFeatureKind): List<String> = when (feature) {
        SmartFeatureKind.PEOPLE_AND_FACES -> listOf(MODEL_FACE_DETECTOR, MODEL_FACE_EMBEDDER)
        SmartFeatureKind.VISUAL_DUPLICATES -> listOf(MODEL_VISUAL_EMBEDDER)
        SmartFeatureKind.IMAGE_LABELS -> listOf(MODEL_IMAGE_CLASSIFIER)
        SmartFeatureKind.QUALITY_AND_DOCUMENTS -> listOf(MODEL_IMAGE_CLASSIFIER)
    }
}
