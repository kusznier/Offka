package app.kusz.offka

import android.Manifest
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaController.PlaybackInfo
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.BatteryManager
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts as ContactsTable
import app.kusz.offka.action.AareApps
import app.kusz.offka.action.ArchiveTuneMusic
import app.kusz.offka.action.PlaybackAccessService
import app.kusz.offka.action.SystemApps
import app.kusz.offka.action.SystemCalls
import app.kusz.offka.action.SystemClockApp
import app.kusz.offka.action.SystemPlayback
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.options.OptionsResult
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.Messages
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.port.SoundResult
import app.kusz.offka.core.port.Speech
import app.kusz.offka.core.port.SpeechResult
import app.kusz.offka.core.port.StartSound
import app.kusz.offka.core.turn.ConfirmedMessage
import app.kusz.offka.core.turn.Screen
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.core.turn.TurnMachine
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.carText
import app.kusz.offka.core.turn.displayText
import app.kusz.offka.voice.MarmaladeSpeechRecognition
import app.kusz.offka.voice.RecognizerConnector
import app.kusz.offka.voice.RecognizerListener
import app.kusz.offka.voice.RecognizerSession
import app.kusz.offka.voice.SystemAudioFocus
import java.io.File
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowActivityManager
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.util.ReflectionHelpers

/** What OFFKA's own log holds, and above all what it does not. */
@RunWith(RobolectricTestRunner::class)
class LogTest {
    private val application = RuntimeEnvironment.getApplication() as OffkaApplication
    private val spoken = mutableListOf<String>()

    init {
        // As in a release build: the words heard stay out of the log.
        application.applicationInfo.flags =
            application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
    }
    private var phrase = ""

    /** What is heard instead of [phrase] once that has been heard. */
    private var reply: String? = null
    private val answers = ArrayDeque<String>()

    private fun entries() = runBlocking { application.logFile.read() }.orEmpty()

    @Test
    fun `the start of OFFKA and what the machine notes are in the log on the phone`() {
        // Ends the Session before any sound.
        shadowOf(application.getSystemService(AudioManager::class.java))
            .setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        application.turnMachine.send(TurnEvent.Listen(Screen.MAIN))
        settle { application.turnMachine.state.value is TurnState.Ended }
        application.noteFreeMemory()
        val entries = entries()
        assertTrue(entries.any { "I Offka: Started" in it }, entries.toString())
        assertTrue(entries.any { "I Session: Session 1 started: asked to listen on the main screen" in it }, "$entries")
        assertTrue(entries.any { "I Session: Session ended: SoundInUse" in it }, entries.toString())
        assertTrue(entries.any { "MB free" in it }, entries.toString())
    }

    @Test
    fun `reading logs only kinds even with debug logging`() {
        runBlocking { application.optionsStore.save(Options(messages = true, notificationApps = setOf("private.chat"))) }
        application.applicationInfo.flags = application.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE
        try {
            phrase = "Co przyszło?"
            answers.add("tak")
            val machine = machine()
            machine.send(TurnEvent.Listen(Screen.MAIN))
            settle { machine.state.value is TurnState.Ended }
            assertEquals("Zofia, SecretApp: Tajemnica.", spoken.last())
            val log = entries()
            assertTrue(log.any { "ReadNotifications" in it })
            assertFalse(log.any { line ->
                listOf("I Heard:", "Zofia", "SecretApp", "Tajemnica", "private.chat").any { it in line }
            })
        } finally {
            application.applicationInfo.flags = application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
        }
    }

