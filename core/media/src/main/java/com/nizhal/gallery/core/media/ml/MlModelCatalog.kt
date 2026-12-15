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
    val sha256: String
)

/**
 * Catalog of downloadable, permissively licensed on-device TensorFlow Lite / LiteRT models.
 * Zero weights are bundled in the APK; all models are downloaded over HTTPS on user demand
 * and verified with exact byte size + SHA-256 checksums.
 */
object MlModelCatalog {
    const val MODEL_FACE_DETECTOR = "blazeface_short_range"
    const val MODEL_FACE_EMBEDDER = "mobilefacenet"
    const val MODEL_VISUAL_EMBEDDER = "mobilenet_v3_embed"
    const val MODEL_IMAGE_CLASSIFIER = "efficientnet_lite0"

    val models: List<MlModelSpec> = listOf(
        MlModelSpec(
            id = MODEL_FACE_DETECTOR,
            fileName = "blaze_face_short_range.tflite",
            displayName = "BlazeFace Detector",
            summary = "Detects faces on-device for People grouping (128x128 float16)",
            license = "Apache-2.0 (MediaPipe)",
            downloadUrl = "https://storage.googleapis.com/mediapipe-models/face_detector/" +
                "blaze_face_short_range/float16/1/blaze_face_short_range.tflite",
            sizeBytes = 229746L,
            sha256 = "b4578f35940bf5a1a655214a1cce5cab13eba73c1297cd78e1a04c2380b0152f"
        ),
        MlModelSpec(
            id = MODEL_FACE_EMBEDDER,
            fileName = "mobilefacenet.tflite",
            displayName = "MobileFaceNet Embeddings",
            summary = "Extracts 192-D encrypted face embeddings to match People across photos",
            license = "BSD-3-Clause (FaceRecognitionAuth)",
            downloadUrl = "https://raw.githubusercontent.com/MCarlomagno/FaceRecognitionAuth/" +
                "82372440f26d699e13996014a01805f925dbcdbb/assets/mobilefacenet.tflite",
            sizeBytes = 5233552L,
            sha256 = "be4bc7cfc53f7bc336d0f28b1ab92535f618c913a422b683210750f6b5354854"
        ),
        MlModelSpec(
            id = MODEL_VISUAL_EMBEDDER,
            fileName = "mobilenet_v3_small.tflite",
            displayName = "MobileNetV3 Visual Embedder",
            summary = "Computes 1024-D visual embeddings for near-duplicate detection",
            license = "Apache-2.0 (MediaPipe)",
            downloadUrl = "https://storage.googleapis.com/mediapipe-models/image_embedder/" +
                "mobilenet_v3_small/float32/1/mobilenet_v3_small.tflite",
            sizeBytes = 4117670L,
            sha256 = "bbbb4c51a55a53905af1daec995ca1aae355046f8839bb8c9f5ce9271394bc40"
        ),
        MlModelSpec(
            id = MODEL_IMAGE_CLASSIFIER,
            fileName = "efficientnet_lite0.tflite",
            displayName = "EfficientNet-Lite0 Labels",
            summary = "Classifies 1,000 image concepts for smart search & document detection",
            license = "Apache-2.0 (MediaPipe)",
            downloadUrl = "https://storage.googleapis.com/mediapipe-models/image_classifier/" +
                "efficientnet_lite0/int8/1/efficientnet_lite0.tflite",
            sizeBytes = 5434517L,
            sha256 = "bc2ffe19c1118de0c0c2a9088992da5589722656e0fba81421385300a4a34b16"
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
