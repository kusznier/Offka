package app.kusz.offka.core.port

import java.util.Locale

/** A point on the map, always within range. Printing it reveals nothing. */
@ConsistentCopyVisibility
data class Coordinates private constructor(val latitude: Double, val longitude: Double) {
    /** Both always with a decimal point and never with an exponent. Six places are about 10 cm. */
    val latitudeText: String get() = latitude.toPlainText()
    val longitudeText: String get() = longitude.toPlainText()

    override fun toString() = "Coordinates"

    companion object {
        /** Null when out of range. */
        fun of(latitude: Double, longitude: Double): Coordinates? =
            if (latitude in -90.0..90.0 && longitude in -180.0..180.0) Coordinates(latitude, longitude) else null

        /**
         * Reads "50.0614, 19.9366", "50,0614 19,9366", or a `geo:` link anywhere in [text].
         * Null when there are none or they are out of range.
         */
        fun parse(text: String): Coordinates? {
            // The name of a shared place comes before its link.
            val link = GEO_LINK.findAll(text).lastOrNull()
            if (link != null) return parseGeoLink(link.groupValues[1])
            val trimmed = text.replace('\u00A0', ' ').trim()
            val pair = POINT_PAIR.matchEntire(trimmed) ?: COMMA_PAIR.matchEntire(trimmed) ?: return null
            return pair.toCoordinates()
        }

        private fun parseGeoLink(link: String): Coordinates? {
            val query = QUERY.find(link)
                // The part before the query is only where to look, and often 0,0. Without coordinates in the query
                // the place itself is unknown.
                ?: return GEO_POSITION.find(link)?.toCoordinates()
            return QUERY_POSITION.find(query.groupValues[1].replace("%2C", ",", ignoreCase = true))?.toCoordinates()
        }

        private fun MatchResult.toCoordinates(): Coordinates? {
            val (latitude, longitude) = destructured
            return of(latitude.toCoordinate(), longitude.toCoordinate())
        }

        private fun String.toCoordinate() = replace(',', '.').toDouble()

        private fun Double.toPlainText() = String.format(Locale.ROOT, "%.6f", this)

        // The fraction is required: "50,061" is half of a pair, not the point 50, 61.
        // [0-9] and not \d, which on Android also matches digits that toDouble rejects.
        private val POINT_PAIR = Regex("""(-?[0-9]+\.[0-9]+)(?:\s*[,;]\s*|\s+)(-?[0-9]+\.[0-9]+)""")
        private val COMMA_PAIR = Regex("""(-?[0-9]+,[0-9]+)(?:\s*[,;]\s*|\s+)(-?[0-9]+,[0-9]+)""")

        private val GEO_LINK = Regex("""\bgeo:(\S+)""", RegexOption.IGNORE_CASE)
        private val GEO_POSITION = Regex("""^(-?[0-9]+(?:\.[0-9]+)?),(-?[0-9]+(?:\.[0-9]+)?)(?=$|[,;?])""")
        private val QUERY = Regex("""[?&]q=([^&]*)""")
        private val QUERY_POSITION = Regex("""^(-?[0-9]+(?:\.[0-9]+)?),(-?[0-9]+(?:\.[0-9]+)?)(?=$|\(|%28)""")
    }
}