    @Test
    fun `debug logging hides the entire draft including corrections and confirmation`() {
        Robolectric.buildContentProvider(OneContact::class.java).create(ContactsContract.AUTHORITY)
        shadowOf(application).grantPermissions(Manifest.permission.READ_CONTACTS)
        runBlocking { application.optionsStore.save(Options(messages = true)) }
        application.applicationInfo.flags = application.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE
        try {
            assertTrue(application.debugLogging)
            phrase = "Wyślij WhatsApp do Karola"
            answers.addAll(listOf("pierwsza tajemnica", "nie", "druga tajemnica", "tak"))
            val machine = machine()
            machine.send(TurnEvent.Listen(Screen.MAIN))
            settle { machine.state.value is TurnState.Ended }
            assertEquals(2, spoken.count { it == "Jaka treść?" })
            assertTrue(spoken.any { "Pierwsza tajemnica" in it })
            assertTrue(spoken.any { "Druga tajemnica" in it })
            assertEquals("Otwieram WhatsApp. Sprawdź i naciśnij Wyślij.", spoken.last())
            val log = entries()
            assertTrue(log.any { "DraftOpened" in it })
            assertFalse(log.any { "I Heard:" in it || "tajemnica" in it || "Karol" in it || "600100200" in it })
        } finally {
            application.applicationInfo.flags = application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
        }
    }

    @Test
    fun `a debug build puts what was heard in the log, and a release build does not`() {
        val machine = machine()
        phrase = "Napisz wiadomość do Karo"
        application.applicationInfo.flags = application.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE
        try {
            machine.send(TurnEvent.Listen(Screen.MAIN))
            settle { machine.state.value is TurnState.Ended }
            assertTrue(entries().any { "I Heard: Napisz wiadomość do Karo" in it }, entries().toString())
            phrase = "Napisz do Karoli na WhatsApp: prywatny tekst"
            machine.send(TurnEvent.Listen(Screen.MAIN))
            settle { machine.state.value is TurnState.Ended }
            assertFalse(entries().any { "prywatny tekst" in it || "Karoli" in it })
        } finally {
            application.applicationInfo.flags =
                application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
        }
        phrase = "Czy ktoś tu jest"
        machine.send(TurnEvent.Listen(Screen.MAIN))
        settle { machine.state.value is TurnState.Ended }
        assertFalse(entries().any { "Czy ktoś tu jest" in it }, entries().toString())
    }

    @Test
    fun `the versions and the last end of the process are in the log, without its description`() {
        assertTrue(entries().any { "Marmalade missing, AARE missing" in it }, "${entries()}")
        mapOf(ExternalApps.Marmalade.PACKAGE to "1.3.1", ExternalApps.Aare.PACKAGE to "1.6.0").forEach { (id, version) ->
            shadowOf(application.packageManager).installPackage(
                PackageInfo().apply {
                    packageName = id
                    versionName = version
                    applicationInfo = ApplicationInfo().also { it.packageName = id }
                },
            )
        }
        application.noteVersions()
        val manager = application.getSystemService(ActivityManager::class.java)
        shadowOf(manager).addApplicationExitInfo(
            ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                .setReason(ApplicationExitInfo.REASON_LOW_MEMORY)
                .setTimestamp(1_798_380_000_000)
                .setDescription("secret")
                .build(),
        )
        application.noteLastExit()
        val entries = entries()
        val version = checkNotNull(application.packageManager.getPackageInfo(application.packageName, 0).versionName)
        assertTrue(entries.any { "Versions: OFFKA $version, Marmalade 1.3.1, AARE 1.6.0, Android " in it }, "$entries")
        assertTrue(entries.first().contains("Last end: LOW_MEMORY at 2026-12-27T"), entries.first())
        assertFalse(entries.any { "secret" in it })
        // Also noted by itself at the start, when nothing was known yet.
        assertTrue(entries.any { "Last end: unknown" in it }, "$entries")
    }

    @Test
    fun `an uncaught exception is noted by its class and still reaches Android`() {
        assertIs<Log.Uncaught>(Thread.getDefaultUncaughtExceptionHandler())
        val passedOn = mutableListOf<Throwable>()
        val failure = IllegalStateException("Karola Nowak")
        Log.Uncaught { _, exception -> passedOn += exception }.uncaughtException(Thread.currentThread(), failure)
        assertEquals(listOf<Throwable>(failure), passedOn)
        val written = File(application.noBackupFilesDir, "log").listFiles()!!.sorted().last().readLines().last()
        assertTrue(written.endsWith("E Offka: Ended by java.lang.IllegalStateException"), written)
    }

