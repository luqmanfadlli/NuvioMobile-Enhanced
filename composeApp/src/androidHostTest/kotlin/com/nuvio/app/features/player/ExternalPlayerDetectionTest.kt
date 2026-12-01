package com.nuvio.app.features.player

import android.app.Application
import android.content.pm.PackageInfo
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ExternalPlayerDetectionTest {
    @Before
    fun initializePlatform() {
        ExternalPlayerPlatform.initialize(RuntimeEnvironment.getApplication())
    }

    @Test
    fun installedNextPlayerAppearsAlongsideAndroidSystem() {
        val packageManager = RuntimeEnvironment.getApplication().packageManager
        Shadows.shadowOf(packageManager).addPackage(
            PackageInfo().apply { packageName = "dev.anilbeesetti.nextplayer" },
        )

        val players = ExternalPlayerPlatform.availablePlayers()

        assertTrue(players.any { it.id == "nextplayer" && it.name == "NextPlayer" })
        assertTrue(players.any { it.id == "android_system" })
    }

    @Test
    fun noInstalledPlayersLeavesOnlyAndroidSystemFallback() {
        val players = ExternalPlayerPlatform.availablePlayers()

        assertEquals(listOf("android_system"), players.map { it.id })
    }
}
