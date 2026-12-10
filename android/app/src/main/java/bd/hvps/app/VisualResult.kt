package bd.hvps.app

import org.json.JSONObject
import kotlin.math.max

enum class VisualDecision {
    MATCHED, UNCERTAIN, NO_MATCH, GPS_CONFLICT, INSUFFICIENT_REFERENCE_DATA
}

/** Reference vicinity is independent of the phone's GPS position and relative camera flow. */
data class VisualResult(
    val decision: VisualDecision,
    val landmarkId: String?,
    val vicinity: Point?,
    val uncertaintyM: Double?,
    val candidateCount: Int?,
    val searchRadiusM: Double?,
    val summary: String,
    val algorithmsExecuted: List<String> = emptyList(),
    val unavailableModels: List<String> = emptyList(),
    val rejectionReason: String? = null,
    val latencyMs: Double? = null,
    val label: String? = null,
    val isFixture: Boolean = false,
    val possibleLabel: String? = null,
    val evidenceStrength: String? = null,
    val positionVerified: Boolean = false,
    val rankingScore: Double? = null
) {
    companion object {
        @JvmStatic fun radius(accuracyM: Double?): Double =
            max(100.0, (accuracyM?.takeIf { it.isFinite() && it >= 0 } ?: 0.0) * 2)

        @JvmStatic fun fromFields(
            status: String, decisionState: String?, source: String?, landmarkId: String?,
            lat: Double, lon: Double, uncertaintyM: Double?, candidateCount: Int?, searchRadiusM: Double?
        ): VisualResult {
            val decision = if (decisionState.isNullOrBlank()) {
                if (status == "ok") VisualDecision.MATCHED else VisualDecision.NO_MATCH
            } else {
                VisualDecision.entries.firstOrNull { it.name == decisionState } ?: VisualDecision.UNCERTAIN
            }
            val uncertainty = uncertaintyM?.takeIf { it.isFinite() && it >= 0 }
            val id = landmarkId?.takeIf { it.isNotBlank() }
            val point = if (decision == VisualDecision.MATCHED && status == "ok" &&
                source == "visual_vicinity" && id != null && uncertainty != null) {
                runCatching { Point(lat, lon) }.getOrNull()
            } else null
            val safeDecision = if (decision == VisualDecision.MATCHED && point == null)
                VisualDecision.UNCERTAIN else decision
            val summary = when (safeDecision) {
                VisualDecision.MATCHED -> "Landmark recognized"
                VisualDecision.UNCERTAIN -> "Ambiguous landmark. Try another view."
                VisualDecision.NO_MATCH -> "No verified landmark. Retry from another view."
                VisualDecision.GPS_CONFLICT -> "GPS conflicts with visual evidence. Position unchanged."
                VisualDecision.INSUFFICIENT_REFERENCE_DATA -> "Reference coverage is insufficient for this area."
            }
            return VisualResult(safeDecision, id, point, uncertainty, candidateCount?.takeIf { it >= 0 },
                searchRadiusM?.takeIf { it.isFinite() && it >= 0 }, summary)
        }

        private fun executedAlgorithms(json: JSONObject): List<String> {
            val values = json.optJSONArray("algorithmsExecuted") ?: return emptyList()
            val names = ArrayList<String>()
            for (i in 0 until minOf(values.length(), 12)) {
                val item = values.opt(i)
                val name = when (item) {
                    is String -> item
                    is JSONObject -> if (item.optBoolean("executed", false)) item.optString("name") else ""
                    else -> ""
                }.trim().take(64)
                if (name.isNotBlank() && name !in names) names.add(name)
            }
            return names
        }

        @JvmStatic fun parse(json: JSONObject): VisualResult {
            val diagnostics = json.optJSONObject("retrieval") ?: json.optJSONObject("diagnostics")
            fun number(key: String): Double? {
                val n = if (json.has(key) && !json.isNull(key)) json.optDouble(key, Double.NaN)
                    else diagnostics?.optDouble(key, Double.NaN) ?: Double.NaN
                return n.takeIf { it.isFinite() && it >= 0 }
            }
            val raw = if (json.optBoolean("gpsConflict", false)) "GPS_CONFLICT" else json.optString("decisionState").ifBlank {
                json.optJSONObject("diagnostics")?.optString("decisionState").orEmpty()
            }
            return fromFields(
                json.optString("status"), raw, json.optString("source"), json.optString("landmarkId"),
                json.optDouble("lat", Double.NaN), json.optDouble("lon", Double.NaN), number("uncertaintyM"),
                number("candidateCount")?.toInt(),
                number("searchRadiusM") ?: number("radiusM") ?: number("calculatedRadiusM")
            ).copy(
                algorithmsExecuted = executedAlgorithms(json),
                unavailableModels = listOf("sift", "xfeat", "mixvpr").filter {
                    val availability = json.optJSONObject("modelAvailability")
                    availability?.has(it) == true && !availability.isNull(it) && !availability.optBoolean(it, false)
                },
                rejectionReason = json.optString("rejectionReason").takeIf { it.isNotBlank() }?.take(160),
                latencyMs = number("latencyMs"),
                label = json.optString("label").takeIf { it.isNotBlank() }?.take(160),
                isFixture = json.optBoolean("isFixture", false),
                possibleLabel = json.optJSONObject("possibleLandmark")?.optString("label")?.takeIf { it.isNotBlank() }?.take(80),
                evidenceStrength = json.optJSONObject("possibleLandmark")?.optString("evidenceStrength")?.takeIf { it.isNotBlank() },
                positionVerified = json.optBoolean("positionVerified", raw == "MATCHED"),
                rankingScore = json.optJSONObject("possibleLandmark")?.optDouble("rankingScore")?.takeIf { it.isFinite() }
                    ?: number("confidence")
            )
        }
    }
}
