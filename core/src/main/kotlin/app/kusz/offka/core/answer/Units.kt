package app.kusz.offka.core.answer

import app.kusz.offka.core.interpret.Word
import app.kusz.offka.core.time.Found
import app.kusz.offka.core.time.at
import java.math.BigDecimal

/** The kinds of measure OFFKA converts, never across kinds. */
enum class MeasureKind { LENGTH, MASS, VOLUME, TEMPERATURE }

enum class TemperatureScale { CELSIUS, FAHRENHEIT, KELVIN }

/** A unit of measure with its exact size in the base unit, or its temperature scale. */
enum class MeasureUnit(
    val kind: MeasureKind,
    val factor: String? = null,
    val scale: TemperatureScale? = null,
) {
    MILLIMETER(MeasureKind.LENGTH, "0.001"),
    CENTIMETER(MeasureKind.LENGTH, "0.01"),
    METER(MeasureKind.LENGTH, "1"),
    KILOMETER(MeasureKind.LENGTH, "1000"),
    INCH(MeasureKind.LENGTH, "0.0254"),
    FOOT(MeasureKind.LENGTH, "0.3048"),
    YARD(MeasureKind.LENGTH, "0.9144"),
    MILE(MeasureKind.LENGTH, "1609.344"),

    MILLIGRAM(MeasureKind.MASS, "0.001"),
    GRAM(MeasureKind.MASS, "1"),
    DEKAGRAM(MeasureKind.MASS, "10"),
    KILOGRAM(MeasureKind.MASS, "1000"),
    TONNE(MeasureKind.MASS, "1000000"),
    POUND(MeasureKind.MASS, "453.59237"),
    OUNCE(MeasureKind.MASS, "28.349523125"),

    MILLILITER(MeasureKind.VOLUME, "0.001"),
    CENTILITER(MeasureKind.VOLUME, "0.01"),
    DECILITER(MeasureKind.VOLUME, "0.1"),
    LITER(MeasureKind.VOLUME, "1"),
    GALLON(MeasureKind.VOLUME, "3.785411784"),
    QUART(MeasureKind.VOLUME, "0.946352946"),
    PINT(MeasureKind.VOLUME, "0.473176473"),

    CELSIUS(MeasureKind.TEMPERATURE, scale = TemperatureScale.CELSIUS),
    FAHRENHEIT(MeasureKind.TEMPERATURE, scale = TemperatureScale.FAHRENHEIT),
    KELVIN(MeasureKind.TEMPERATURE, scale = TemperatureScale.KELVIN),
}

/** A conversion with its amount and both units. Printing it reveals no numbers. */
data class Conversion(val amount: BigDecimal, val from: MeasureUnit, val to: MeasureUnit) {
    override fun toString() = "Conversion"
}

sealed interface ConversionOutcome {
    data class Value(val value: BigDecimal) : ConversionOutcome {
        override fun toString() = "Value"
    }

    data object Incompatible : ConversionOutcome
}

fun convert(conversion: Conversion): ConversionOutcome {
    if (conversion.from.kind != conversion.to.kind) return ConversionOutcome.Incompatible
    if (conversion.from.kind == MeasureKind.TEMPERATURE) {
        val from = conversion.from.scale ?: return ConversionOutcome.Incompatible
        val to = conversion.to.scale ?: return ConversionOutcome.Incompatible
        if (from == to) return ConversionOutcome.Value(conversion.amount)
        val celsius = when (from) {
            TemperatureScale.CELSIUS -> conversion.amount
            TemperatureScale.FAHRENHEIT -> conversion.amount.subtract(BigDecimal(32)).multiply(BigDecimal(5))
                .divide(BigDecimal(9), NUMBER_CONTEXT)
            TemperatureScale.KELVIN -> conversion.amount.subtract(BigDecimal("273.15"))
        }
        val result = when (to) {
            TemperatureScale.CELSIUS -> celsius
            TemperatureScale.FAHRENHEIT -> celsius.multiply(BigDecimal(9)).divide(BigDecimal(5), NUMBER_CONTEXT)
                .add(BigDecimal(32))
            TemperatureScale.KELVIN -> celsius.add(BigDecimal("273.15"))
        }
        return ConversionOutcome.Value(result)
    }
    val from = BigDecimal(checkNotNull(conversion.from.factor))
    val to = BigDecimal(checkNotNull(conversion.to.factor))
    val result = conversion.amount.multiply(from).divide(to, NUMBER_CONTEXT)
    return ConversionOutcome.Value(result)
}

