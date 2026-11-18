package ru.ravel.ultunneladminpanel.service.app

/**
 * Version comparison for the update check.
 *
 * Versions are compared part by part: numeric parts numerically, so 1.10 is newer
 * than 1.9, and anything left over as text. A pre-release suffix ("1.4.0-rc1")
 * sorts below the plain release of the same number, the way users expect.
 */
object AppVersions {

	private val SEPARATORS = Regex("[.\\-_+]")

	/** Negative when [left] is older than [right], zero when equal, positive when newer. */
	fun compare(left: String?, right: String?): Int {
		val a = split(left)
		val b = split(right)
		val size = maxOf(a.size, b.size)
		for (index in 0 until size) {
			val partA = a.getOrNull(index)
			val partB = b.getOrNull(index)
			// "1.4" vs "1.4.0": a missing numeric tail is zero, a missing text tail
			// is the plain release, which outranks the suffixed build it ran out on.
			if (partA == null && partB == null) return 0
			if (partA == null) return if (isNumeric(partB)) compareParts("0", partB!!) else 1
			if (partB == null) return if (isNumeric(partA)) compareParts(partA, "0") else -1
			val result = compareParts(partA, partB)
			if (result != 0) return result
		}
		return 0
	}

	/** True when [candidate] is strictly newer than [current]. */
	fun isNewer(candidate: String?, current: String?): Boolean = compare(candidate, current) > 0

	private fun split(value: String?): List<String> = value
		?.trim()
		?.removePrefix("v")
		?.takeIf { it.isNotEmpty() }
		?.split(SEPARATORS)
		?.filter { it.isNotEmpty() }
		?: emptyList()

	private fun isNumeric(part: String?): Boolean = part != null && part.all { it.isDigit() }

	private fun compareParts(left: String, right: String): Int {
		val leftNumber = left.toLongOrNull()
		val rightNumber = right.toLongOrNull()
		return when {
			leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
			// A number outranks a suffix: 1.4.1 is newer than 1.4.rc1.
			leftNumber != null -> 1
			rightNumber != null -> -1
			else -> left.compareTo(right, ignoreCase = true)
		}
	}
}
