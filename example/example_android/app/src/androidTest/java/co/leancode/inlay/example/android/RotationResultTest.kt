package co.leancode.inlay.example.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Rotating the device while a Flutter screen or dialog is open recreates the
 * native caller (none of these hosts declare `configChanges`). The caller
 * must not get a premature `null` from the teardown, and the result picked
 * after the rotation must reach the recreated caller - exactly once.
 */
@RunWith(AndroidJUnit4::class)
class RotationResultTest {
  private var device: UiDevice? = null

  @Before
  fun startInPortrait() {
    // The home screen buttons are laid out for portrait; a previous test
    // may have left the device rotated.
    UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).apply {
      setOrientationNatural()
      waitForIdle()
    }
  }

  @After
  fun restoreOrientation() {
    device?.setOrientationNatural()
    device?.unfreezeRotation()
  }

  @Test
  fun dialogResultSurvivesRotation() {
    val device = launchExampleApp().also { device = it }

    device.clickButton("Open Confirm Dialog")
    assertNotNull(
      "The Flutter confirm dialog never appeared.",
      device.waitForAny(20_000, By.text("Confirm"), By.desc("Confirm")),
    )

    device.setOrientationLeft()

    // The dialog is restored after recreation and nothing was delivered yet.
    val confirm = device.waitForAny(20_000, By.text("Confirm"), By.desc("Confirm"))
    assertNotNull("The Flutter confirm dialog did not survive rotation.", confirm)
    assertNull(
      "Rotation delivered a premature result.",
      device.findObject(By.text("Confirm dialog returned")),
    )

    confirm!!.click()

    assertNotNull(
      "The recreated host never received the dialog's result.",
      device.waitForAny(20_000, By.text("Confirm dialog returned")),
    )
    assertNotNull(device.waitForAny(5_000, By.text("true")))
  }

  @Test
  fun pushedScreenResultReachesRecreatedCaller() {
    val device = launchExampleApp().also { device = it }

    device.clickButton("Open Flutter Counter")
    assertNotNull(
      "The Flutter counter screen never appeared.",
      device.waitForAny(30_000, By.text("Reset"), By.desc("Reset")),
    )

    // The Flutter Activity handles the rotation itself; MainActivity below
    // is recreated once it comes back to the front.
    device.setOrientationLeft()
    device.waitForIdle()
    // Returning the count pops with a result while MainActivity is still
    // stopped below - before it is recreated for the new orientation.
    val done = device.waitForAny(
      20_000,
      By.textContains("return count to caller"),
      By.descContains("return count to caller"),
    )
    assertNotNull("The counter's return button is not reachable in landscape.", done)
    done!!.click()

    // A plain callback would have shown this on the stale MainActivity.
    assertNotNull(
      "The recreated caller never received the screen's result.",
      device.waitForAny(20_000, By.text("Counter returned")),
    )
  }

  @Test
  fun composeDialogResultSurvivesRotation() {
    val device = launchExampleApp().also { device = it }

    device.clickButton("Open Compose + Flutter demo")
    device.clickButton("Open Confirm Dialog")
    assertNotNull(
      "The Flutter confirm dialog never appeared in Compose.",
      device.waitForAny(20_000, By.text("Confirm"), By.desc("Confirm")),
    )

    device.setOrientationLeft()

    val confirm = device.waitForAny(20_000, By.text("Confirm"), By.desc("Confirm"))
    assertNotNull("The Flutter confirm dialog did not survive rotation.", confirm)
    assertNull(
      "Rotation delivered a premature result.",
      device.findObject(By.textContains("Confirm dialog returned")),
    )

    confirm!!.click()

    assertNotNull(
      "The recreated Compose host never received the dialog's result.",
      device.waitForAny(
        20_000,
        By.textContains("Confirm dialog returned: true"),
        By.descContains("Confirm dialog returned: true"),
      ),
    )
  }
}
