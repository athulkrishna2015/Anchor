// Roborazzi screenshots of the five main screens, reused in the docs
// (android/README.md). Recorded in CI with recordRoborazziDebug, which
// commits the PNGs under app/src/test/screenshots; verifyRoborazziDebug
// compares against them. A plain testDebugUnitTest captures nothing.
//
// Demo data only: a fresh Robolectric install has default settings and no
// attempts, logs, or installed-app data, so nothing personal can leak into
// the documentation. Keep it that way — do not seed real-looking stats with
// wall-clock timestamps, they also make verify runs flaky.

package com.athulkrishna.anchor.screenshot

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.athulkrishna.anchor.AnchorApplication
import com.athulkrishna.anchor.ui.MainViewModel
import com.athulkrishna.anchor.ui.screens.AppsAndWebScreen
import com.athulkrishna.anchor.ui.screens.FocusTimerScreen
import com.athulkrishna.anchor.ui.screens.InterventionsScreen
import com.athulkrishna.anchor.ui.screens.OverviewScreen
import com.athulkrishna.anchor.ui.screens.SchedulesAndSettingsScreen
import com.athulkrishna.anchor.ui.theme.AnchorExpressiveTheme
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 360x800 dp at xxhdpi is exactly 1080x2400 px. */
private const val DEVICE_QUALIFIERS = "w360dp-h800dp-xxhdpi"

/** Pinned so rendering does not drift with Robolectric's default SDK. */
private const val SCREENSHOT_SDK = 34

// Up to 1% of pixels may differ before a verify fails; font rasterisation
// can differ by a few edge pixels between hosts, a real visual change
// moves far more than 1%.
private val screenshotOptions = RoborazziOptions(
    compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f),
)

/**
 * Registers ComponentActivity with Robolectric's package manager so
 * createAndroidComposeRule can launch it, without merging an exported test
 * activity into the debug APK via ui-test-manifest. Outer rule: it must run
 * before the compose rule launches the activity.
 */
private class RegisterComposeHostActivity : TestRule {
    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                val app = ApplicationProvider.getApplicationContext<Application>()
                shadowOf(app.packageManager).addActivityIfNotPresent(
                    ComponentName(app, ComponentActivity::class.java),
                )
                base.evaluate()
            }
        }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [SCREENSHOT_SDK], qualifiers = DEVICE_QUALIFIERS)
class ScreensScreenshotTest {

    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(composeRule)

    private fun capture(screen: @Composable (MainViewModel) -> Unit) {
        val app = ApplicationProvider.getApplicationContext<AnchorApplication>()
        val viewModel = MainViewModel(app)
        composeRule.setContent {
            // Dark, no dynamic color: the app's signature look, and the
            // same palette on every host.
            AnchorExpressiveTheme(darkTheme = true, dynamicColor = false) {
                Scaffold { padding ->
                    Box(Modifier.padding(padding)) { screen(viewModel) }
                }
            }
        }
        composeRule.onRoot().captureRoboImage(roborazziOptions = screenshotOptions)
    }

    @Test
    fun overview() = capture { OverviewScreen(viewModel = it) }

    @Test
    fun focus() = capture { FocusTimerScreen(viewModel = it) }

    @Test
    fun block() = capture { AppsAndWebScreen(viewModel = it) }

    @Test
    fun pause() = capture { InterventionsScreen(viewModel = it) }

    @Test
    fun rules() = capture { SchedulesAndSettingsScreen(viewModel = it) }
}
