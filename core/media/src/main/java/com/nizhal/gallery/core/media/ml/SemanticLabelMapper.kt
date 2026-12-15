package com.nizhal.gallery.core.media.ml

import java.util.Locale

data class ScoredImageLabel(val rawLabel: String, val confidence: Float)

data class MappedLabelsResult(val searchableTags: Set<String>, val isDocumentCandidate: Boolean)

/**
 * Expands raw ImageNet / EfficientNet labels into high-level searchable gallery tags
 * such as "beach", "food", "document", "nature", and "pet".
 */
object SemanticLabelMapper {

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
            "sunglass",
            "surfboard",
            "catamaran",
            "pier"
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
            "strawberry",
            "red wine"
        ),
        "document" to setOf(
            "menu",
            "notebook",
            "binder",
            "book jacket",
            "comic book",
            "envelope",
            "newspaper",
            "packet",
            "crossword",
            "monitor",
            "screen",
            "desktop computer",
            "laptop",
            "web site",
            "rule",
            "rubber eraser",
            "fountain pen",
            "ballpoint"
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
            "rapeseed"
        ),
        "animal" to setOf(
            "retriever",
            "terrier",
            "spaniel",
            "shepherd",
            "poodle",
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
            "duck"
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
            "airliner"
        )
    )

    private val documentStrongKeywords = conceptKeywords.getValue("document")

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
                if (keywords.any { kw -> clean.contains(kw) }) {
                    tags.add(concept)
                }
            }
            if (documentStrongKeywords.any { kw -> clean.contains(kw) }) {
                isDocument = true
            }
        }
        return MappedLabelsResult(searchableTags = tags, isDocumentCandidate = isDocument)
    }

    fun formatCsvForStorage(tags: Set<String>): String {
        if (tags.isEmpty()) return ""
        return tags.joinToString(prefix = "|", postfix = "|", separator = "|") {
            it.lowercase(Locale.ROOT).trim()
        }
    }
}
