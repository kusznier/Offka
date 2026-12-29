package app.kusz.offka.core.interpret

import app.kusz.offka.core.answer.Conversion
import app.kusz.offka.core.answer.MeasureUnit
import app.kusz.offka.core.answer.Sum
import app.kusz.offka.core.answer.SumOperator
import app.kusz.offka.core.time.SpokenDay
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

class QuickAnswerRulesTest {
    private fun assertCommand(expected: Command, phrase: String) = assertEquals(expected, interpret(phrase), phrase)

    @Test
    fun `time questions`() {
        listOf(
            "Która godzina?", "Która jest godzina?", "Jaka godzina?", "Jaka jest godzina?",
            "Która teraz godzina, proszę?", "Który jest czas?", "Którą mamy godzinę?", "Która godzina to?",
        ).forEach { assertCommand(Command.AskTime, it) }
        listOf("Która godzina w Londynie?", "Która godzina i data?", "Podaj godzinę.")
            .forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `help questions`() {
        listOf(
            "Co potrafisz?", "Co umiesz", "Pomóż mi", "Pomoc", "Proszę, co potrafisz?", "W czym możesz pomóc?",
            "Pomóż mi, proszę", "W czym możesz mi pomóc", "Co potrafisz zrobić", "Co potrafisz robić",
            "Co umiesz zrobić", "Co umiesz robić",
        ).forEach { assertCommand(Command.Help, it) }
        listOf("Pomóż mi zadzwonić do Karoli", "Co potrafi Karola", "Pomoc drogowa")
            .forEach { assertEquals(false, interpret(it) == Command.Help, it) }
    }

    @Test
    fun `date questions`() {
        listOf(
            "Jaki dziś dzień?", "Jaki dzisiaj dzień?", "Który dziś dzień?", "Jaki mamy dziś dzień?",
            "Jaka dziś data?", "Która data?", "Która dzisiaj data?", "Proszę, jaki dziś dzień?",
        ).forEach { assertCommand(Command.AskDate, it) }
        listOf("Jaki dziś dzień w Krakowie?", "Jaka data i godzina?")
            .forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `weekday questions`() {
        listOf(
            "Jaki dzień tygodnia będzie 3 stycznia?", "Jaki dzień tygodnia wypada 3 stycznia?",
            "Który dzień tygodnia to 3 stycznia?", "Jaki dzień tygodnia jest 3 stycznia?",
        ).forEach { assertCommand(Command.AskWeekday(SpokenDay.Date(3, 1)), it) }
        listOf("Jaki dzień tygodnia będzie jutro?", "Jaki dzień tygodnia jutro?")
            .forEach { assertCommand(Command.AskWeekday(SpokenDay.FromToday(1)), it) }
        listOf("Jaki dzień tygodnia dziś?", "Jaki dzień tygodnia?").forEach {
            assertCommand(Command.AskWeekday(SpokenDay.FromToday(0)), it)
        }
        assertCommand(Command.AskWeekday(SpokenDay.Weekday(java.time.DayOfWeek.FRIDAY)), "Jaki dzień tygodnia będzie w piątek?")
        assertEquals(NotUnderstood, interpret("Jaki dzień tygodnia będzie?"))
        assertEquals(NotUnderstood, interpret("Jaki dzień tygodnia minął?"))
    }

    @Test
    fun `battery questions`() {
        listOf(
            "Ile mam baterii?", "Ile masz baterii?", "Jaki poziom baterii?", "Jaki masz poziom baterii?",
            "Ile procent baterii?", "Ile zostało baterii?", "Ile jeszcze baterii mi zostało?",
            "Jaki stan baterii?", "Proszę, ile mam baterii?",
        ).forEach { assertCommand(Command.AskBattery, it) }
        assertEquals(NotUnderstood, interpret("Ile mam baterii w samochodzie?"))
    }

    @Test
    fun `sums in digits and words`() {
        mapOf(
            "Ile to 12 razy 7?" to Sum(BigDecimal("12"), SumOperator.TIMES, BigDecimal("7")),
            "Ile to 12 plus 7?" to Sum(BigDecimal("12"), SumOperator.PLUS, BigDecimal("7")),
            "Ile to 12 dodać 7?" to Sum(BigDecimal("12"), SumOperator.PLUS, BigDecimal("7")),
            "Ile to 12 minus 7?" to Sum(BigDecimal("12"), SumOperator.MINUS, BigDecimal("7")),
            "Ile to 12 odjąć 7?" to Sum(BigDecimal("12"), SumOperator.MINUS, BigDecimal("7")),
            "Ile to 12 podzielić przez 7?" to Sum(BigDecimal("12"), SumOperator.DIVIDED_BY, BigDecimal("7")),
            "Ile to 10 podziel przez 3?" to Sum(BigDecimal("10"), SumOperator.DIVIDED_BY, BigDecimal("3")),
            "Ile to 15 procent z 80?" to Sum(BigDecimal("15"), SumOperator.PERCENT_OF, BigDecimal("80")),
            "15 procent z 80" to Sum(BigDecimal("15"), SumOperator.PERCENT_OF, BigDecimal("80")),
            "15% z 80" to Sum(BigDecimal("15"), SumOperator.PERCENT_OF, BigDecimal("80")),
            "Ile to 2,5 razy 4?" to Sum(BigDecimal("2.5"), SumOperator.TIMES, BigDecimal("4")),
            "Ile to 2.5 dodać 0.25?" to Sum(BigDecimal("2.5"), SumOperator.PLUS, BigDecimal("0.25")),
            "Ile wynosi dwa razy trzy?" to Sum(BigDecimal("2"), SumOperator.TIMES, BigDecimal("3")),
            "Ile to dwadzieścia pięć plus siedemnaście?" to
                Sum(BigDecimal("25"), SumOperator.PLUS, BigDecimal("17")),
            "Ile to dwa przecinek pięć razy cztery?" to
                Sum(BigDecimal("2.5"), SumOperator.TIMES, BigDecimal("4")),
            "Ile to 5 i pół razy 2?" to Sum(BigDecimal("5.5"), SumOperator.TIMES, BigDecimal("2")),
            "Ile to dwa i pół razy cztery?" to Sum(BigDecimal("2.5"), SumOperator.TIMES, BigDecimal("4")),
            "Ile to półtora plus ćwierć?" to Sum(BigDecimal("1.5"), SumOperator.PLUS, BigDecimal("0.25")),
            "Ile to piętnaście procent z osiemdziesięciu?" to
                Sum(BigDecimal("15"), SumOperator.PERCENT_OF, BigDecimal("80")),
            "Ile to dwanaście razy siedem?" to Sum(BigDecimal("12"), SumOperator.TIMES, BigDecimal("7")),
            "5 podzielić przez zero" to Sum(BigDecimal("5"), SumOperator.DIVIDED_BY, BigDecimal("0")),
            "pięć podzielić przez zero" to Sum(BigDecimal("5"), SumOperator.DIVIDED_BY, BigDecimal("0")),
            "12 razy 7" to Sum(BigDecimal("12"), SumOperator.TIMES, BigDecimal("7")),
        ).forEach { (phrase, sum) -> assertEquals(Command.Calculate(sum), interpret(phrase), phrase) }
    }

    @Test
    fun `unclear sums are not understood`() {
        listOf(
            "Ile to 2 plus 3 plus 4?", "Ile to 12 razy 7 razy 2?", "Ile to 5 plus 3 dodać 2?",
            "Ile to 5 plus?", "Ile to razy 5?", "Ile to 5 przez 2?", "Ile to 5 procent 80?",
            "Ile to 5 cebul plus 3?", "Ile to 15 procent ze?", "Ile to tysiąc plus dwa?",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `no currencies or negative numbers`() {
        listOf(
            "Ile to 5 złotych?", "Ile to 5 zł?", "Ile to 5 euro?", "Ile to 5 dolarów plus 2?",
            "Ile to 5 euro w dolarach?", "Ile to 5 złotych w euro?", "Ile to 5€?", "Ile to 5£?",
            "Ile to -5 plus 3?", "Ile to 5 minus -3?", "Ile to −5 razy 2?", "Ile to minus pięć plus trzy?",
            "Ile to - 5 plus 3?", "Ile to -pięć plus trzy?", "Ile to –5 razy 2?", "Ile to — 5 plus 3?",
            "Ile to −pięć plus trzy?", "Ile to 5 minus –3?",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `unit conversions in both orders`() {
        mapOf(
            "Ile to 5 mil w kilometrach?" to Conversion(BigDecimal("5"), MeasureUnit.MILE, MeasureUnit.KILOMETER),
            "Ile kilogramów to 10 funtów?" to Conversion(BigDecimal("10"), MeasureUnit.POUND, MeasureUnit.KILOGRAM),
            "Ile to 10 funtów w kilogramach?" to Conversion(BigDecimal("10"), MeasureUnit.POUND, MeasureUnit.KILOGRAM),
            "Ile funtów to 10 kilogramów?" to Conversion(BigDecimal("10"), MeasureUnit.KILOGRAM, MeasureUnit.POUND),
            "Ile to 2 litry na mililitry?" to Conversion(BigDecimal("2"), MeasureUnit.LITER, MeasureUnit.MILLILITER),
            "Ile to 20 stopni Celsjusza w Fahrenheitach?" to
                Conversion(BigDecimal("20"), MeasureUnit.CELSIUS, MeasureUnit.FAHRENHEIT),
            "Ile to 68 stopni Fahrenheita w stopniach Celsjusza?" to
                Conversion(BigDecimal("68"), MeasureUnit.FAHRENHEIT, MeasureUnit.CELSIUS),
            "Ile to 0 stopni celsjusza w kelwinach?" to
                Conversion(BigDecimal("0"), MeasureUnit.CELSIUS, MeasureUnit.KELVIN),
            "Ile to 5 metrów w centymetrach?" to Conversion(BigDecimal("5"), MeasureUnit.METER, MeasureUnit.CENTIMETER),
            "Ile to pięć kilogramów w funtach?" to
                Conversion(BigDecimal("5"), MeasureUnit.KILOGRAM, MeasureUnit.POUND),
            "Ile to 5 kilogramów we funtach?" to
                Conversion(BigDecimal("5"), MeasureUnit.KILOGRAM, MeasureUnit.POUND),
            "Ile to półtora litra w mililitrach?" to
                Conversion(BigDecimal("1.5"), MeasureUnit.LITER, MeasureUnit.MILLILITER),
            "Ile to dwa przecinek pięć metra w centymetrach?" to
                Conversion(BigDecimal("2.5"), MeasureUnit.METER, MeasureUnit.CENTIMETER),
            "Ile to 5 kilogramów w metrach?" to Conversion(BigDecimal("5"), MeasureUnit.KILOGRAM, MeasureUnit.METER),
        ).forEach { (phrase, conversion) -> assertEquals(Command.Convert(conversion), interpret(phrase), phrase) }
    }

    @Test
    fun `unclear units are not understood`() {
        listOf(
            "Ile to 5 cebul w metrach?", "Ile to 5 metrów w cebulach?", "Ile to 5 metrów?",
            "Ile to metry w centymetrach?", "Ile kilogramów w funtach?", "Ile to 5 metrów w centymetrach ekstra?",
            "Ile to 5 stopni w Fahrenheitach?", "Ile to 5 mil w złotych?",
            "Ile to 5 metrów na sekundę w kilometrach na godzinę?", "Ile to 5 stopni Celsjusza w?",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }
}
