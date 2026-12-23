package com.nizhal.gallery.core.media.ml

import com.nizhal.gallery.core.media.model.MediaItem

enum class SmartDuplicateReason {
    EXACT_FILE,
    PERCEPTUAL_HASH,
    VISUAL_EMBEDDING
}

data class SmartDuplicateCandidate(
    val mediaId: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val dHash: Long?,
    val visualEmbedding: FloatArray?,
    val sharpnessScore: Double?
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SmartDuplicateCandidate) return false
        return mediaId == other.mediaId &&
            width == other.width &&
            height == other.height &&
            sizeBytes == other.sizeBytes &&
            dHash == other.dHash &&
            visualEmbedding.contentEqualsNullable(other.visualEmbedding) &&
            sharpnessScore == other.sharpnessScore
    }

    override fun hashCode(): Int {
        var result = mediaId.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + sizeBytes.hashCode()
        result = 31 * result + (dHash?.hashCode() ?: 0)
        result = 31 * result + (visualEmbedding?.contentHashCode() ?: 0)
        result = 31 * result + (sharpnessScore?.hashCode() ?: 0)
        return result
    }
}

data class SmartDuplicateGroup(
    val key: String,
    val items: List<MediaItem>,
    val bestMediaId: Long,
    val reason: SmartDuplicateReason,
    val wastedBytes: Long
)

/**
 * Combines perceptual difference hashing (`dHash` Hamming distance) and MobileNetV3
 * cosine-similarity embeddings to detect exact & near-duplicate photos and pick
 * the highest-quality "best" shot to keep.
 */
object SmartDuplicateDetector {
    private const val DEFAULT_DHASH_MAX_DISTANCE = 6
    private const val DEFAULT_EMBEDDING_MIN_SIMILARITY = 0.92f
    private const val MAX_ASPECT_RATIO_DIFF = 0.25f

    fun groupNearDuplicates(
        candidates: List<SmartDuplicateCandidate>,
        exactMatchPairs: List<Pair<Long, Long>> = emptyList(),
        maxHammingDistance: Int = DEFAULT_DHASH_MAX_DISTANCE,
        minEmbeddingSimilarity: Float = DEFAULT_EMBEDDING_MIN_SIMILARITY
    ): List<Pair<SmartDuplicateReason, List<Long>>> {
        if (candidates.size < 2) return emptyList()
        val idToIdx = HashMap<Long, Int>(candidates.size)
        val normalizedEmbeds = Array<FloatArray?>(candidates.size) { idx ->
            candidates[idx].visualEmbedding?.takeIf { it.isNotEmpty() }?.let(MlVectorMath::l2Normalize)
        }
        val aspectRatios = FloatArray(candidates.size) { idx ->
            val c = candidates[idx]
            if (c.width > 0 && c.height > 0) c.width.toFloat() / c.height.toFloat() else 0f
        }
        candidates.forEachIndexed { idx, c -> idToIdx[c.mediaId] = idx }
        val parent = IntArray(candidates.size) { it }
        val edgeReason = HashMap<Int, SmartDuplicateReason>()

        fun find(x: Int): Int {
            var cur = x
            while (parent[cur] != cur) {
                parent[cur] = parent[parent[cur]]
                cur = parent[cur]
            }
            return cur
        }

        fun union(a: Int, b: Int, reason: SmartDuplicateReason) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) {
                parent[rb] = ra
                val existing = edgeReason[ra]
                if (existing == null || reason.ordinal < existing.ordinal) {
                    edgeReason[ra] = reason
                }
            }
        }

        for ((idA, idB) in exactMatchPairs) {
            val i = idToIdx[idA] ?: continue
            val j = idToIdx[idB] ?: continue
            union(i, j, SmartDuplicateReason.EXACT_FILE)
        }

        for (i in 0 until candidates.size) {
            val ci = candidates[i]
            val ei = normalizedEmbeds[i]
            val ai = aspectRatios[i]
            for (j in (i + 1) until candidates.size) {
                if (find(i) == find(j)) continue
                val cj = candidates[j]
                val hashMatch = ci.dHash != null &&
                    cj.dHash != null &&
                    MlTfliteInferenceEngine.hammingDistance(ci.dHash, cj.dHash) <= maxHammingDistance
                if (hashMatch) {
                    union(i, j, SmartDuplicateReason.PERCEPTUAL_HASH)
                    continue
                }
                val ej = normalizedEmbeds[j]
                if (ei != null && ej != null && ei.size == ej.size) {
                    val aj = aspectRatios[j]
                    val aspectCompatible = ai <= 0f ||
                        aj <= 0f ||
                        kotlin.math.abs(ai - aj) / maxOf(ai, aj) <= MAX_ASPECT_RATIO_DIFF
                    if (aspectCompatible && MlVectorMath.dotProduct(ei, ej) >= minEmbeddingSimilarity) {
                        union(i, j, SmartDuplicateReason.VISUAL_EMBEDDING)
                    }
                }
            }
        }

        val clusters = linkedMapOf<Int, MutableList<Long>>()
        for (i in 0 until candidates.size) {
            val root = find(i)
            clusters.getOrPut(root) { mutableListOf() }.add(candidates[i].mediaId)
        }
        return clusters.entries
            .filter { it.value.size >= 2 }
            .map { (root, ids) ->
                val reason = edgeReason[root] ?: SmartDuplicateReason.PERCEPTUAL_HASH
                reason to ids
            }
    }

    fun pickBestCandidateId(candidates: List<SmartDuplicateCandidate>): Long {
        if (candidates.isEmpty()) return -1L
        return candidates.maxWithOrNull(
            compareBy<SmartDuplicateCandidate>(
                { it.width.toLong() * it.height.toLong() },
                { it.sharpnessScore ?: 0.0 },
                { it.sizeBytes }
            )
        )?.mediaId ?: candidates.first().mediaId
    }
}

private fun FloatArray?.contentEqualsNullable(other: FloatArray?): Boolean {
    if (this === other) return true
    if (this == null || other == null) return false
    return this.contentEquals(other)
}
