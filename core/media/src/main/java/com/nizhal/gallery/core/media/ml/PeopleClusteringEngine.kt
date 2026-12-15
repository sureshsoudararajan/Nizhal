package com.nizhal.gallery.core.media.ml

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class DetectedFaceBox(val left: Float, val top: Float, val right: Float, val bottom: Float, val confidence: Float)

data class FaceClusterSample(val faceId: Long, val existingClusterId: Long?, val embedding: FloatArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceClusterSample) return false
        return faceId == other.faceId &&
            existingClusterId == other.existingClusterId &&
            embedding.contentEquals(other.embedding)
    }

    override fun hashCode(): Int {
        var result = faceId.hashCode()
        result = 31 * result + (existingClusterId?.hashCode() ?: 0)
        result = 31 * result + embedding.contentHashCode()
        return result
    }
}

object MlVectorMath {
    fun l2Normalize(vector: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vector) {
            sumSq += v * v
        }
        val norm = sqrt(sumSq).toFloat()
        if (norm <= 1e-6f) return vector.copyOf()
        return FloatArray(vector.size) { index -> vector[index] / norm }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-8) 0f else (dot / denom).toFloat()
    }
}

/**
 * Pure Kotlin MediaPipe BlazeFace Short-Range anchor decoder + NMS and
 * centroid-based agglomerative face clustering engine.
 */
object PeopleClusteringEngine {
    private const val INPUT_SIZE = 128f
    private const val ANCHOR_COUNT = 896
    private const val DEFAULT_SCORE_THRESHOLD = 0.62f
    private const val DEFAULT_NMS_IOU_THRESHOLD = 0.35f
    const val DEFAULT_FACE_MATCH_THRESHOLD = 0.62f

    private val anchors: Array<FloatArray> by lazy { generateBlazeFaceShortRangeAnchors() }

    internal fun generateBlazeFaceShortRangeAnchors(): Array<FloatArray> {
        val result = ArrayList<FloatArray>(ANCHOR_COUNT)
        val gridSpecs = listOf(16 to 2, 8 to 6)
        for ((gridSize, anchorsPerCell) in gridSpecs) {
            for (y in 0 until gridSize) {
                val centerY = (y + 0.5f) / gridSize
                for (x in 0 until gridSize) {
                    val centerX = (x + 0.5f) / gridSize
                    repeat(anchorsPerCell) {
                        result.add(floatArrayOf(centerX, centerY))
                    }
                }
            }
        }
        return result.toTypedArray()
    }

    fun decodeBlazeFaceDetections(
        regressors: Array<FloatArray>,
        classificators: Array<FloatArray>,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
        iouThreshold: Float = DEFAULT_NMS_IOU_THRESHOLD,
        maxFaces: Int = 8
    ): List<DetectedFaceBox> {
        val count = minOf(regressors.size, classificators.size, anchors.size)
        val candidates = mutableListOf<DetectedFaceBox>()
        for (i in 0 until count) {
            val score = sigmoid(classificators[i][0].coerceIn(-50f, 50f))
            if (score < scoreThreshold) continue
            val reg = regressors[i]
            val anchor = anchors[i]
            val cx = reg[0] / INPUT_SIZE + anchor[0]
            val cy = reg[1] / INPUT_SIZE + anchor[1]
            val w = reg[2] / INPUT_SIZE
            val h = reg[3] / INPUT_SIZE
            val left = (cx - w / 2f).coerceIn(0f, 1f)
            val top = (cy - h / 2f).coerceIn(0f, 1f)
            val right = (cx + w / 2f).coerceIn(0f, 1f)
            val bottom = (cy + h / 2f).coerceIn(0f, 1f)
            if (right > left && bottom > top) {
                candidates.add(DetectedFaceBox(left, top, right, bottom, score))
            }
        }
        val sorted = candidates.sortedByDescending { it.confidence }
        val kept = mutableListOf<DetectedFaceBox>()
        for (box in sorted) {
            if (kept.none { computeIoU(it, box) > iouThreshold }) {
                kept.add(box)
                if (kept.size >= maxFaces) break
            }
        }
        return kept
    }

    /**
     * Assigns each new face embedding (where [FaceClusterSample.existingClusterId] is null)
     * to the closest existing cluster above [similarityThreshold], or groups unmatched faces
     * into temporary negative cluster keys (-1L, -2L, ...) that callers persist as new clusters.
     */
    fun assignClustersIncremental(
        existingFaces: List<FaceClusterSample>,
        newEmbeddings: List<FloatArray>,
        similarityThreshold: Float = DEFAULT_FACE_MATCH_THRESHOLD
    ): List<Long> {
        val centroids = mutableMapOf<Long, MutableList<FloatArray>>()
        for (sample in existingFaces) {
            val cid = sample.existingClusterId ?: continue
            if (sample.embedding.isEmpty()) continue
            centroids.getOrPut(cid) { mutableListOf() }.add(sample.embedding)
        }
        var nextTempClusterId = -1L
        val assignments = ArrayList<Long>(newEmbeddings.size)
        for (rawEmbedding in newEmbeddings) {
            val normalized = MlVectorMath.l2Normalize(rawEmbedding)
            var bestClusterId: Long? = null
            var bestSimilarity = similarityThreshold
            for ((clusterId, vectors) in centroids) {
                val centroid = computeCentroid(vectors)
                val similarity = MlVectorMath.cosineSimilarity(normalized, centroid)
                if (similarity >= bestSimilarity) {
                    bestSimilarity = similarity
                    bestClusterId = clusterId
                }
            }
            val assigned = bestClusterId ?: nextTempClusterId--
            centroids.getOrPut(assigned) { mutableListOf() }.add(normalized)
            assignments.add(assigned)
        }
        return assignments
    }

    private fun computeCentroid(vectors: List<FloatArray>): FloatArray {
        val dim = vectors.firstOrNull()?.size ?: return FloatArray(0)
        val sum = FloatArray(dim)
        for (vec in vectors) {
            if (vec.size != dim) continue
            for (i in 0 until dim) {
                sum[i] += vec[i]
            }
        }
        return MlVectorMath.l2Normalize(sum)
    }

    private fun computeIoU(a: DetectedFaceBox, b: DetectedFaceBox): Float {
        val interLeft = max(a.left, b.left)
        val interTop = max(a.top, b.top)
        val interRight = min(a.right, b.right)
        val interBottom = min(a.bottom, b.bottom)
        val interArea = max(0f, interRight - interLeft) * max(0f, interBottom - interTop)
        if (interArea <= 0f) return 0f
        val areaA = max(0f, a.right - a.left) * max(0f, a.bottom - a.top)
        val areaB = max(0f, b.right - b.left) * max(0f, b.bottom - b.top)
        val union = areaA + areaB - interArea
        return if (union <= 1e-6f) 0f else interArea / union
    }

    private fun sigmoid(x: Float): Float = (1.0f / (1.0f + exp(-x)))
}
