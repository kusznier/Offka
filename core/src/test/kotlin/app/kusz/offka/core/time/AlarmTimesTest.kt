package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.wordsOf
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class AlarmTimesTest {
    private val warsaw = ZoneId.of("Europe/Warsaw")

    private fun times(phrase: String): List<String> {
        val hour = meantAlarmHour(checkNotNull(readAlarm(wordsOf(phrase))).alarm.hours)
        return (hour as? Said.Clear)?.value?.alarmTimes().orEmpty().map { it.toString() }
    }

    @Test
    fun `an hour from one to eleven is of either half of the day, unless that was said`() {
        listOf(
            "pierwszej", "drugiej", "trzeciej", "czwartej", "piątej", "szóstej", "siódmej", "ósmej", "dziewiątej",
            "dziesiątej", "jedenastej",
        ).forEachIndexed { index, word ->
            val both = listOf(index + 1, index + 13).map { LocalTime.of(it, 0).toString() }
            assertEquals(both, times("o $word"), word)
            assertEquals(both.take(1), times("o $word rano"), word)
            assertEquals(both.drop(1), times("o $word po południu"), word)
        }
        mapOf(
            "o ósmej wieczorem" to "20:00", "o drugiej w nocy" to "02:00", "o jedenastej w nocy" to "23:00",
            "o dwunastej" to "12:00", "o siedemnastej" to "17:00", "o zerowej trzydzieści" to "00:30",
            "o dwunastej w nocy" to "00:00", "o północy" to "00:00", "wpół do pierwszej" to "12:30",
            "wpół do pierwszej w nocy" to "00:30", "w południe" to "12:00", "0:15" to "00:15",
        ).forEach { (phrase, time) -> assertEquals(listOf(time), times(phrase), phrase) }
    }

    @Test
    fun `an hour that is a range, about right or impossible is unclear`() = listOf(
        "około siódmej", "od szóstej do siódmej", "o szóstej o siódmej", "o czternastej rano", "o siódmej w nocy",
        "przed ósmą",
    ).forEach { assertEquals(emptyList(), times(it), it) }

    private fun next(time: String, now: String) =
        nextTime(LocalTime.parse(time), ZonedDateTime.parse("$now[Europe/Warsaw]"))?.toOffsetDateTime()?.toString()

    @Test
    fun `an alarm is the next time its hour comes`() {
        assertEquals("2026-12-28T06:30+01:00", next("06:30", "2026-12-27T08:00:00+01:00"))
        assertEquals("2026-12-27T06:30+01:00", next("06:30", "2026-12-27T06:29:59+01:00"))
        assertEquals("2026-12-28T06:30+01:00", next("06:30", "2026-12-27T06:30:00+01:00"))
        assertEquals("2026-12-28T00:00+01:00", next("00:00", "2026-12-27T00:00:01+01:00"))
        assertEquals("2027-01-01T00:05+01:00", next("00:05", "2026-12-31T23:59:00+01:00"))
    }

    @Test
    fun `an hour that the clocks skip does not come, and one that comes twice is the later`() {
        assertEquals(null, next("02:30", "2027-03-27T22:00:00+01:00"))
        assertEquals(null, next("02:30", "2027-03-28T01:00:00+01:00"))
        assertEquals("2027-03-29T02:30+02:00", next("02:30", "2027-03-28T10:00:00+02:00"))
        assertEquals("2027-03-28T06:30+02:00", next("06:30", "2027-03-27T22:00:00+01:00"))
        assertEquals("2026-10-25T02:30+01:00", next("02:30", "2026-10-24T22:00:00+02:00"))
        assertEquals("2026-10-25T02:30+01:00", next("02:30", "2026-10-25T02:45:00+02:00"))
    }
}
