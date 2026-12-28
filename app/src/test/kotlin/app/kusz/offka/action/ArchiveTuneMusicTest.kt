package app.kusz.offka.action

import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Looper
import android.service.media.MediaBrowserService
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.FailureReason
import java.lang.reflect.Proxy
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowMediaController
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Against Android's real `MediaBrowser` and a service like ArchiveTune's. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ArchiveTuneMusicTest.ShadowPlayer::class])
class ArchiveTuneMusicTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val music = ArchiveTuneMusic(application)
    private val service = ComponentName("moe.rukamori.archivetune", "moe.rukamori.archivetune.playback.MusicService")

    /** Kept here, because its binder refers to it only weakly. */
    private lateinit var archiveTune: FakeService

    @BeforeTest
    fun setUp() {
        playerState = null
        commands.clear()
        allowAccess(true)
        install()
        archiveTune = Robolectric.setupService(FakeService::class.java)
        val binder = archiveTune.onBind(Intent(MediaBrowserService.SERVICE_INTERFACE))
        shadowOf(application).setComponentNameAndServiceForBindService(service, binder)
    }

    @AfterTest
    fun tearDown() {
        accepts = true
    }

    private fun allowAccess(granted: Boolean) =
        shadowOf(application.getSystemService(NotificationManager::class.java))
            .setNotificationListenerAccessGranted(PlaybackAccessService.component(application), granted)

    private fun install(isEnabled: Boolean = true) {
        val info = PackageInfo().apply {
            packageName = service.packageName
            applicationInfo = ApplicationInfo().apply {
                packageName = service.packageName
                enabled = isEnabled
            }
        }
        shadowOf(application.packageManager).installPackage(info)
    }

    private fun set(state: Int) {
        playerState = PlaybackState.Builder().setState(state, 0, 1f).build()
    }

    /** Begins and lets the connection to ArchiveTune, which works on the main looper, be made. */
    private fun TestScope.begin(name: String = "Kuba Badach, Jazzy Christmas"): Deferred<ActionResult> {
        val result = async { music.play(name) }
        settle()
        return result
    }

    private fun TestScope.settle() = repeat(3) {
        runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private val connections get() = shadowOf(application).boundServiceConnections.size

    @Test
    fun `it works once ArchiveTune is seen playing, and no screen is opened`() = runTest {
        val result = begin()
        assertEquals(listOf("playFromSearch Kuba Badach, Jazzy Christmas"), commands)
        assertEquals(1, connections)
        set(PlaybackState.STATE_BUFFERING)
        advanceTimeBy(10_000)
        assertFalse(result.isCompleted)
        set(PlaybackState.STATE_PLAYING)
        assertEquals(ActionResult.Started, result.await())
        settle()
        assertEquals(0, connections)
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `what ArchiveTune still plays or loads is stopped before the search, and not taken for success`() = runTest {
        listOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING).forEach { state ->
            commands.clear()
            set(state)
            val result = begin()
            assertEquals(listOf("pause"), commands)
            set(PlaybackState.STATE_PAUSED)
            advanceTimeBy(1_000)
            assertEquals(listOf("pause", "playFromSearch Kuba Badach, Jazzy Christmas"), commands)
            assertEquals(ActionResult.Failed(FailureReason.NOT_STARTED), result.await())
        }
    }

    @Test
    fun `an ArchiveTune that does not stop is not taken for success either`() = runTest {
        set(PlaybackState.STATE_PLAYING)
        assertEquals(ActionResult.Failed(FailureReason.NOT_STARTED), begin().await())
        assertEquals(listOf("pause"), commands)
    }

    @Test
    fun `without music after 15 seconds it has failed, and the connection is closed`() = runTest {
        set(PlaybackState.STATE_STOPPED)
        assertEquals(ActionResult.Failed(FailureReason.NOT_STARTED), begin().await())
        assertEquals(15_000, currentTime)
        settle()
        assertEquals(0, connections)
    }

    @Test
    fun `an ArchiveTune that refuses the connection is a failure at once`() = runTest {
        accepts = false
        assertEquals(ActionResult.Failed(FailureReason.NOT_STARTED), begin().await())
        assertEquals(0, currentTime)
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `cancelling closes the connection at once`() = runTest {
        val result = begin()
        result.cancelAndJoin()
        settle()
        assertEquals(0, connections)
        assertEquals(0, currentTime)
    }

    @Test
    fun `without ArchiveTune or the access nothing is called`() = runTest {
        assertTrue(music.available)
        allowAccess(false)
        assertFalse(music.available)
        assertEquals(ActionResult.Failed(FailureReason.NO_NOTIFICATION_ACCESS), begin().await())
        allowAccess(true)
        install(isEnabled = false)
        assertFalse(music.available)
        assertEquals(ActionResult.Failed(FailureReason.APP_MISSING), begin().await())
        shadowOf(application.packageManager).removePackage(service.packageName)
        assertEquals(ActionResult.Failed(FailureReason.APP_MISSING), begin().await())
        assertEquals(0, connections)
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `the log holds the kind of result only`() = runTest {
        val result = begin()
        set(PlaybackState.STATE_PLAYING)
        result.await()
        assertEquals(listOf("Requested music: Started"), ShadowLog.getLogs().filter { it.tag == "Music" }.map { it.msg })
        assertTrue(ShadowLog.getLogs().none { "Badach" in it.msg.orEmpty() })
    }

    class FakeService : MediaBrowserService() {
        override fun onCreate() {
            super.onCreate()
            // A session of its own takes no commands in Robolectric.
            val type = Class.forName("android.media.session.ISessionController")
            val binder = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, arguments ->
                when (method.name) {
                    "playFromSearch" -> null.also { commands += "playFromSearch ${arguments[1]}" }
                    "pause" -> null.also { commands += "pause" }
                    // Robolectric keeps the tokens in a map.
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === arguments[0]
                    else -> null
                }
            }
            sessionToken = ReflectionHelpers.callConstructor(
                MediaSession.Token::class.java,
                ClassParameter.from(Int::class.java, 0),
                ClassParameter.from(type, binder),
            )
        }

        override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?) =
            if (accepts) BrowserRoot("root", null) else null

        override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) =
            error("Nothing is browsed")
    }

    /** Lets the test set the state of the controller that the adapter makes for itself. */
    @Implements(MediaController::class)
    class ShadowPlayer : ShadowMediaController() {
        @Implementation
        public override fun getPlaybackState(): PlaybackState? = playerState
    }

    private companion object {
        var accepts = true
        var playerState: PlaybackState? = null
        val commands = mutableListOf<String>()
    }
}