/** The unit beginning at [index], taking the longest phrase that fits. */
internal fun unitAt(words: List<Word>, index: Int): Found<MeasureUnit>? {
    if (words.at(index) in DEGREE_HEADS) {
        val scale = SCALE_UNITS[words.at(index + 1)] ?: return null
        return Found(scale, 2)
    }
    val unit = SINGLE_UNITS[words.at(index)] ?: return null
    return Found(unit, 1)
}

/** Whether [word] can name a unit, for telling a unit phrase from a bare music name. */
internal fun isUnitWord(word: String): Boolean =
    word in SINGLE_UNITS || word in DEGREE_HEADS || word in SCALE_UNITS

private val DEGREE_HEADS = setOf(
    "stopien", "stopnia", "stopniu", "stopniem", "stopnie", "stopni", "stopniach", "stopniami", "stopniom",
)

private val SCALE_UNITS = mapOf(
    "c" to MeasureUnit.CELSIUS, "celsjusz" to MeasureUnit.CELSIUS, "celsjusza" to MeasureUnit.CELSIUS,
    "celsjuszu" to MeasureUnit.CELSIUS, "celsjuszem" to MeasureUnit.CELSIUS, "celsjusze" to MeasureUnit.CELSIUS,
    "celsjuszowi" to MeasureUnit.CELSIUS, "celsjuszach" to MeasureUnit.CELSIUS, "celsjuszami" to MeasureUnit.CELSIUS,
    "celsjuszy" to MeasureUnit.CELSIUS, "celsius" to MeasureUnit.CELSIUS, "celsiusa" to MeasureUnit.CELSIUS,
    "f" to MeasureUnit.FAHRENHEIT, "fahrenheit" to MeasureUnit.FAHRENHEIT, "fahrenheita" to MeasureUnit.FAHRENHEIT,
    "fahrenheitowi" to MeasureUnit.FAHRENHEIT, "fahrenheitem" to MeasureUnit.FAHRENHEIT,
    "farenheit" to MeasureUnit.FAHRENHEIT, "farenheita" to MeasureUnit.FAHRENHEIT,
    "fahrenheitach" to MeasureUnit.FAHRENHEIT, "fahrenheitami" to MeasureUnit.FAHRENHEIT,
    "fahrenheitow" to MeasureUnit.FAHRENHEIT, "fahrenhait" to MeasureUnit.FAHRENHEIT,
    "fahrenhaita" to MeasureUnit.FAHRENHEIT,
    "k" to MeasureUnit.KELVIN, "kelwin" to MeasureUnit.KELVIN, "kelwina" to MeasureUnit.KELVIN,
    "kelwiny" to MeasureUnit.KELVIN, "kelwinow" to MeasureUnit.KELVIN, "kelwinu" to MeasureUnit.KELVIN,
    "kelwinie" to MeasureUnit.KELVIN, "kelwinach" to MeasureUnit.KELVIN, "kelwinami" to MeasureUnit.KELVIN,
    "kelwinem" to MeasureUnit.KELVIN, "kelvin" to MeasureUnit.KELVIN, "kelvina" to MeasureUnit.KELVIN,
    "kelvinow" to MeasureUnit.KELVIN, "kelvinach" to MeasureUnit.KELVIN,
)

