package org.jellyfin.androidtv.ui.cinema

internal data class BentoCell(val index: Int, val x: Int, val y: Int, val width: Int, val height: Int)

/** Two-row bands can be recycled independently without splitting a tall tile. */
internal fun bentoLayout(columns: Int, decadeCounts: List<Int>, otherCount: Int): List<List<BentoCell>> {
	require(columns >= 4 && otherCount >= 0)
	val bands = mutableListOf<List<BentoCell>>()
	val largest = decadeCounts.indices.maxByOrNull { decadeCounts[it] }
	var decade = 0
	var other = decadeCounts.size
	val end = other + otherCount
	while (decade < decadeCounts.size || other < end) {
		val cells = mutableListOf<BentoCell>()
		// Divide the full width between the remaining neighbours, including a sparse tail.
		fun rows(start: Int, count: Int, left: Int, width: Int, singleRow: Boolean = false) {
			if (count == 0) return
			val top = if (singleRow) count else (count + 1) / 2
			for (i in 0 until count) {
				val row = i / top
				val size = if (row == 0) top else count - top
				val col = i % top
				val x = (col * width + size - 1) / size
				val next = ((col + 1) * width + size - 1) / size
				cells += BentoCell(start + i, left + x, row, next - x, if (count == 1 && !singleRow) 2 else 1)
			}
		}

		val cluster = when {
			decade == decadeCounts.size -> 0
			other == end -> columns
			else -> columns / 2
		}
		if (cluster > 0) {
			val remaining = decadeCounts.size - decade
			val before = requireNotNull(largest) - decade
			if (before == 0 || (before == 1 && cluster == 3)) {
				val side = minOf(remaining - 1, (cluster - 2) * 2)
				val width = if (side == 0) cluster else 2
				cells += BentoCell(largest, before, 0, width, 2)
				if (before == 0) {
					rows(decade + 1, side, width, cluster - width)
				} else {
					cells += BentoCell(decade, 0, 0, 1, if (side == 1) 2 else 1)
					if (side > 1) cells += BentoCell(decade + 2, 0, 1, 1, 1)
				}
				decade += 1 + side
			} else {
				val count = minOf(remaining, cluster * 2, if (before > 0) before else remaining)
				rows(decade, count, 0, cluster)
				decade += count
			}
		}

		val width = columns - cluster
		if (width > 0) {
			val remaining = end - other
			if (cluster == 0 && bands.isEmpty() && remaining in 3..width) {
				// A short category page gets a full-height lead tile and two rows beside it.
				val lead = if (remaining <= 4) width / 2 else 2
				cells += BentoCell(other++, 0, 0, lead, 2)
				rows(other, remaining - 1, lead, width - lead)
				other = end
			} else if (cluster == 0 && remaining <= width) {
				rows(other, remaining, 0, width, singleRow = true)
				other = end
			} else if (width == 3 && remaining >= 3) {
				// Beside the decade cluster, alternate one large tile with two medium tiles.
				if (bands.size % 2 == 0) {
					cells += BentoCell(other++, cluster, 0, 2, 2)
					rows(other, 2, cluster + 2, 1)
					other += 2
				} else {
					val count = minOf(remaining, 4)
					rows(other, count, cluster, width)
					other += count
				}
			} else if (width >= 4 && remaining > width) {
				val right = bands.size % 2 == 1
				cells += BentoCell(other++, if (right) columns - 2 else cluster, 0, 2, 2)
				// Absorb a small remainder or leave enough neighbours to fill a final row.
				val count = if (remaining <= width + 1) remaining - 1
				else minOf(remaining - 1 - (width + 1) / 2, width - 1)
				rows(other, count, if (right) cluster else cluster + 2, width - 2)
				other += count
			} else {
				val count = minOf(remaining, width * 2)
				rows(other, count, cluster, width)
				other += count
			}
		}
		bands += cells.sortedWith(compareBy({ it.y }, { it.x }))
	}
	return bands
}