    /** With everything real that gets to know a name, a number, a title or a place. */
    @Test
    fun `the log after Sessions with a contact, a title and a place holds none of them`() {
        Robolectric.buildContentProvider(OneContact::class.java).create(ContactsContract.AUTHORITY)
        shadowOf(application).grantPermissions(
            Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )
        val vela = PackageInfo().apply {
            packageName = ExternalApps.Vela.PACKAGE
            applicationInfo = ApplicationInfo().also { it.packageName = ExternalApps.Vela.PACKAGE }
        }
        shadowOf(application.packageManager).installPackage(vela)
        val vault = ComponentName("com.vault", "com.vault.Main")
        shadowOf(application.packageManager).run {
            addOrUpdateActivity(
                ActivityInfo().apply {
                    packageName = vault.packageName
                    name = vault.className
                    nonLocalizedLabel = "Skarbiec"
                },
            )
            val launcher = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
            addIntentFilterForActivity(vault, launcher)
        }
        runBlocking { application.appNames.update { it + AppName("tajniak", vault.flattenToString()) } }
        val machine = machine()

        listOf(
            // Answered with "tak".
            "Zadzwoń do Karola" to "Dzwonię: Karol Nowak.",
            "Zadzwonię do Karola" to "Zadzwonić do: Karol Nowak?",
            "Zagraj Kid A" to null,
            "Nawiguj do Krakowa" to "Otwieram w Veli trasę do Krakowa.",
            "Dodaj dentysta jutro o ósmej" to null,
            "Otwórz sekretnik" to null,
            "Otwórz tajniaka" to "Otwieram: Skarbiec.",
            "Otwórz odiobuk szelf" to null,
        ).forEach { (said, answer) ->
            phrase = said
            reply = if (said.startsWith("Zadzwoń ")) "tak" else null
            val before = spoken.size
            machine.send(TurnEvent.Listen(Screen.MAIN))
            settle { machine.state.value !is TurnState.InSession || spoken.size >= before + 2 }
            machine.send(TurnEvent.Cancel)
            settle { machine.state.value !is TurnState.InSession }
            if (answer != null) assertTrue(answer in spoken, "$answer in $spoken")
        }

        val entries = entries()
        listOf("Call: Started", "Contacts: Read", "Names saved, now 1", "App launch: Opened", "Vela launch: Started", "Requested music:", "Recognized").forEach {
            assertTrue(entries.any { entry -> it in entry }, "$it in $entries")
        }
        val secrets = listOf("karol", "nowak", "600", "kid", "krak", "dentyst", "sekretnik", "tajnia", "skarbiec", "vault", "odiobuk", "szelf", "zadzwo", "zagraj")
        entries.forEach { entry ->
            // The time holds digits too.
            val text = entry.substringAfter(' ').substringAfter(' ').lowercase()
            secrets.forEach { assertFalse(it in text, "$it in $text") }
        }
    }

    @Test
    fun `the log after calling back holds no name, number or phrase`() {
        Robolectric.buildContentProvider(OneContact::class.java).create(ContactsContract.AUTHORITY)
        Robolectric.buildContentProvider(OneCall::class.java).create(CallLog.AUTHORITY)
        shadowOf(application).grantPermissions(
            Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALL_LOG,
        )
        runBlocking {
            val stored = application.optionsStore.read()
            val options = (stored as? OptionsResult.Read)?.options ?: Options()
            application.optionsStore.save(options.copy(callback = true))
        }
        val machine = machine()
        phrase = "Oddzwoń"
        machine.send(TurnEvent.Listen(Screen.MAIN))
        settle { spoken.any { "Oddzwonić?" in it } }
        machine.send(TurnEvent.Cancel)
        settle { machine.state.value !is TurnState.InSession }
        assertTrue(spoken.any { "Karol Nowak" in it && "Oddzwonić?" in it }, spoken.toString())

        val entries = entries()
        assertTrue(entries.any { "Calls: Read, 1 entries" in it }, entries.toString())
        listOf("karol", "nowak", "600", "oddzwo", "nieodebrane").forEach { secret ->
            entries.forEach { entry ->
                val text = entry.substringAfter(' ').substringAfter(' ').lowercase()
                assertFalse(secret in text, "$secret in $text")
            }
        }
    }

