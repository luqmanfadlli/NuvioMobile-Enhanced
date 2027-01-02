package com.nuvio.app.navigation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import com.nuvio.app.core.ui.LocalPosterClickAnchor
import com.nuvio.app.core.ui.PosterOpenMotion
import com.nuvio.app.core.ui.posterCardClickable
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PosterNavigationTest {
    @get:Rule
    val compose = createComposeRule()
    private val motion = PosterNavigationState()
    private lateinit var navigator: NuvioNavigator
    private lateinit var view: View
    private var shelfMounts = 0
    private var destinationMounts = 0

    private fun setContent() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            val stage = remember { RootTabsStage() }
            val stack = remember { NavBackStack<NavKey>(TabsRoute) }
            navigator = remember {
                NuvioNavigator(stack, onLocalNavigate = motion::navigate, onLocalPop = motion::pop)
            }
            CompositionLocalProvider(LocalPosterClickAnchor provides motion::prepare) {
                RootTabsHost(stage, motion, tabsActive = stack.last() == TabsRoute) {
                    DisposableEffect(Unit) {
                        shelfMounts++
                        onDispose { }
                    }
                    Box(
                        Modifier.size(120.dp, 180.dp).background(Color.Red)
                            .posterCardClickable(
                                onClick = { navigator.navigate(DetailRoute("movie", "test")) },
                                onLongClick = null,
                            )
                            .testTag("poster"),
                    )
                }
                NavDisplay(
                    backStack = stack,
                    onBack = { navigator.popBackStack() },
                    entryProvider = { key ->
                        posterNavigationEntry(key, NavEntry(key) {
                            if (key == TabsRoute) {
                                RootTabsEntry(stage, motion)
                            } else {
                                DisposableEffect(Unit) {
                                    destinationMounts++
                                    onDispose { }
                                }
                                Box(Modifier.fillMaxSize().background(Color.Blue))
                            }
                        }, motion)
                    },
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.runOnIdle {
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            bitmap.recycle()
        }
    }

    private fun open() {
        compose.onNodeWithTag("poster").performClick()
        compose.runOnIdle { assertNotNull(motion.opening) }
    }

    @Test
    fun `details are composed after the lift and the shelf stays mounted`() {
        setContent()
        open()
        compose.mainClock.advanceTimeBy(PosterOpenMotion.LiftMillis / 2L)
        compose.runOnIdle { assertEquals(0, destinationMounts) }
        compose.mainClock.advanceTimeBy(1500)
        compose.runOnIdle {
            assertNull(motion.opening)
            assertEquals(1, destinationMounts)
            assertEquals(1, shelfMounts)
        }
    }

    @Test
    fun `back returns details to the poster`() {
        setContent()
        open()
        compose.mainClock.advanceTimeBy(1500)
        compose.runOnIdle {
            assertTrue(navigator.popBackStack())
            assertNotNull(motion.closing)
        }
        compose.mainClock.advanceTimeBy(1000)
        compose.runOnIdle {
            assertEquals(TabsRoute, navigator.currentRoute)
            assertNull(motion.closing)
            assertEquals(1, shelfMounts)
        }
    }

    @Test
    fun `back during opening cancels the transition`() {
        setContent()
        open()
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle {
            val source = assertNotNull(motion.opening?.anchor?.source)
            assertTrue(navigator.popBackStack())
            assertNull(motion.opening)
            assertNull(motion.closing)
            assertFalse(source.isLifted)
        }
    }
}