private val SINGLE_UNITS: Map<String, MeasureUnit> = buildMap {
    fun add(unit: MeasureUnit, vararg words: String) {
        words.forEach { put(it, unit) }
    }

    add(
        MeasureUnit.MILLIMETER, "mm", "milimetr", "milimetra", "milimetry", "milimetrow", "milimetru",
        "milimetrze", "milimetrach", "milimetrami", "milimetrem",
    )
    add(
        MeasureUnit.CENTIMETER, "cm", "centymetr", "centymetra", "centymetry", "centymetrow", "centymetru",
        "centymetrze", "centymetrach", "centymetrami", "centymetrem",
    )
    add(
        MeasureUnit.METER, "m", "metr", "metra", "metry", "metrow", "metru", "metrze", "metrach",
        "metrami", "metrem",
    )
    add(
        MeasureUnit.KILOMETER, "km", "kilometr", "kilometra", "kilometry", "kilometrow", "kilometru",
        "kilometrze", "kilometrach", "kilometrami", "kilometrem",
    )
    add(
        MeasureUnit.INCH, "cal", "cala", "cale", "cali", "calej", "calach", "calami", "calem", "calu",
        "inch", "incha", "inche", "inchy", "inchow",
    )
    add(
        MeasureUnit.FOOT, "stopa", "stopy", "stop", "stopie", "stopach", "stopami", "stopom", "stopo",
        "foot", "feet", "ft",
    )
    add(
        MeasureUnit.YARD, "jard", "jarda", "jardy", "jardow", "jardu", "jardzie", "jardach", "jardami",
        "jardem", "yard", "yards", "yd",
    )
    add(
        MeasureUnit.MILE, "mila", "mile", "mil", "mili", "milach", "milami", "milom", "milej", "miles",
    )

    add(
        MeasureUnit.MILLIGRAM, "mg", "miligram", "miligrama", "miligramy", "miligramow", "miligramu",
        "miligramie", "miligramach", "miligramami", "miligramem",
    )
    add(
        MeasureUnit.GRAM, "g", "gram", "grama", "gramy", "gramow", "gramu", "gramie", "gramach",
        "gramami", "gramem",
    )
    add(
        MeasureUnit.DEKAGRAM, "dag", "dekagram", "dekagrama", "dekagramy", "dekagramow", "dekagramu",
        "dekagramie", "dekagramach", "dekagramami", "dekagramem", "deko",
    )
    add(
        MeasureUnit.KILOGRAM, "kg", "kilogram", "kilograma", "kilogramy", "kilogramow", "kilogramu",
        "kilogramie", "kilogramach", "kilogramami", "kilogramem", "kilo",
    )
    add(MeasureUnit.TONNE, "tona", "tony", "ton", "tonie", "tonach", "tonami", "tonom", "t", "tonne")
    add(
        MeasureUnit.POUND, "funt", "funta", "funty", "funtow", "funcie", "funtach", "funtami", "funtem",
        "lb", "lbs", "pound", "pounds",
    )
    add(
        MeasureUnit.OUNCE, "uncja", "uncje", "uncji", "uncjach", "uncjami", "uncjom", "oz", "ounce",
        "ounces",
    )

    add(
        MeasureUnit.MILLILITER, "ml", "mililitr", "mililitra", "mililitry", "mililitrow", "mililitru",
        "mililitrze", "mililitrach", "mililitrami", "mililitrem",
    )
    add(
        MeasureUnit.CENTILITER, "cl", "centylitr", "centylitra", "centylitry", "centylitrow", "centylitru",
        "centylitrze", "centylitrach", "centylitrami", "centylitrem",
    )
    add(
        MeasureUnit.DECILITER, "dl", "decylitr", "decylitra", "decylitry", "decylitrow", "decylitru",
        "decylitrze", "decylitrach", "decylitrami", "decylitrem",
    )
    add(
        MeasureUnit.LITER, "l", "litr", "litra", "litry", "litrow", "litru", "litrze", "litrach",
        "litrami", "litrem",
    )
    add(
        MeasureUnit.GALLON, "galon", "galona", "galony", "galonow", "galonie", "galonach", "galonami",
        "galonem", "gal", "gallon", "gallons",
    )
    add(
        MeasureUnit.QUART, "kwarta", "kwarty", "kwart", "kwarcie", "kwartach", "kwartami", "kwartom", "qt",
        "quart", "quarts",
    )
    add(
        MeasureUnit.PINT, "pinta", "pinty", "pint", "pincie", "pintach", "pintami", "pintom", "pt",
        "pints",
    )

    add(
        MeasureUnit.CELSIUS, "c", "celsjusz", "celsjusza", "celsjuszu", "celsjuszem", "celsjusze",
        "celsjuszowi", "celsjuszach", "celsjuszami", "celsjuszy", "celsius", "celsiusa",
    )
    add(
        MeasureUnit.FAHRENHEIT, "f", "fahrenheit", "fahrenheita", "fahrenheitowi", "fahrenheitem", "farenheit",
        "farenheita", "fahrenheitach", "fahrenheitami", "fahrenheitow", "fahrenhait", "fahrenhaita",
    )
    add(
        MeasureUnit.KELVIN, "k", "kelwin", "kelwina", "kelwiny", "kelwinow", "kelwinu", "kelwinie",
        "kelwinach", "kelwinami", "kelwinem", "kelvin", "kelvina", "kelvinow", "kelvinach",
    )
}
