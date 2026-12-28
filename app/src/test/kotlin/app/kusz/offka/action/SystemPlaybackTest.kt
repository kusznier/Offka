package app.kusz.offka.action

import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import app.kusz.offka.FakeOptionsStore
import android.media.session.MediaController
import android.media.session.MediaController.PlaybackInfo
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.view.KeyEvent
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.MissingPermission
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.PlaybackReading
import java.lang.reflect.Proxy
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowMediaController
import org.robolectric.shadows.ShadowMediaSessionManager
import org.robolectric.util.ReflectionHelpers

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SystemPlaybackTest.FailingMetadataPlayer::class, SystemPlaybackTest.FailingSessionManager::class])
class SystemPlaybackTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val sessions = shadowOf(application.getSystemService(MediaSessionManager::class.java))
    private val audio = shadowOf(application.getSystemService(AudioManager::class.java))
    private val playback = SystemPlayback(application)

    /** The players' commands, as "name command". */
    private val commands = mutableListOf<String>()
    private val keys get() = audio.dispatchedMediaKeyEvents.map { it.action to it.keyCode }

    @BeforeTest
    fun setUp() {
        metadataFails = false
        sessionFailure = null
        duringMetadataRead = null
        allowAccess(true)
    }

    private fun allowAccess(granted: Boolean) =
        shadowOf(application.getSystemService(NotificationManager::class.java))
            .setNotificationListenerAccessGranted(PlaybackAccessService.component(application), granted)

    private inner class Player(
        name: String,
        state: Int?,
        actions: Long = ALL,
        remote: Boolean = false,
        contentType: Int = AudioAttributes.CONTENT_TYPE_UNKNOWN,
    ) {
        val controller = MediaController(application, MediaSession(application, name).sessionToken)

        init {
            // Robolectric's players take no commands.
            val type = Class.forName("android.media.session.ISessionController")
            val binder = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
                commands += "$name ${method.name}"
                null
            }
            ReflectionHelpers.setField(controller, "mSessionBinder", binder)
            val kind = if (remote) PlaybackInfo.PLAYBACK_TYPE_REMOTE else PlaybackInfo.PLAYBACK_TYPE_LOCAL
            shadowOf(controller).setPlaybackInfo(
                ReflectionHelpers.callConstructor(
                    PlaybackInfo::class.java,
                    ReflectionHelpers.ClassParameter.from(Int::class.java, kind),
                    ReflectionHelpers.ClassParameter.from(Int::class.java, 0),
                    ReflectionHelpers.ClassParameter.from(Int::class.java, 0),
                    ReflectionHelpers.ClassParameter.from(Int::class.java, 0),
                    ReflectionHelpers.ClassParameter.from(
                        AudioAttributes::class.java,
                        AudioAttributes.Builder().setContentType(contentType).build(),
                    ),
                    ReflectionHelpers.ClassParameter.from(String::class.java, null),
                ),
            )
            if (state != null) set(state, actions)
            sessions.addController(controller)
        }

        fun set(state: Int, actions: Long = ALL) = shadowOf(controller).setPlaybackState(
            PlaybackState.Builder().setState(state, 0, 1f).setActions(actions).build(),
        )
    }

    private fun failed(reason: FailureReason) = ActionResult.Failed(reason)

    private fun control(action: PlaybackAction) = runBlocking { playback.control(action) }

    private fun nowPlaying() = runBlocking { playback.nowPlaying() }

    private fun metadata(vararg entries: Pair<String, String>): MediaMetadata =
        MediaMetadata.Builder().apply { entries.forEach { (key, value) -> putString(key, value) } }.build()

    @Test
    fun `the player that played obeys, although it is paused now and offers less`() {
        Player("other", PAUSED)
        val player = Player("player", PLAYING)
        playback.notePlaying()
        player.set(PAUSED, PlaybackState.ACTION_PLAY)
        assertEquals(ActionResult.Started, control(PlaybackAction.PAUSE))
        assertEquals(ActionResult.Started, control(PlaybackAction.NEXT))
        assertEquals(ActionResult.Started, control(PlaybackAction.PREVIOUS))
        assertEquals(listOf("player pause", "player next", "player previous"), commands)
        assertEquals(emptyList(), keys)
    }

    @Test
    fun `a player between two tracks counts as playing, but one that is heard comes first`() {
        Player("loading", PlaybackState.STATE_BUFFERING)
        playback.notePlaying()
        control(PlaybackAction.PAUSE)
        Player("heard", PLAYING)
        playback.notePlaying()
        control(PlaybackAction.PAUSE)
        assertEquals(listOf("loading pause", "heard pause"), commands)
    }

    @Test
    fun `without a playing player there is nothing to act on`() {
        Player("paused", PAUSED)
        Player("silent", null)
        Player("computer", PLAYING, remote = true)
        playback.notePlaying()
        listOf(PlaybackAction.PAUSE, PlaybackAction.NEXT, PlaybackAction.PREVIOUS).forEach {
            assertEquals(failed(FailureReason.NOTHING_PLAYING), control(it))
        }
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `a remote player does not hide the one on this phone`() {
        Player("computer", PLAYING, remote = true)
        Player("player", PLAYING)
        playback.notePlaying()
        control(PlaybackAction.PAUSE)
        assertEquals(listOf("player pause"), commands)
    }

    @Test
    fun `a player closed meanwhile is gone, and no other takes its place`() {
        Player("player", PLAYING)
        playback.notePlaying()
        sessions.clearControllers()
        Player("other", PAUSED)
        assertEquals(failed(FailureReason.NOTHING_PLAYING), control(PlaybackAction.NEXT))
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `an earlier player is forgotten when none plays`() {
        val player = Player("player", PLAYING)
        playback.notePlaying()
        player.set(PAUSED)
        playback.notePlaying()
        assertEquals(failed(FailureReason.NOTHING_PLAYING), control(PlaybackAction.PAUSE))
    }

    @Test
    fun `a command that is not offered is not sent`() {
        Player("player", PLAYING, PlaybackState.ACTION_PLAY_PAUSE)
        playback.notePlaying()
        assertEquals(failed(FailureReason.NOT_SUPPORTED), control(PlaybackAction.NEXT))
        assertEquals(failed(FailureReason.NOT_SUPPORTED), control(PlaybackAction.PREVIOUS))
        assertEquals(emptyList(), commands)
        assertEquals(ActionResult.Started, control(PlaybackAction.PAUSE))
    }

    @Test
    fun `without access every command says so, and noting is harmless`() {
        Player("player", PLAYING)
        allowAccess(false)
        playback.notePlaying()
        PlaybackAction.entries.forEach {
            assertEquals(failed(FailureReason.NO_NOTIFICATION_ACCESS), control(it))
        }
        assertEquals(emptyList(), commands)
        assertEquals(emptyList(), keys)
    }

    @Test
    fun `resuming works once the player used last is seen playing`() = runTest {
        Player("computer", PLAYING, remote = true)
        Player("opened", PlaybackState.STATE_NONE)
        val player = Player("player", PAUSED)
        Player("older", PAUSED)
        playback.notePlaying()
        val result = async { playback.control(PlaybackAction.RESUME) }
        advanceTimeBy(2_000)
        assertEquals(listOf("player play"), commands)
        assertFalse(result.isCompleted)
        player.set(PlaybackState.STATE_BUFFERING)
        advanceTimeBy(1_000)
        assertFalse(result.isCompleted)
        player.set(PLAYING)
        assertEquals(ActionResult.Started, result.await())
        assertEquals(emptyList(), keys)
    }

    @Test
    fun `resuming what played before OFFKA listened goes on with it`() = runTest {
        Player("other", PAUSED)
        val player = Player("player", PLAYING, actions = 0)
        playback.notePlaying()
        player.set(PAUSED, actions = 0)
        val result = async { playback.control(PlaybackAction.RESUME) }
        advanceTimeBy(1_000)
        assertFalse(result.isCompleted)
        player.set(PLAYING, actions = 0)
        assertEquals(ActionResult.Started, result.await())
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `resuming asks the noted player to play, and not another paused one`() = runTest {
        Player("other", PAUSED)
        val player = Player("player", PLAYING)
        playback.notePlaying()
        player.set(PAUSED)
        playback.control(PlaybackAction.RESUME)
        assertEquals(listOf("player play"), commands)
        assertEquals(emptyList(), keys)
    }

    @Test
    fun `a stopped player that offers to play is resumed without the key`() = runTest {
        Player("stopped", PlaybackState.STATE_STOPPED)
        Player("older", PAUSED)
        playback.notePlaying()
        playback.control(PlaybackAction.RESUME)
        assertEquals(listOf("stopped play"), commands)
        assertEquals(emptyList(), keys)
    }

    @Test
    fun `a stopped player that does not offer to play is passed over`() = runTest {
        Player("stopped", PlaybackState.STATE_STOPPED, PlaybackState.ACTION_STOP)
        Player("older", PAUSED)
        playback.notePlaying()
        playback.control(PlaybackAction.RESUME)
        assertEquals(listOf("older play"), commands)
        assertEquals(emptyList(), keys)
    }

    @Test
    fun `a player that offers only to switch between playing and pause can be resumed`() = runTest {
        Player("player", PAUSED, PlaybackState.ACTION_PLAY_PAUSE)
        playback.notePlaying()
        playback.control(PlaybackAction.RESUME)
        assertEquals(listOf("player play"), commands)
    }

    @Test
    fun `resuming what already goes on sends nothing`() {
        Player("player", PLAYING)
        playback.notePlaying()
        assertEquals(ActionResult.Started, control(PlaybackAction.RESUME))
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `a paused player that cannot be resumed is not supported`() {
        Player("player", PAUSED, PlaybackState.ACTION_STOP)
        playback.notePlaying()
        assertEquals(failed(FailureReason.NOT_SUPPORTED), control(PlaybackAction.RESUME))
    }

    @Test
    fun `a closed player is woken with one press of the play key`() = runTest {
        Player("computer", PLAYING, remote = true)
        playback.notePlaying()
        val result = async { playback.control(PlaybackAction.RESUME) }
        advanceTimeBy(3_000)
        Player("player", PLAYING)
        assertEquals(ActionResult.Started, result.await())
        assertEquals(PLAY_KEY, keys)
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `a player closed while OFFKA listened is woken, not replaced by an older one`() = runTest {
        Player("player", PLAYING)
        playback.notePlaying()
        sessions.clearControllers()
        Player("older", PAUSED)
        playback.control(PlaybackAction.RESUME)
        assertEquals(PLAY_KEY, keys)
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `without a player playing after 5 seconds resuming has failed`() = runTest {
        Player("computer", PLAYING, remote = true)
        Player("player", PAUSED)
        playback.notePlaying()
        assertEquals(failed(FailureReason.NOT_RESUMED), playback.control(PlaybackAction.RESUME))
        assertEquals(5_000, currentTime)
    }

    @Test
    fun `the log holds the command and the kind of result only`() {
        Player("secret", PLAYING)
        playback.notePlaying()
        control(PlaybackAction.PAUSE)
        assertEquals(listOf("PAUSE: Started"), ShadowLog.getLogs().filter { it.tag == "Playback" }.map { it.msg })
    }

    @Test
    fun `the noted player gives its title and artist, also when OFFKA holds it paused`() {
        val player = Player("player", PLAYING)
        shadowOf(player.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_TITLE to "Dziwny jest ten świat",
                MediaMetadata.METADATA_KEY_ARTIST to "Czesław Niemen",
            ),
        )
        playback.notePlaying()
        player.set(PAUSED)
        assertEquals(
            PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen"),
            nowPlaying(),
        )
    }

    @Test
    fun `an audiobook credits its author instead of the narrator even without a genre`() {
        val player = Player("player", PLAYING)
        playback.notePlaying()
        val credits = metadata(
            MediaMetadata.METADATA_KEY_TITLE to "Rozdział 2",
            MediaMetadata.METADATA_KEY_ARTIST to "Lektor",
            MediaMetadata.METADATA_KEY_ALBUM_ARTIST to "Obsada",
            MediaMetadata.METADATA_KEY_AUTHOR to "Autor",
        )
        shadowOf(player.controller).setMetadata(credits)
        assertEquals(PlaybackReading.Playing("Rozdział 2", "Autor"), nowPlaying())
        shadowOf(player.controller).setMetadata(
            MediaMetadata.Builder(credits).putString(MediaMetadata.METADATA_KEY_GENRE, "Audiobook").build(),
        )
        assertEquals(PlaybackReading.Playing("Rozdział 2", "Autor"), nowPlaying())
    }

    @Test
    fun `spoken books can give a literary genre instead of audiobook`() {
        val player = Player("player", PLAYING, contentType = AudioAttributes.CONTENT_TYPE_SPEECH)
        playback.notePlaying()
        shadowOf(player.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_GENRE to "Fantasy",
                MediaMetadata.METADATA_KEY_ARTIST to "Lektor",
                MediaMetadata.METADATA_KEY_AUTHOR to "Autor",
            ),
        )
        assertEquals(PlaybackReading.Playing(null, "Autor"), nowPlaying())
    }

    @Test
    fun `music credits its performer when the author is also supplied`() {
        val player = Player("player", PLAYING, contentType = AudioAttributes.CONTENT_TYPE_MUSIC)
        playback.notePlaying()
        shadowOf(player.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_ARTIST to "Wykonawca",
                MediaMetadata.METADATA_KEY_AUTHOR to "Autor",
            ),
        )
        assertEquals(PlaybackReading.Playing(null, "Wykonawca"), nowPlaying())
    }

    @Test
    fun `title and artist fall back to their other keys, while empty and unknown count as missing`() {
        val player = Player("player", PLAYING)
        playback.notePlaying()
        shadowOf(player.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_TITLE to " ",
                MediaMetadata.METADATA_KEY_DISPLAY_TITLE to "Dziwny jest ten świat",
                MediaMetadata.METADATA_KEY_ARTIST to "<unknown>",
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST to "Czesław Niemen",
            ),
        )
        assertEquals(PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen"), nowPlaying())

        shadowOf(player.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_TITLE to "<unknown>",
                MediaMetadata.METADATA_KEY_DISPLAY_TITLE to "",
                MediaMetadata.METADATA_KEY_ARTIST to "",
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST to "<unknown>",
                MediaMetadata.METADATA_KEY_AUTHOR to "Czesław Niemen",
            ),
        )
        assertEquals(PlaybackReading.Playing(null, "Czesław Niemen"), nowPlaying())

        shadowOf(player.controller).setMetadata(null)
        assertEquals(PlaybackReading.Playing(null, null), nowPlaying())
    }

    @Test
    fun `a paused player or one heard on another device means nothing plays`() {
        Player("paused", PAUSED)
        Player("silent", null)
        Player("computer", PLAYING, remote = true)
        playback.notePlaying()
        assertEquals(PlaybackReading.Failed(FailureReason.NOTHING_PLAYING), nowPlaying())
    }

    @Test
    fun `a player closed during the Session gives nothing playing`() {
        Player("player", PLAYING)
        playback.notePlaying()
        sessions.clearControllers()
        Player("other", PAUSED)
        assertEquals(PlaybackReading.Failed(FailureReason.NOTHING_PLAYING), nowPlaying())
    }

    @Test
    fun `a local player started later is not read instead of the noted one`() {
        val notedPlayer = Player("noted", PLAYING)
        shadowOf(notedPlayer.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_TITLE to "Dziwny jest ten świat",
                MediaMetadata.METADATA_KEY_ARTIST to "Czesław Niemen",
            ),
        )
        playback.notePlaying()
        notedPlayer.set(PAUSED)
        val otherPlayer = Player("other", PLAYING)
        shadowOf(otherPlayer.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_TITLE to "Inny tytuł",
                MediaMetadata.METADATA_KEY_ARTIST to "Inny wykonawca",
            ),
        )
        assertEquals(
            PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen"),
            nowPlaying(),
        )
    }

    @Test
    fun `a noted player closed while another plays means nothing plays`() {
        val notedPlayer = Player("noted", PLAYING)
        shadowOf(notedPlayer.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_TITLE to "Dziwny jest ten świat",
                MediaMetadata.METADATA_KEY_ARTIST to "Czesław Niemen",
            ),
        )
        playback.notePlaying()
        sessions.clearControllers()
        val otherPlayer = Player("other", PLAYING)
        shadowOf(otherPlayer.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_TITLE to "Inny tytuł",
                MediaMetadata.METADATA_KEY_ARTIST to "Inny wykonawca",
            ),
        )
        assertEquals(PlaybackReading.Failed(FailureReason.NOTHING_PLAYING), nowPlaying())
    }

    @Test
    fun `without access to notifications nothing is read`() {
        Player("player", PLAYING)
        playback.notePlaying()
        allowAccess(false)
        assertEquals(PlaybackReading.Failed(FailureReason.NO_NOTIFICATION_ACCESS), nowPlaying())
    }

    @Test
    fun `a player closing during a null metadata read is not replaced by another player`() {
        val player = Player("player", PLAYING)
        shadowOf(player.controller).setMetadata(null)
        playback.notePlaying()
        duringMetadataRead = {
            sessions.clearControllers()
            Player("other", PLAYING)
        }
        assertEquals(PlaybackReading.Failed(FailureReason.NOTHING_PLAYING), nowPlaying())
    }

    @Test
    fun `a player closing during a throwing metadata read means nothing plays`() {
        Player("player", PLAYING)
        playback.notePlaying()
        metadataFails = true
        duringMetadataRead = { sessions.clearControllers() }
        assertEquals(PlaybackReading.Failed(FailureReason.NOTHING_PLAYING), nowPlaying())
    }

    @Test
    fun `access withdrawn during a failed metadata read is reported`() {
        Player("player", PLAYING)
        playback.notePlaying()
        metadataFails = true
        duringMetadataRead = { allowAccess(false) }
        assertEquals(PlaybackReading.Failed(FailureReason.NO_NOTIFICATION_ACCESS), nowPlaying())
    }

    @Test
    fun `a failing notification service is a technical failure`() = runBlocking {
        Player("player", PLAYING)
        val failing = object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.NOTIFICATION_SERVICE) throw RuntimeException("notification lookup failed")
                else super.getSystemService(name)
        }
        assertLookupFailure(SystemPlayback(failing), FailureReason.REFUSED)
    }

    @Test
    fun `a session service failure does not imply missing permission`() = runBlocking {
        Player("player", PLAYING)
        sessionFailure = RuntimeException("session lookup failed")
        assertLookupFailure(playback, FailureReason.REFUSED)
    }

    @Test
    fun `access denied by the session manager after the permission check is reported`() = runBlocking {
        Player("player", PLAYING)
        sessionFailure = SecurityException("access withdrawn")
        assertLookupFailure(playback, FailureReason.NO_NOTIFICATION_ACCESS)
    }

    private suspend fun assertLookupFailure(playback: SystemPlayback, reason: FailureReason) {
        playback.notePlaying()
        assertEquals(PlaybackReading.Failed(reason), playback.nowPlaying())
        PlaybackAction.entries.forEach { assertEquals(failed(reason), playback.control(it)) }
        assertEquals(emptyList(), commands)
        assertEquals(emptyList(), keys)
    }

    @Test
    fun `metadata that cannot be read gives no title or artist and logs only the kind`() {
        val player = Player("Spotify", PLAYING)
        shadowOf(player.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_TITLE to "Dziwny jest ten świat",
                MediaMetadata.METADATA_KEY_ARTIST to "Czesław Niemen",
            ),
        )
        playback.notePlaying()
        metadataFails = true
        assertEquals(PlaybackReading.Playing(null, null), nowPlaying())
        val logs = ShadowLog.getLogs().filter { it.tag == "Playback" }.map { it.msg }
        assertEquals(listOf("nowPlaying: Playing"), logs)
        assertFalse(logs.any { "Dziwny" in it || "Niemen" in it || "Spotify" in it }, logs.toString())
    }

    @Test
    fun `reading what is playing logs neither title, artist nor player name`() {
        val player = Player("Spotify", PLAYING)
        shadowOf(player.controller).setMetadata(
            metadata(
                MediaMetadata.METADATA_KEY_TITLE to "Dziwny jest ten świat",
                MediaMetadata.METADATA_KEY_ARTIST to "Czesław Niemen",
            ),
        )
        playback.notePlaying()
        assertEquals(PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen"), nowPlaying())
        val logs = ShadowLog.getLogs().filter { it.tag == "Playback" }.map { it.msg }
        assertEquals(listOf("nowPlaying: Playing"), logs)
        assertFalse(logs.any { "Dziwny" in it || "Niemen" in it || "Spotify" in it }, logs.toString())
    }

    @Test
    fun `the check reads the access`() = runBlocking {
        val options = FakeOptionsStore()
        assertEquals(CheckResult.READY, PlaybackCheck(application, options).check())
        options.options = options.options.copy(musicAndPlayback = false)
        assertEquals(CheckResult.OFF, PlaybackCheck(application, options).check())
        allowAccess(false)
        // Do Not Disturb still needs it.
        assertEquals(CheckResult.Missing(MissingPermission.NOTIFICATIONS), PlaybackCheck(application, options).check())
    }

    @Test
    fun `only the current listener can clear its connection on disconnect or destroy`() {
        val first = PlaybackAccessService()
        val second = PlaybackAccessService()
        first.onListenerConnected()
        assertEquals(first, PlaybackAccessService.connected)
        first.onListenerDisconnected()
        assertEquals(null, PlaybackAccessService.connected)
        first.onListenerConnected()
        second.onListenerConnected()
        first.onListenerDisconnected()
        first.onDestroy()
        assertEquals(second, PlaybackAccessService.connected)
        second.onDestroy()
        assertEquals(null, PlaybackAccessService.connected)
    }

    @Test
    fun `Android finds one protected listener with no notification arrival callbacks`() {
        val listeners = application.packageManager.queryIntentServices(
            Intent("android.service.notification.NotificationListenerService").setPackage(application.packageName),
            PackageManager.ResolveInfoFlags.of(0),
        )
        assertEquals(listOf(PlaybackAccessService::class.java.name), listeners.map { it.serviceInfo.name })
        val service = application.packageManager.getServiceInfo(
            PlaybackAccessService.component(application),
            PackageManager.ComponentInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
        )
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", service.permission)
        assertEquals(
            setOf("ongoing"),
            service.metaData.getString("android.service.notification.disabled_filter_types")?.split("|")?.toSet(),
        )
        assertTrue(PlaybackAccessService::class.java.declaredMethods.none { it.name.startsWith("onNotification") })
    }

    /** Lets a test fail the metadata read of a player. */
    @Implements(MediaController::class)
    class FailingMetadataPlayer : ShadowMediaController() {
        @Implementation
        public override fun getMetadata(): MediaMetadata? {
            duringMetadataRead?.invoke()
            if (metadataFails) throw RuntimeException("metadata failed")
            return super.getMetadata()
        }
    }

    /** Lets a test fail Android's lookup of the active media sessions. */
    @Implements(MediaSessionManager::class)
    class FailingSessionManager : ShadowMediaSessionManager() {
        @Implementation
        public override fun getActiveSessions(component: ComponentName): List<MediaController> {
            sessionFailure?.let { throw it }
            return super.getActiveSessions(component)
        }
    }

    private companion object {
        var metadataFails = false
        var sessionFailure: RuntimeException? = null
        var duringMetadataRead: (() -> Unit)? = null
        const val PLAYING = PlaybackState.STATE_PLAYING
        const val PAUSED = PlaybackState.STATE_PAUSED
        const val ALL = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        val PLAY_KEY = listOf(
            KeyEvent.ACTION_DOWN to KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.ACTION_UP to KeyEvent.KEYCODE_MEDIA_PLAY,
        )
    }
}
