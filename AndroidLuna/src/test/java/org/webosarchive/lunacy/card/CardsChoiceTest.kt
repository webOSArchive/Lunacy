package org.webosarchive.lunacy.card

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.webosarchive.lunacy.shell.SpunOutCards

/** Android's apps in webOS cards, and webOS's apps as Android's cards: never both (luna-deltas.md A31). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CardsChoiceTest {
    private val app = org.robolectric.RuntimeEnvironment.getApplication()

    @Test fun eitherTurnsTheOtherOff() {
        AndroidCards.set(app, true)
        assertTrue(AndroidCards.on); assertFalse(SpunOutCards.isOn(app))
        SpunOutCards.setOn(app, true)
        assertFalse(AndroidCards.on); assertTrue(SpunOutCards.isOn(app))
        // And stays off at the next start.
        AndroidCards.restore(app)
        assertFalse(AndroidCards.on); assertTrue(SpunOutCards.isOn(app))
        AndroidCards.set(app, true)
        assertTrue(AndroidCards.on); assertFalse(SpunOutCards.isOn(app))
    }

    @Test fun neitherTurnsTheOtherOnByGoing() {
        SpunOutCards.setOn(app, true); SpunOutCards.setOn(app, false)
        assertFalse(AndroidCards.on); assertFalse(SpunOutCards.isOn(app))
        AndroidCards.set(app, true); AndroidCards.set(app, false)
        assertFalse(AndroidCards.on); assertFalse(SpunOutCards.isOn(app))
    }
}