    @Test
    fun `the log after quick answers and phone controls holds only kinds and no numbers`() {
        shadowOf(application.getSystemService(BatteryManager::class.java)).apply {
            setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 78)
            setIsCharging(false)
        }
        shadowOf(application.getSystemService(AudioManager::class.java)).apply {
            setStreamMinVolume(0)
            setStreamMaxVolume(25)
            setStreamVolume(5)
        }
        val cameraManager = application.getSystemService(CameraManager::class.java)
        val camera = ShadowCameraCharacteristics.newCameraCharacteristics()
        shadowOf(camera).apply {
            set(CameraCharacteristics.FLASH_INFO_AVAILABLE, true)
            set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK)
        }
        shadowOf(cameraManager).addCamera("back", camera)
        val notificationManager = application.getSystemService(NotificationManager::class.java)
        shadowOf(notificationManager).setNotificationListenerAccessGranted(
            PlaybackAccessService.component(application),
            true,
        )
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        val machine = machine()
        fun say(text: String, expected: String) {
            phrase = text
            val before = spoken.size
            machine.send(TurnEvent.Listen(Screen.MAIN))
            settle { spoken.size > before }
            assertEquals(expected, spoken.last(), text)
            settle { machine.state.value !is TurnState.InSession }
        }

        say("Ile mam baterii?", "78 procent.")
        say("Ile to 15 procent z 80?", "12.")
        say("Ile to 10 podzielić przez 3?", "Około 3,33.")
        say("Ile kilogramów to 10 funtów?", "Około 4,54.")
        say("Głośność na 50 procent", "Muzyka na 52 procent.")
        say("Włącz latarkę", "Latarka włączona.")
        say("Włącz nie przeszkadzać", "Nie przeszkadzać włączone.")

        val messages = entries().map { it.substringAfter(' ').substringAfter(' ') }
        listOf(
            "Command: AskBattery", "Command: Calculate", "Command: Convert", "Command: ChangeVolume",
            "Command: SetFlashlight", "Command: SetDoNotDisturb",
            "Answer: Battery", "Answer: Calculated", "Answer: VolumeAt", "Answer: Flashlight",
            "Answer: DoNotDisturb",
            "Battery: Battery read, not charging", "Volume: Volume changed", "Flashlight: Flashlight on",
            "DoNotDisturb: Do Not Disturb on: enabled",
        ).forEach { expected -> assertTrue(messages.any { expected in it }, "$expected in $messages") }
        val relevant = messages.filter { message ->
            listOf(
                "Session: Command:", "Session: Answer:", "Battery:", "Volume:", "Flashlight:", "DoNotDisturb:",
            ).any { it in message }
        }
        assertFalse(relevant.any { it.any(Char::isDigit) }, "$relevant")
        val said = listOf(
            "baterii", "procent", "podzielić", "kilogramów", "funtów", "głośność", "latarkę", "przeszkadzać",
        )
        said.forEach { word -> assertFalse(messages.any { word in it.lowercase() }, "$word in $messages") }
    }

    @Test
    fun `the log after asking what is playing holds no title, artist or player name`() {
        val notificationManager = application.getSystemService(NotificationManager::class.java)
        shadowOf(notificationManager).setNotificationListenerAccessGranted(
            PlaybackAccessService.component(application),
            true,
        )
        val controller = MediaController(application, MediaSession(application, "Spotify").sessionToken)
        shadowOf(controller).apply {
            setPlaybackInfo(
                ReflectionHelpers.callConstructor(
                    PlaybackInfo::class.java,
                    ReflectionHelpers.ClassParameter.from(Int::class.java, PlaybackInfo.PLAYBACK_TYPE_LOCAL),
                    ReflectionHelpers.ClassParameter.from(Int::class.java, 0),
                    ReflectionHelpers.ClassParameter.from(Int::class.java, 0),
                    ReflectionHelpers.ClassParameter.from(Int::class.java, 0),
                    ReflectionHelpers.ClassParameter.from(AudioAttributes::class.java, null),
                    ReflectionHelpers.ClassParameter.from(String::class.java, null),
                ),
            )
            setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "Dziwny jest ten świat")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Czesław Niemen")
                    .build(),
            )
        }
        shadowOf(application.getSystemService(MediaSessionManager::class.java)).addController(controller)
        val machine = machine()

        listOf(
            "Co gra?" to "Dziwny jest ten świat, Czesław Niemen.",
            "Kto to śpiewa?" to "Czesław Niemen.",
        ).forEach { (question, expected) ->
            phrase = question
            machine.send(TurnEvent.Listen(Screen.MAIN))
            settle { spoken.lastOrNull() == expected }
            settle { machine.state.value !is TurnState.InSession }
            val ended = assertIs<TurnState.Ended>(machine.state.value)
            assertEquals("Muzyka gra dalej.", ended.displayText)
            val shown = ended.toString() + ended.displayText + ended.carText
            listOf("Dziwny", "Czesław", "Niemen").forEach { secret -> assertFalse(secret in shown, shown) }
        }

        val entries = entries()
        listOf(
            "Session: Command: AskPlaying",
            "Session: Answer: Playing",
            "Session: Session ended: Playing",
            "Playback: nowPlaying: Playing",
        ).forEach { expected -> assertTrue(entries.any { expected in it }, "$expected in $entries") }
        val secrets = listOf("dziwny", "swiat", "świat", "czeslaw", "czesław", "niemen", "spotify", "co gra", "śpiewa", "spiewa")
        entries.forEach { entry ->
            val text = entry.substringAfter(' ').substringAfter(' ').lowercase()
            secrets.forEach { secret -> assertFalse(secret in text, "$secret in $text") }
        }
    }

    /** A new call cannot bypass OFFKA's own log. */
    @Test
    fun `everything is logged in one place`() {
        val app = sources("src/main/kotlin")
        assertTrue(app.size > 40)
        assertEquals(listOf("Log.kt"), app.filter { "android.util.Log" in it.readText() }.map { it.name })
        assertFalse(sources("../core/src/main/kotlin").any { "println(" in it.readText() })
    }

    /** What the log may hold is written out here, so that anything new is looked at before it gets in. */
    @Test
    fun `only known kinds, durations and counts are put into the log`() {
        val files = sources("src/main/kotlin") + sources("../core/src/main/kotlin")
        val found = files.filter { it.name != "Log.kt" }
            .flatMap { file -> loggedValues(file.readText()).map { file.name to it } }
        assertTrue(found.any { (name, _) -> name == "CarFirstMicrophone.kt" }, "core is covered")
        val unknown = found.filterNot { (name, value) -> value in ALLOWED || "$name: $value" in ALLOWED }
        assertEquals(
            listOf("OffkaApplication.kt"),
            files.filter { it.name != "Log.kt" && "Log.later" in it.readText() }.map { it.name },
        )
        assertEquals(emptyList(), unknown, "Only kinds, durations and counts may be logged")
    }

    @Test
    fun `the search for logged values misses none`() {
        fun values(source: String) = loggedValues(source)
        assertEquals(listOf("e.message"), values("Log.w(TAG, \"No: ${'$'}{e.message}\")"))
        assertEquals(listOf("problem"), values("Log.w(\n    TAG,\n    \"No (1): \" +\n        \"${'$'}problem\",\n)"))
        assertEquals(listOf("oops.toString()"), values("Log.i(TAG, oops.toString())"))
        assertEquals(listOf("event"), values("eventLog.note(event)"))
        assertEquals(listOf("event"), values("eventLog.note(\"a ${'$'}event b\")"))
        assertEquals(listOf("name"), values("Log.later(\"T\") {\n val y = x\n \"${'$'}name\" }"))
        assertEquals(listOf("if (a) \"b ${'$'}c\" else d"), values("Log.i(TAG, \"${'$'}{if (a) \"b ${'$'}c\" else d}\")"))
        assertEquals(emptyList(), values("Log.i(TAG, \"Only (text) \\\"here\\\"\")"))
    }

    /**
     * What the calls that log in [source] put into their texts, apart from literal words: each value within a string,
     * and any code outside of strings. Of [Log.later] only the former, which is why its uses are listed too.
     */
    private fun loggedValues(source: String): List<String> = CALL.findAll(source).flatMap { call ->
        val text = StringBuilder()
        val values = mutableListOf<String>()
        var at = readCode(source, call.range.last + 1, ')', text, values)
        val isLater = call.value.startsWith("Log.later")
        if (isLater) {
            at = source.indexOf('{', at) + 1
            readCode(source, at, '}', StringBuilder(), values)
        }
        // The tag comes first, and is a constant.
        val code = if (call.value.startsWith("Log")) text.toString().substringAfter(',', "") else text.toString()
        val outside = code.replace(Regex("[\\s+,]+"), " ").trim()
        if (outside.isEmpty() || isLater) values else values + outside
    }.toList()

    /** Reads from [start] to the [end] that closes it, and returns the position after that. */
    private fun readCode(source: String, start: Int, end: Char, code: StringBuilder, values: MutableList<String>): Int {
        var at = start
        var depth = 0
        while (true) {
            val char = source[at]
            when {
                char == '"' -> at = readString(source, at + 1, values)
                depth == 0 && char == end -> return at + 1
                else -> {
                    if (char in "({[") depth++
                    if (char in ")}]") depth--
                    code.append(char)
                    at++
                }
            }
        }
    }

    private fun readString(source: String, start: Int, values: MutableList<String>): Int {
        var at = start
        while (source[at] != '"') {
            when {
                source[at] == '\\' -> at += 2
                source.startsWith("${'$'}{", at) -> {
                    val next = readCode(source, at + 2, '}', StringBuilder(), mutableListOf())
                    values += source.substring(at + 2, next - 1).replace(Regex("\\s+"), " ")
                    at = next
                }
                source[at] == '$' && source[at + 1].isLetter() -> {
                    val name = source.substring(at + 1).takeWhile { it.isLetterOrDigit() }
                    values += name
                    at += 1 + name.length
                }
                else -> at++
            }
        }
        return at + 1
    }

    private fun sources(directory: String) = File(directory).walk().filter { it.extension == "kt" }.toList()

    private fun settle(done: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!done()) {
            assertTrue(System.nanoTime() < deadline, "took too long, said $spoken")
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            Thread.sleep(2)
        }
    }

    private fun machine() = TurnMachine(
        scope = MainScope(),
        audioFocus = SystemAudioFocus(application),
        startSound = NoSound,
        recognition = MarmaladeSpeechRecognition(Marmalade()),
        microphone = Microphone,
        carMicrophone = Microphone,
        headset = application.headset,
        speech = object : Speech {
            override suspend fun speak(text: String): SpeechResult {
                spoken += text
                return SpeechResult.Spoken
            }
        },
        homeStore = application.homeStore,
        navigation = application.phoneNavigation,
        carNavigation = application.carNavigation,
        playback = SystemPlayback(application),
        music = ArchiveTuneMusic(application),
        contacts = application.contacts,
        contactNames = application.contactNames,
        calls = SystemCalls(application),
        callLog = application.callLog,
        optionsStore = application.optionsStore,
        lockState = application.lockState,
        apps = SystemApps(application),
        appNames = application.appNames,
        appOpener = SystemApps(application),
        carAppOpener = AareApps(application),
        calendars = application.calendars,
        calendarChoice = application.calendarChoice,
        clockApp = SystemClockApp(application),
        battery = application.battery,
        volume = application.volume,
        flashlight = application.flashlight,
        doNotDisturb = application.doNotDisturb,
        messages = object : Messages {
            override suspend fun notifications(apps: Set<String>): app.kusz.offka.core.port.Notifications {
                val target = app.kusz.offka.core.port.Conversation("one", "Zofia", "SecretApp", false, 1)
                val incoming = app.kusz.offka.core.port.Incoming(target, "private.chat", null, "Tajemnica.")
                return app.kusz.offka.core.port.Notifications(listOf(incoming))
            }
            override val allowed = false
            override val simChosen = false

            override fun draftProblem(inCar: Boolean) = null
            override suspend fun send(message: ConfirmedMessage) =
                if (message.draft) SendResult.DraftOpened else SendResult.NotAllowed
        },
        now = ZonedDateTime::now,
        eventLog = { Log.i("Session", it) },
        phraseLog = { if (application.debugLogging) Log.i("Heard", it) },
    )

    private object NoSound : StartSound {
        override suspend fun play(inHeadset: Boolean) = SoundResult.Played
        override suspend fun keepCarOpen(onOpen: () -> Unit) = onOpen()
        override suspend fun playInCar() = SoundResult.Played
    }

    private object Microphone : AudioSource {
        override suspend fun record(sink: AudioSink): RecordingResult {
            // More than once, because what comes before the end of the start sound is left out.
            while (sink.write(ByteArray(640) { 1 }, 640)) delay(20.milliseconds)
            return RecordingResult.SinkClosed
        }
    }

    /** Hears [phrase] at once. */
    private inner class Marmalade : RecognizerConnector, RecognizerSession {
        override fun isInstalled() = true
        override fun open(endOfSpeech: Duration) = this
        override fun start(listener: RecognizerListener): Boolean {
            listener.onReady()
            listener.onEndOfSpeech()
            val heard = phrase
            phrase = answers.removeFirstOrNull() ?: reply ?: phrase
            listener.onResult(RecognitionResult.Recognized(heard))
            return true
        }

        override suspend fun write(buffer: ByteArray, length: Int) = true
        override fun finishAudio() = Unit
        override fun close() = Unit
    }

    class OneContact : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val row = mapOf(
                ContactsTable._ID to 1L,
                ContactsTable.LOOKUP_KEY to "a",
                ContactsTable.DISPLAY_NAME_PRIMARY to "Karol Nowak",
                Phone.CONTACT_ID to 1L,
                Phone.NUMBER to "600 100 200",
                Phone.TYPE to Phone.TYPE_MOBILE,
                Phone.IS_PRIMARY to 1,
                Phone.IS_SUPER_PRIMARY to 1,
            )
            val columns = checkNotNull(projection)
            return MatrixCursor(columns).apply { addRow(columns.map { row[it] }) }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    class OneCall : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val row = mapOf(
                CallLog.Calls.NUMBER to "600 100 200",
                CallLog.Calls.TYPE to CallLog.Calls.MISSED_TYPE,
                CallLog.Calls.DATE to System.currentTimeMillis() - 60_000,
                CallLog.Calls.DURATION to 0L,
                CallLog.Calls.NUMBER_PRESENTATION to CallLog.Calls.PRESENTATION_ALLOWED,
            )
            val columns = checkNotNull(projection)
            return MatrixCursor(columns).apply { addRow(columns.map { row[it] }) }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private companion object {
        val CALL = Regex("""\b(Log\.(i|w|later)|eventLog\.note)\(""")

        /** Anywhere, or only in the named file. A name alone tells nothing about its value, so it needs the file. */
        val ALLOWED = setOf(
            "e.javaClass.simpleName",
            "started.elapsedNow().inWholeMilliseconds",
            "AareApps.kt: result",
            "AareNavigation.kt: result",
            "AppSettings.kt: name",
            "ArchiveTuneMusic.kt: result",
            "CarFirstMicrophone.kt: duration",
            "CarFirstMicrophone.kt: result?.kind ?: \"cancelled\"",
            "CarFirstMicrophone.kt: sound()",
            "CarFirstMicrophone.kt: what",
            "SoundFirstMicrophone.kt: duration",
            "SoundFirstMicrophone.kt: ending",
            "SoundFirstMicrophone.kt: firstSound.text",
            "SoundFirstMicrophone.kt: millis()",
            "DataStoreCalendarChoice.kt: what",
            "DataStoreOptions.kt: what",
            "DataStoreDoNotDisturbOwnership.kt: what",
            "DataStoreHomeStore.kt: what",
            "MarmaladeCheck.kt: error",
            "MarmaladeConnector.kt: e.errno",
            "MarmaladeConnector.kt: error",
            "MarmaladeSpeechRecognition.kt: end ?: \"the user or another app\"",
            "MarmaladeSpeechRecognition.kt: firstSound.text()",
            "MarmaladeSpeechRecognition.kt: length",
            "MarmaladeSpeechRecognition.kt: loudness",
            "MarmaladeSpeechRecognition.kt: readyAt?.minus(started).text()",
            "MarmaladeSpeechRecognition.kt: result",
            "MarmaladeSpeechRecognition.kt: signalEnded.text()",
            "MarmaladeSpeechRecognition.kt: waited.inWholeMilliseconds",
            "OffkaApplication.kt: Build.VERSION.INCREMENTAL",
            "OffkaApplication.kt: Build.VERSION.RELEASE",
            "OffkaApplication.kt: Instant.ofEpochMilli(last.timestamp).atZone(ZoneId.systemDefault())",
            "OffkaApplication.kt: app",
            "OffkaApplication.kt: duration",
            // What the machine notes, which is looked at in the core.
            "OffkaApplication.kt: it",
            "OffkaApplication.kt: exitReason(last.reason)",
            "OffkaApplication.kt: it / 1024",
            "OffkaApplication.kt: low",
            "OffkaApplication.kt: memory.availMem.megabytes",
            "OffkaApplication.kt: memory.totalMem.megabytes",
            "OffkaApplication.kt: swap ?: \"unknown\"",
            "OffkaApplication.kt: versionOf(id) ?: \"missing\"",
            "OffkaApplication.kt: versions.joinToString()",
            "ReadinessActivity.kt: it",
            "ReadinessActivity.kt: item",
            "ReadinessActivity.kt: result",
            "SpeechEngine.kt: errorCode",
            "SpeechEngine.kt: support",
            "SpeechRecorder.kt: count",
            "StoredNames.kt: it.texts.size",
            "StoredNames.kt: unreadable",
            "StoredNames.kt: what",
            "SystemApps.kt: apps?.size ?: \"unreadable\"",
            "SystemApps.kt: result",
            "SystemAudioFocus.kt: focusChange",
            "SystemAudioFocus.kt: result",
            "SystemAudioFocus.kt: use",
            "SystemCalendars.kt: count.orEmpty()",
            "SystemCalendars.kt: failure.javaClass.simpleName",
            "SystemCalendars.kt: result",
            "SystemCalendars.kt: what",
            "SystemCallLog.kt: entries",
            "SystemCallLog.kt: result",
            "SystemCalls.kt: if (inTime) else",
            "SystemCalls.kt: result",
            "SystemClockApp.kt: problem ?: \"the clock was called\"",
            "SystemClockApp.kt: setting.kind",
            "SystemContacts.kt: count.orEmpty()",
            "SystemContacts.kt: if (it == null) \"unreadable\" else \"read\"",
            "SystemContacts.kt: result",
            "SystemCurrentLocation.kt: result.javaClass.simpleName",
            "SystemHeadset.kt: connectedAfter.text()",
            "SystemHeadset.kt: end",
            "SystemHeadset.kt: missing()",
            "SystemHeadset.kt: result",
            "SystemHeadset.kt: soundAfter.text()",
            "SystemMessages.kt: parts",
            "SystemMessages.kt: result",
            "SystemMessages.kt: resultCode",
            "SystemPlayback.kt: action",
            "SystemPlayback.kt: result",
            "SystemSpeech.kt: result",
            "ToneStartSound.kt: repeated",
            "ToneStartSound.kt: result",
            "TurnMachine.kt: after.answer?.kind",
            "TurnMachine.kt: after.id.value",
            "TurnMachine.kt: began.elapsedNow().inWholeMilliseconds",
            "TurnMachine.kt: commandLog",
            "TurnMachine.kt: duration",
            "TurnMachine.kt: end",
            "TurnMachine.kt: parts",
            "TurnMachine.kt: event.kind",
            "TurnMachine.kt: result.kind",
            "VelaNavigation.kt: result",
        )
    }
}
