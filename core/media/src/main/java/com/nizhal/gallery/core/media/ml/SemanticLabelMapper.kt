package com.nizhal.gallery.core.media.ml

import java.util.Locale

data class ScoredImageLabel(val rawLabel: String, val confidence: Float)

data class MappedLabelsResult(val searchableTags: Set<String>, val isDocumentCandidate: Boolean)

/**
 * Expands raw ImageNet / EfficientNet labels into high-level searchable gallery tags
 * such as "beach", "food", "document", "nature", and "pet".
 */
object SemanticLabelMapper {

    val PRIMARY_CATEGORIES: List<String> = listOf(
        "beach",
        "food",
        "nature",
        "animal",
        "vehicle",
        "document",
        "building",
        "tech"
    )

    private val conceptKeywords: Map<String, Set<String>> = mapOf(
        "beach" to setOf(
            "seashore",
            "coast",
            "sandbar",
            "lakeside",
            "promontory",
            "breakwater",
            "snorkel",
            "bikini",
            "surfboard",
            "catamaran",
            "pier",
            "coral reef",
            "canoe",
            "speedboat",
            "lighthouse"
        ),
        "food" to setOf(
            "pizza",
            "cheeseburger",
            "hotdog",
            "ice cream",
            "ice lolly",
            "bagel",
            "pretzel",
            "burrito",
            "espresso",
            "cup",
            "plate",
            "guacamole",
            "carbonara",
            "strawberry",
            "banana",
            "orange",
            "pineapple",
            "bakery",
            "chocolate sauce",
            "trifle",
            "meat loaf",
            "french loaf",
            "soup",
            "broccoli",
            "mushroom",
            "lemon",
            "fig",
            "pomegranate",
            "custard",
            "dough",
            "consomme",
            "hot pot",
            "potpie",
            "mashed potato",
            "cauliflower",
            "bell pepper",
            "artichoke",
            "granny smith",
            "red wine",
            "spaghetti",
            "sandwich",
            "taco",
            "waffle",
            "pancake",
            "cookie",
            "muffin"
        ),
        "document" to setOf(
            "menu",
            "notebook",
            "binder",
            "book jacket",
            "comic book",
            "envelope",
            "newspaper",
            "crossword",
            "web site",
            "scoreboard"
        ),
        "tech" to setOf(
            "monitor",
            "screen",
            "desktop computer",
            "laptop",
            "keyboard",
            "mouse",
            "cellular telephone",
            "smartphone",
            "television",
            "tablet",
            "headphone",
            "camera",
            "digital watch"
        ),
        "nature" to setOf(
            "alp",
            "valley",
            "volcano",
            "cliff",
            "coral reef",
            "geyser",
            "lakeside",
            "seashore",
            "forest",
            "daisy",
            "sunflower",
            "rose",
            "yellow lady's slipper",
            "rapeseed",
            "mountain",
            "waterfall",
            "meadow",
            "park",
            "sunset",
            "garden"
        ),
        "animal" to setOf(
            "retriever",
            "terrier",
            "spaniel",
            "shepherd",
            "poodle",
            "beagle",
            "husky",
            "pug",
            "corgi",
            "tabby",
            "persian cat",
            "siamese cat",
            "egyptian cat",
            "tiger",
            "lion",
            "elephant",
            "bear",
            "bird",
            "monarch",
            "jay",
            "goldfish",
            "robin",
            "goose",
            "duck",
            "puppy",
            "kitten",
            "horse",
            "deer",
            "peacock",
            "parrot"
        ),
        "vehicle" to setOf(
            "sports car",
            "convertible",
            "minivan",
            "cab",
            "jeep",
            "limousine",
            "racer",
            "pickup",
            "scooter",
            "moped",
            "motorcycle",
            "bicycle",
            "streetcar",
            "passenger car",
            "airliner",
            "train",
            "locomotive",
            "bus",
            "truck",
            "helicopter"
        ),
        "building" to setOf(
            "castle",
            "palace",
            "church",
            "mosque",
            "monastery",
            "stupa",
            "library",
            "cinema",
            "restaurant",
            "patio",
            "bridge",
            "tower",
            "arch",
            "skyscraper"
        ),
        "people" to setOf(
            "suit",
            "groom",
            "jersey",
            "sweatshirt",
            "trench coat",
            "sunglasses",
            "mortarboard",
            "lab coat",
            "kimono",
            "sari",
            "sarong",
            "bow tie",
            "cardigan",
            "fur coat",
            "gown",
            "academic gown",
            "t-shirt",
            "poncho",
            "jean",
            "stole",
            "apron",
            "windbreaker",
            "velvet"
        )
    )

    private val documentStrongKeywords = setOf(
        "menu",
        "notebook",
        "binder",
        "envelope",
        "newspaper",
        "crossword"
    )

    private const val MIN_DOCUMENT_CONFIDENCE = 0.30f

    fun expandLabels(scoredLabels: List<ScoredImageLabel>, minConfidence: Float = 0.14f): MappedLabelsResult {
        val tags = linkedSetOf<String>()
        var isDocument = false
        for (item in scoredLabels) {
            if (item.confidence < minConfidence) continue
            val clean = item.rawLabel.trim().lowercase(Locale.ROOT)
            if (clean.isEmpty()) continue
            tags.add(clean)
            clean.split(' ', ',', '_').filter { it.length >= 3 }.forEach { token ->
                tags.add(token)
            }
            for ((concept, keywords) in conceptKeywords) {
                if (keywords.any { kw -> matchesKeyword(clean, kw) }) {
                    tags.add(concept)
                }
            }
            if (item.confidence >= MIN_DOCUMENT_CONFIDENCE &&
                documentStrongKeywords.any { kw -> matchesKeyword(clean, kw) }
            ) {
                isDocument = true
            }
        }
        return MappedLabelsResult(searchableTags = tags, isDocumentCandidate = isDocument)
    }

    private fun matchesKeyword(cleanLabel: String, keyword: String): Boolean {
        if (cleanLabel == keyword) return true
        val idx = cleanLabel.indexOf(keyword)
        if (idx < 0) return false
        val beforeOk = idx == 0 || !cleanLabel[idx - 1].isLetterOrDigit()
        val endIdx = idx + keyword.length
        val afterOk = endIdx == cleanLabel.length || !cleanLabel[endIdx].isLetterOrDigit()
        return beforeOk && afterOk
    }

    fun formatCsvForStorage(tags: Set<String>): String {
        if (tags.isEmpty()) return ""
        return tags.joinToString(prefix = "|", postfix = "|", separator = "|") {
            it.lowercase(Locale.ROOT).trim()
        }
    }
}
