package com.mydairy.admin

/**
 * Verified Dairy Quantity & Rate Calculation engine.
 * - Never fabricates default production rates or density values.
 * - Validates slab boundaries so overlapping or missing slabs block collection safely.
 */
data class RateSlab(
    val fatMin: Double,
    val fatMax: Double,
    val snfMin: Double? = null,
    val snfMax: Double? = null,
    val ratePerLitre: Double
)

enum class MilkType { COW, BUFFALO }

object RateCalculator {
    /**
     * Converts KG to Litres ONLY when a positive verified density is configured by Admin.
     */
    fun weightKgToLitres(weightKg: Double?, configuredDensityKgPerLitre: Double?): Double? {
        if (weightKg == null || weightKg <= 0.0) return null
        if (configuredDensityKgPerLitre == null || configuredDensityKgPerLitre <= 0.0) return null
        return weightKg / configuredDensityKgPerLitre
    }

    /**
     * Detects any overlapping FAT slabs before activating a rate chart.
     */
    fun hasOverlappingSlabs(slabs: List<RateSlab>): Boolean {
        val sorted = slabs.sortedBy { it.fatMin }
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val curr = sorted[i]
            val fatOverlaps = curr.fatMin < prev.fatMax
            val snfOverlaps = if (prev.snfMin != null && prev.snfMax != null && curr.snfMin != null && curr.snfMax != null) {
                curr.snfMin < prev.snfMax && curr.snfMax > prev.snfMin
            } else true
            if (fatOverlaps && snfOverlaps) return true
        }
        return false
    }

    /**
     * Finds the exact matching slab for FAT (and optional SNF). Returns null if missing.
     */
    fun findMatchingSlab(slabs: List<RateSlab>, fat: Double, snf: Double?): RateSlab? {
        return slabs.firstOrNull { slab ->
            val fatOk = fat in slab.fatMin..slab.fatMax
            val snfOk = if (slab.snfMin != null && slab.snfMax != null) {
                snf != null && snf in slab.snfMin..slab.snfMax
            } else true
            fatOk && snfOk
        }
    }

    fun calculateTotal(litres: Double, ratePerLitre: Double): Double =
        (litres * ratePerLitre).coerceAtLeast(0.0)
}
