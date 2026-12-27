package com.nizhal.gallery.core.media.ml

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class FaceKeypoint(val x: Float, val y: Float)

data class DetectedFaceBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val confidence: Float,
    val rightEye: FaceKeypoint? = null,
    val leftEye: FaceKeypoint? = null,
    val noseTip: FaceKeypoint? = null,
    val mouthCenter: FaceKeypoint? = null
)

data class FaceClusterSample(val faceId: Long, val existingClusterId: Long?, val embedding: FloatArray, val weight: Float = 1.0f) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceClusterSample) return false
        return faceId == other.faceId &&
            existingClusterId == other.existingClusterId &&
            weight == other.weight &&
            embedding.contentEquals(other.embedding)
    }

    override fun hashCode(): Int {
        var result = faceId.hashCode()
        result = 31 * result + (existingClusterId?.hashCode() ?: 0)
        result = 31 * result + weight.hashCode()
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

    fun dotProduct(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
        }
        return dot.toFloat()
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
 * In-memory running-centroid index for O(C * D) incremental face clustering without
 * decrypting the SQLite face store or recomputing centroids from scratch on every photo.
 */
class ClusterCentroidIndex(existingFaces: List<FaceClusterSample> = emptyList()) {
    private class Accumulator(val sum: FloatArray, var count: Float) {
        var centroid: FloatArray = MlVectorMath.l2Normalize(sum)

        fun add(normalized: FloatArray, weight: Float) {
            val w = weight.coerceIn(0.1f, 2.0f)
            if (normalized.size != sum.size) return
            for (i in sum.indices) {
                sum[i] += normalized[i] * w
            }
            count += w
            centroid = MlVectorMath.l2Normalize(sum)
        }
    }

    private val clusters = LinkedHashMap<Long, Accumulator>()
    private var nextTempClusterId = -1L

    init {
        for (sample in existingFaces) {
            val cid = sample.existingClusterId ?: continue
            if (sample.embedding.isEmpty()) continue
            addVector(cid, MlVectorMath.l2Normalize(sample.embedding), sample.weight)
        }
    }

    fun assign(
        rawEmbedding: FloatArray,
        weight: Float = 1.0f,
        similarityThreshold: Float = PeopleClusteringEngine.DEFAULT_FACE_MATCH_THRESHOLD
    ): Long {
        if (rawEmbedding.isEmpty()) return nextTempClusterId--
        val normalized = MlVectorMath.l2Normalize(rawEmbedding)
        var bestClusterId: Long? = null
        var bestSimilarity = similarityThreshold
        for ((clusterId, acc) in clusters) {
            val sim = MlVectorMath.dotProduct(normalized, acc.centroid)
            if (sim >= bestSimilarity) {
                bestSimilarity = sim
                bestClusterId = clusterId
            }
        }
        val assigned = bestClusterId ?: nextTempClusterId--
        addVector(assigned, normalized, weight)
        return assigned
    }

    fun assignBatch(
        newEmbeddings: List<FloatArray>,
        weights: List<Float>? = null,
        similarityThreshold: Float = PeopleClusteringEngine.DEFAULT_FACE_MATCH_THRESHOLD
    ): List<Long> {
        val result = ArrayList<Long>(newEmbeddings.size)
        newEmbeddings.forEachIndexed { idx, vec ->
            val w = weights?.getOrNull(idx) ?: 1.0f
            result.add(assign(vec, w, similarityThreshold))
        }
        return result
    }

    fun remapClusterId(tempClusterId: Long, persistedClusterId: Long) {
        if (tempClusterId == persistedClusterId) return
        val acc = clusters.remove(tempClusterId) ?: return
        val existing = clusters[persistedClusterId]
        if (existing == null) {
            clusters[persistedClusterId] = acc
        } else {
            for (i in existing.sum.indices) {
                if (i < acc.sum.size) existing.sum[i] += acc.sum[i]
            }
            existing.count += acc.count
            existing.centroid = MlVectorMath.l2Normalize(existing.sum)
        }
    }

    private fun addVector(clusterId: Long, normalized: FloatArray, weight: Float) {
        val acc = clusters[clusterId]
        if (acc == null) {
            val w = weight.coerceIn(0.1f, 2.0f)
            val weighted = FloatArray(normalized.size) { i -> normalized[i] * w }
            clusters[clusterId] = Accumulator(weighted, w)
        } else {
            acc.add(normalized, weight)
        }
    }
}

/**
 * Pure Kotlin MediaPipe BlazeFace (both Short-Range 128x128/896-anchor and
 * Full-Range 192x192/2304-anchor) decoder with 6-keypoint extraction, letterbox
 * unprojection, weighted NMS blending, and centroid-based agglomerative face clustering.
 */
object PeopleClusteringEngine {
    private const val SHORT_RANGE_INPUT_SIZE = 128f
    private const val SHORT_RANGE_ANCHOR_COUNT = 896
    private const val FULL_RANGE_INPUT_SIZE = 192f
    private const val FULL_RANGE_ANCHOR_COUNT = 2304
    private const val FULL_RANGE_GRID_SIZE = 48
    const val DEFAULT_SCORE_THRESHOLD = 0.55f
    private const val DEFAULT_NMS_IOU_THRESHOLD = 0.30f
    const val DEFAULT_MAX_FACES = 24
    const val MIN_FACE_BOX_FRACTION = 0.025f
    const val DEFAULT_FACE_MATCH_THRESHOLD = 0.60f
    const val AUTO_MERGE_CLUSTER_THRESHOLD = 0.72f
    private val DEFAULT_PERSON_NAME_REGEX = Regex("^Person \\d+$")

    private val shortRangeAnchors: Array<FloatArray> by lazy { generateBlazeFaceShortRangeAnchors() }
    private val fullRangeAnchors: Array<FloatArray> by lazy { generateBlazeFaceFullRangeAnchors() }

    internal fun generateBlazeFaceShortRangeAnchors(): Array<FloatArray> {
        val result = ArrayList<FloatArray>(SHORT_RANGE_ANCHOR_COUNT)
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

    internal fun generateBlazeFaceFullRangeAnchors(): Array<FloatArray> {
        val result = ArrayList<FloatArray>(FULL_RANGE_ANCHOR_COUNT)
        for (y in 0 until FULL_RANGE_GRID_SIZE) {
            val centerY = (y + 0.5f) / FULL_RANGE_GRID_SIZE
            for (x in 0 until FULL_RANGE_GRID_SIZE) {
                val centerX = (x + 0.5f) / FULL_RANGE_GRID_SIZE
                result.add(floatArrayOf(centerX, centerY))
            }
        }
        return result.toTypedArray()
    }

    fun decodeBlazeFaceDetections(
        regressors: Array<FloatArray>,
        classificators: Array<FloatArray>,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
        iouThreshold: Float = DEFAULT_NMS_IOU_THRESHOLD,
        maxFaces: Int = DEFAULT_MAX_FACES,
        letterboxPadX: Float = 0f,
        letterboxPadY: Float = 0f
    ): List<DetectedFaceBox> {
        val isFullRange = regressors.size >= FULL_RANGE_ANCHOR_COUNT
        val anchors = if (isFullRange) fullRangeAnchors else shortRangeAnchors
        val inputSize = if (isFullRange) FULL_RANGE_INPUT_SIZE else SHORT_RANGE_INPUT_SIZE
        val count = minOf(regressors.size, classificators.size, anchors.size)
        val scaleX = (1f - 2f * letterboxPadX).coerceAtLeast(1e-4f)
        val scaleY = (1f - 2f * letterboxPadY).coerceAtLeast(1e-4f)

        fun unprojectX(nx: Float): Float = ((nx - letterboxPadX) / scaleX).coerceIn(0f, 1f)
        fun unprojectY(ny: Float): Float = ((ny - letterboxPadY) / scaleY).coerceIn(0f, 1f)

        val candidates = mutableListOf<DetectedFaceBox>()
        for (i in 0 until count) {
            val score = sigmoid(classificators[i][0].coerceIn(-50f, 50f))
            if (score < scoreThreshold) continue
            val reg = regressors[i]
            val anchor = anchors[i]
            val cx = reg[0] / inputSize + anchor[0]
            val cy = reg[1] / inputSize + anchor[1]
            val w = reg[2] / inputSize
            val h = reg[3] / inputSize
            val left = unprojectX(cx - w / 2f)
            val top = unprojectY(cy - h / 2f)
            val right = unprojectX(cx + w / 2f)
            val bottom = unprojectY(cy + h / 2f)
            val boxW = right - left
            val boxH = bottom - top
            if (boxW < MIN_FACE_BOX_FRACTION || boxH < MIN_FACE_BOX_FRACTION) continue

            val hasKeypoints = reg.size >= 12
            val rightEye = if (hasKeypoints) {
                FaceKeypoint(unprojectX(reg[4] / inputSize + anchor[0]), unprojectY(reg[5] / inputSize + anchor[1]))
            } else {
                null
            }
            val leftEye = if (hasKeypoints) {
                FaceKeypoint(unprojectX(reg[6] / inputSize + anchor[0]), unprojectY(reg[7] / inputSize + anchor[1]))
            } else {
                null
            }
            val noseTip = if (hasKeypoints) {
                FaceKeypoint(unprojectX(reg[8] / inputSize + anchor[0]), unprojectY(reg[9] / inputSize + anchor[1]))
            } else {
                null
            }
            val mouthCenter = if (hasKeypoints) {
                FaceKeypoint(unprojectX(reg[10] / inputSize + anchor[0]), unprojectY(reg[11] / inputSize + anchor[1]))
            } else {
                null
            }
            candidates.add(DetectedFaceBox(left, top, right, bottom, score, rightEye, leftEye, noseTip, mouthCenter))
        }
        return weightedNonMaxSuppression(candidates, iouThreshold, maxFaces)
    }

    /**
     * MediaPipe-style weighted NMS: clusters overlapping boxes and blends coordinates
     * and facial keypoints proportional to confidence score for tighter alignment.
     */
    private fun weightedNonMaxSuppression(candidates: List<DetectedFaceBox>, iouThreshold: Float, maxFaces: Int): List<DetectedFaceBox> {
        if (candidates.isEmpty()) return emptyList()
        val remaining = candidates.sortedByDescending { it.confidence }.toMutableList()
        val kept = mutableListOf<DetectedFaceBox>()

        while (remaining.isNotEmpty() && kept.size < maxFaces) {
            val anchor = remaining.removeAt(0)
            val overlapping = mutableListOf(anchor)
            val iter = remaining.iterator()
            while (iter.hasNext()) {
                val other = iter.next()
                if (computeIoU(anchor, other) > iouThreshold) {
                    overlapping.add(other)
                    iter.remove()
                }
            }
            kept.add(blendDetections(overlapping))
        }
        return kept
    }

    private fun blendDetections(group: List<DetectedFaceBox>): DetectedFaceBox {
        if (group.size == 1) return group.first()
        var totalWeight = 0f
        var left = 0f
        var top = 0f
        var right = 0f
        var bottom = 0f
        var maxScore = 0f
        var rEyeX = 0f
        var rEyeY = 0f
        var rEyeW = 0f
        var lEyeX = 0f
        var lEyeY = 0f
        var lEyeW = 0f
        var noseX = 0f
        var noseY = 0f
        var noseW = 0f
        var mouthX = 0f
        var mouthY = 0f
        var mouthW = 0f

        for (box in group) {
            val w = box.confidence
            totalWeight += w
            left += box.left * w
            top += box.top * w
            right += box.right * w
            bottom += box.bottom * w
            if (box.confidence > maxScore) maxScore = box.confidence
            box.rightEye?.let {
                rEyeX += it.x * w
                rEyeY += it.y * w
                rEyeW += w
            }
            box.leftEye?.let {
                lEyeX += it.x * w
                lEyeY += it.y * w
                lEyeW += w
            }
            box.noseTip?.let {
                noseX += it.x * w
                noseY += it.y * w
                noseW += w
            }
            box.mouthCenter?.let {
                mouthX += it.x * w
                mouthY += it.y * w
                mouthW += w
            }
        }
        if (totalWeight <= 1e-6f) return group.first()
        return DetectedFaceBox(
            left = left / totalWeight,
            top = top / totalWeight,
            right = right / totalWeight,
            bottom = bottom / totalWeight,
            confidence = maxScore,
            rightEye = if (rEyeW > 0f) FaceKeypoint(rEyeX / rEyeW, rEyeY / rEyeW) else null,
            leftEye = if (lEyeW > 0f) FaceKeypoint(lEyeX / lEyeW, lEyeY / lEyeW) else null,
            noseTip = if (noseW > 0f) FaceKeypoint(noseX / noseW, noseY / noseW) else null,
            mouthCenter = if (mouthW > 0f) FaceKeypoint(mouthX / mouthW, mouthY / mouthW) else null
        )
    }

    data class ClusterCentroidEntry(
        val clusterId: Long,
        val name: String,
        val isHidden: Boolean,
        val centroid: FloatArray,
        val faceCount: Int
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ClusterCentroidEntry) return false
            return clusterId == other.clusterId &&
                name == other.name &&
                isHidden == other.isHidden &&
                faceCount == other.faceCount &&
                centroid.contentEquals(other.centroid)
        }

        override fun hashCode(): Int {
            var result = clusterId.hashCode()
            result = 31 * result + name.hashCode()
            result = 31 * result + isHidden.hashCode()
            result = 31 * result + faceCount
            result = 31 * result + centroid.contentHashCode()
            return result
        }
    }

    fun isDefaultPersonClusterName(name: String): Boolean = DEFAULT_PERSON_NAME_REGEX.matches(name.trim())

    /**
     * Scores a detected face for centroid weighting so sharp, large, frontal faces anchor
     * person clusters more strongly than tiny, profile, or motion-blurred detections.
     */
    fun computeFaceQualityWeight(box: DetectedFaceBox, sharpnessScore: Double? = null): Float {
        val confFactor = box.confidence.coerceIn(0.4f, 1.0f)
        val area = ((box.right - box.left) * (box.bottom - box.top)).coerceAtLeast(0f)
        val sizeFactor = (sqrt(area) / 0.18f).coerceIn(0.35f, 1.15f)
        val frontalFactor = computeFrontalSymmetryFactor(box)
        val sharpFactor = if (sharpnessScore != null && sharpnessScore >= 0.0) {
            (sharpnessScore.toFloat() / 120f).coerceIn(0.55f, 1.15f)
        } else {
            1.0f
        }
        return (confFactor * sizeFactor * frontalFactor * sharpFactor).coerceIn(0.25f, 2.0f)
    }

    private fun computeFrontalSymmetryFactor(box: DetectedFaceBox): Float {
        val rEye = box.rightEye ?: return 1.0f
        val lEye = box.leftEye ?: return 1.0f
        val nose = box.noseTip ?: return 1.0f
        val minEyeX = min(rEye.x, lEye.x)
        val maxEyeX = max(rEye.x, lEye.x)
        val span = maxEyeX - minEyeX
        if (span <= 0.005f) return 1.0f
        val eyeCenterX = (minEyeX + maxEyeX) * 0.5f
        val offsetRatio = (kotlin.math.abs(nose.x - eyeCenterX) / span).coerceIn(0f, 1.5f)
        return (1.1f - offsetRatio * 0.55f).coerceIn(0.45f, 1.1f)
    }

    /**
     * Finds safe `(sourceClusterId to targetClusterId)` merge pairs among default auto-named
     * (`"Person N"`) visible clusters whose centroids meet [similarityThreshold].
     * Never auto-merges user-renamed or hidden clusters.
     */
    fun findUnnamedMergePairs(
        clusters: List<ClusterCentroidEntry>,
        similarityThreshold: Float = AUTO_MERGE_CLUSTER_THRESHOLD
    ): List<Pair<Long, Long>> {
        val eligible = clusters
            .filter { !it.isHidden && isDefaultPersonClusterName(it.name) && it.centroid.isNotEmpty() && it.faceCount > 0 }
            .sortedWith(compareByDescending<ClusterCentroidEntry> { it.faceCount }.thenBy { it.clusterId })
        if (eligible.size < 2) return emptyList()

        val mergedInto = mutableMapOf<Long, Long>()
        fun findRoot(id: Long): Long {
            var cur = id
            while (true) {
                val parent = mergedInto[cur] ?: return cur
                cur = parent
            }
        }

        val pairs = mutableListOf<Pair<Long, Long>>()
        for (i in eligible.indices) {
            val primary = eligible[i]
            if (findRoot(primary.clusterId) != primary.clusterId) continue
            for (j in i + 1 until eligible.size) {
                val candidate = eligible[j]
                if (findRoot(candidate.clusterId) != candidate.clusterId) continue
                val sim = MlVectorMath.cosineSimilarity(primary.centroid, candidate.centroid)
                if (sim >= similarityThreshold) {
                    mergedInto[candidate.clusterId] = primary.clusterId
                    pairs.add(candidate.clusterId to primary.clusterId)
                }
            }
        }
        return pairs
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
        val index = ClusterCentroidIndex(existingFaces)
        return index.assignBatch(newEmbeddings, similarityThreshold = similarityThreshold)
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
