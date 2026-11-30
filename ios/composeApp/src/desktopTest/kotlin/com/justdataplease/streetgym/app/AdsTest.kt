package com.justdataplease.streetgym.app

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.justdataplease.streetgym.app.data.AdBreakClock
import com.justdataplease.streetgym.app.data.AdBreakPolicy
import com.justdataplease.streetgym.app.data.AdBreaks
import com.justdataplease.streetgym.app.data.AdConsent
import com.justdataplease.streetgym.app.data.AdPrivacy
import com.justdataplease.streetgym.app.data.AdRows
import com.justdataplease.streetgym.app.data.AppModel
import com.justdataplease.streetgym.app.data.AppSettings
import com.justdataplease.streetgym.app.data.MemoryStore
import com.justdataplease.streetgym.app.data.Plans
import com.justdataplease.streetgym.app.data.Products
import com.justdataplease.streetgym.app.data.Program
import com.justdataplease.streetgym.app.data.StoredProgress
import com.justdataplease.streetgym.app.data.WorkoutView
import com.justdataplease.streetgym.app.data.loadProgram
import com.justdataplease.streetgym.app.ui.AD_PRIVACY_NONE
import com.justdataplease.streetgym.app.ui.Screen
import com.justdataplease.streetgym.billing.Tier
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Ads on Free (Android: WorkoutAdBreak, AdBreakClock, AdBreakPolicy, NativeAdOwner, ManagedNativePlacement and the
 * title bar's Remove ads) on a stepped clock: consent first, none on Plus or Pro, the ten-minute rule at the next change
 * of screen, never in the first ten seconds, inside a class, during a rest, a running Timer or over an offer; the cards where Android
 * puts them, Remove ads, Ad privacy, and a purchase taking every ad away at once.
 */
@OptIn(ExperimentalTestApi::class)
class AdsTest {
    private val minute = 60_000L

    /** The rules alone, over [ads], with the athlete's tier and phone given by the lambdas. */
    private class Rig(
        val ads: FakeAds = FakeAds(),
        var adFree: Boolean = false,
        var busy: Boolean = false,
        var resting: Boolean = false,
        val store: MemoryStore = MemoryStore(),
    ) {
        var clock = 0L
        var inClass = false
        val consent = AdConsent(ads) { adFree }
        val breaks = AdBreaks(ads, consent, store, { clock }, { adFree }, { busy }, { resting }, { inClass })

        /** Moves the clock on by [millis], ticking every second as the app does. */
        fun run(millis: Long) {
            val end = clock + millis
            while (clock < end) {
                clock = minOf(end, clock + 1_000L)
                breaks.tick()
            }
        }
    }

    // ---- Android's own checks of the clock and the policy

    @Test
    fun theGapIsTenMinutesOfUseAndAFreshInstallWaitsItAll() {
        assertEquals(10 * 60_000L, AdBreakClock.GAP_MS)
        val clock = AdBreakClock()
        clock.resume(0)
        assertFalse(clock.due(599_999))
        assertTrue(clock.due(600_000))
        clock.shown(600_000)
        assertFalse(clock.due(1_199_999))
        assertTrue(clock.due(1_200_000))
        assertTrue(AdBreakPolicy.mayShow(adFree = false, due = true, resumed = true, timing = false, covered = false, consent = true))
        assertFalse(AdBreakPolicy.mayShow(adFree = true, due = true, resumed = true, timing = false, covered = false, consent = true))
        assertFalse(AdBreakPolicy.mayShow(adFree = false, due = true, resumed = true, timing = true, covered = false, consent = true))
        assertFalse(AdBreakPolicy.mayShow(adFree = false, due = true, resumed = true, timing = false, covered = true, consent = true))
        assertFalse(AdBreakPolicy.mayShow(adFree = false, due = true, resumed = true, timing = false, covered = false, consent = false))
        assertFalse(AdBreakPolicy.mayShow(adFree = false, due = true, resumed = false, timing = false, covered = false, consent = true))
        assertFalse(AdBreakPolicy.mayLoad(false, consent = true, elapsed = AdBreakClock.GAP_MS - 60_001))
        assertTrue(AdBreakPolicy.mayLoad(false, consent = true, elapsed = AdBreakClock.GAP_MS - 60_000))
        assertFalse(AdBreakPolicy.mayLoad(false, consent = false, elapsed = AdBreakClock.GAP_MS))
        assertFalse(AdBreakPolicy.mayLoad(true, consent = true, elapsed = AdBreakClock.GAP_MS))
    }

    @Test
    fun neverInsideAClass() {
        assertFalse(AdBreakPolicy.inClass(startedAt = null, now = 5_000))
        assertTrue(AdBreakPolicy.inClass(startedAt = 5_000, now = 5_000))
        assertTrue(AdBreakPolicy.inClass(startedAt = 5_000, now = 5_000 + AdBreakPolicy.CLASS_HOLD_MS - 1))
        // A clock set back still counts as the class.
        assertTrue(AdBreakPolicy.inClass(startedAt = 5_000, now = 1_000))
        // A class left open for three hours no longer holds the ad back.
        assertFalse(AdBreakPolicy.inClass(startedAt = 5_000, now = 5_000 + AdBreakPolicy.CLASS_HOLD_MS))
    }

    @Test
    fun theListCardSitsAfterTheThirdRowAndSkillsAfterTheFourthLadder() {
        assertEquals(listOf(0, 1, 2, null, 3, 4), (0..5).map { AdRows.baseIndex(it, 100, AdRows.LEVEL_AFTER) })
        assertEquals(99, AdRows.baseIndex(100, 100, AdRows.LEVEL_AFTER))
        assertEquals(listOf(0, 1, null), (0..2).map { AdRows.baseIndex(it, 2, AdRows.LEVEL_AFTER) })
        assertEquals(3, AdRows.position(100, AdRows.LEVEL_AFTER))
        assertEquals(4, AdRows.position(9, AdRows.SKILLS_AFTER))
        assertEquals(2, AdRows.position(2, AdRows.SKILLS_AFTER))
    }

    // ---- Consent

    @Test
    fun consentComesFirstThenTrackingThenTheSdkAndNothingLoadsBefore() {
        val rig = Rig()
        rig.breaks.resume()
        // Ten minutes without consent: nothing loaded, nothing shown.
        rig.run(10 * minute)
        assertEquals(0, rig.ads.loads)
        assertFalse(rig.breaks.atBreak())
        rig.consent.gather()
        assertEquals(listOf("consent", "tracking", "start"), rig.ads.steps)
        assertTrue(rig.consent.canRequest && rig.consent.started)
        // Asked once while the app runs.
        rig.consent.gather()
        assertEquals(3, rig.ads.steps.size)
        rig.run(1_000L)
        assertEquals(1, rig.ads.loads)
        assertTrue(rig.breaks.atBreak())
    }

    @Test
    fun withoutConsentNoTrackingQuestionAndNoAds() {
        val rig = Rig(FakeAds(consent = false))
        rig.breaks.resume()
        rig.consent.gather()
        assertEquals(listOf("consent"), rig.ads.steps)
        rig.run(10 * minute)
        assertEquals(0, rig.ads.loads)
        assertFalse(rig.breaks.atBreak())
    }

    @Test
    fun plusAndProAreAskedNothingAndSeeNoFullScreenAd() {
        val rig = Rig(adFree = true)
        rig.breaks.resume()
        rig.consent.gather()
        assertTrue(rig.ads.steps.isEmpty())
        rig.run(20 * minute)
        assertEquals(0, rig.ads.loads)
        assertFalse(rig.breaks.atBreak())
    }

    // ---- The full-screen ad's breaks

    @Test
    fun atMostOneFullScreenAdEveryTenMinutesOfUseAtTheNextBreak() {
        val rig = Rig()
        rig.consent.gather()
        rig.breaks.resume()
        // Loaded a minute before the gap ends, so it is ready at the next break.
        rig.run(9 * minute - 1_000L)
        assertEquals(0, rig.ads.loads)
        rig.run(1_000L)
        assertEquals(1, rig.ads.loads)
        rig.run(59_000L)
        assertFalse(rig.breaks.atBreak())
        rig.run(1_000L)
        assertTrue(rig.breaks.atBreak())
        assertEquals(1, rig.ads.shows)
        assertEquals("0", rig.store.get(AdBreaks.FOREGROUND_MS))
        // Up until it is closed, and then not again at once.
        assertFalse(rig.breaks.atBreak())
        rig.ads.close()
        assertFalse(rig.breaks.atBreak())
        // Missed breaks don't add up: half an hour later, one ad, then ten minutes again.
        rig.run(30 * minute)
        assertTrue(rig.breaks.atBreak())
        rig.ads.close()
        assertFalse(rig.breaks.atBreak())
        rig.run(10 * minute)
        assertTrue(rig.breaks.atBreak())
        assertEquals(3, rig.ads.shows)
    }

    @Test
    fun neverInTheFirstTenSecondsNorInAClassOverARestATimerOrAnOffer() {
        val rig = Rig()
        rig.consent.gather()
        rig.breaks.resume()
        rig.run(11 * minute)
        // Away and back: the first ten seconds are the athlete's own.
        rig.breaks.pause()
        rig.breaks.resume()
        rig.run(9_000L)
        assertFalse(rig.breaks.atBreak())
        rig.run(1_000L)
        rig.inClass = true
        assertFalse(rig.breaks.atBreak())
        rig.inClass = false
        rig.resting = true
        assertFalse(rig.breaks.atBreak())
        rig.resting = false
        rig.busy = true
        assertFalse(rig.breaks.atBreak())
        rig.busy = false
        assertFalse(rig.breaks.atBreak(covered = true))
        assertEquals(0, rig.ads.shows)
        assertTrue(rig.breaks.atBreak())
    }

    @Test
    fun onlyTimeOnScreenCountsAndItIsKeptAcrossARestart() {
        val store = MemoryStore()
        val rig = Rig(store = store)
        rig.consent.gather()
        rig.breaks.resume()
        rig.run(3 * minute)
        rig.breaks.pause()
        assertEquals((3 * minute).toString(), store.get(AdBreaks.FOREGROUND_MS))
        // An hour in the background counts for nothing.
        rig.clock += 60 * minute
        rig.breaks.resume()
        rig.run(6 * minute + 30_000L)
        assertFalse(rig.breaks.atBreak())
        // The app closed and opened again: the nine and a half minutes are still there.
        rig.breaks.pause()
        val again = Rig(store = store).apply { clock = rig.clock }
        again.consent.gather()
        again.breaks.resume()
        again.run(30_000L + 10_000L)
        assertTrue(again.breaks.atBreak())
    }

    @Test
    fun buyingPlusLetsTheLoadedAdGoAndAnOldOneIsReplaced() {
        val rig = Rig()
        rig.consent.gather()
        rig.breaks.resume()
        rig.run(9 * minute)
        assertEquals(1, rig.ads.loads)
        // Never shown for 50 minutes (an offer over every break): let go and loaded again, as Google's expire in an hour.
        rig.run(50 * minute + 1_000L)
        assertEquals(1, rig.ads.drops)
        assertEquals(2, rig.ads.loads)
        rig.adFree = true
        rig.run(1_000L)
        assertEquals(2, rig.ads.drops)
        rig.run(20 * minute)
        assertEquals(2, rig.ads.loads)
        assertFalse(rig.breaks.atBreak())
    }

    @Test
    fun aClassHoldsTheAdBackUntilItEndsOrIsLeftThreeHours() {
        var time = 1_795_024_800_000L
        val store = MemoryStore()
        AppSettings(store).placementDone = true
        val model = AppModel(program, StoredProgress(store), now = { time }, zone = TimeZone.UTC, settings = AppSettings(store),
            plans = Plans(store), ads = FakeAds())
        val training = model.training
        assertFalse(training.inClass())
        model.start(model.today().next!!.id)
        assertTrue(training.inClass())
        time += AdBreakPolicy.CLASS_HOLD_MS - 1
        assertTrue(training.inClass())
        time += 1
        assertFalse(training.inClass())
        time -= 1
        training.abandon()
        assertFalse(training.inClass())
    }

    // ---- The screens

    private fun model(store: MemoryStore = MemoryStore(), ads: FakeAds = FakeAds(), purchases: FakeStore = FakeStore(), clock: () -> Long = { 0L }): AppModel {
        AppSettings(store).placementDone = true
        return AppModel(program, StoredProgress(store), now = { 1_795_024_800_000L }, zone = TimeZone.UTC, settings = AppSettings(store),
            plans = Plans(store, purchases), ads = ads, adStore = store, elapsed = clock)
    }

    @Test
    fun freeSeesTheCardClosingTodayAndRemoveAdsUntilPlusIsBought() = runComposeUiTest {
        val ads = FakeAds()
        val model = model(ads = ads)
        setContent { StreetGymApp(model, PaddingValues(), startAt = Screen.Today) }
        waitForIdle()
        // Today asks for consent first, then the card closes the page.
        assertEquals(listOf("consent", "tracking", "start"), ads.steps)
        onNodeWithContentDescription(AD_STAND_IN).performScrollTo().assertExists()
        // Remove ads opens its offer: no tag, its line.
        onNodeWithContentDescription("Remove ads").performClick()
        onNodeWithText("Plus ends the ads with one payment. Pro does too, and adds Levels 7 to 10.").assertExists()
        onNodeWithText("GET PLUS").performScrollTo().performClick()
        onNodeWithText("CANCEL").performClick()
        // Bought: every card and the button go at once.
        onNodeWithContentDescription(AD_STAND_IN).assertDoesNotExist()
        onNodeWithContentDescription("Remove ads").assertDoesNotExist()
        assertTrue(model.plans.adFree)
    }

    @Test
    fun aWorkoutsCardsWaitForConsentAndTheFocusViewHasNone() = runComposeUiTest {
        val ads = FakeAds()
        val model = model(ads = ads)
        val id = model.today().next!!.id
        model.start(id)
        setContent { StreetGymApp(model, PaddingValues(), startAt = Screen.Workout(id)) }
        waitForIdle()
        // The focus view: no card, no Remove ads, and consent isn't asked mid-workout.
        onNodeWithContentDescription(AD_STAND_IN).assertDoesNotExist()
        onNodeWithContentDescription("Remove ads").assertDoesNotExist()
        assertTrue(ads.steps.isEmpty())
        // The list: still no consent asked, so no card.
        model.workoutView = WorkoutView.LIST
        waitForIdle()
        assertTrue(ads.steps.isEmpty())
        onNodeWithContentDescription(AD_STAND_IN).assertDoesNotExist()
        // Once Today has asked, the list shows its cards between sections and at the end.
        model.adConsent.gather()
        waitForIdle()
        assertTrue(onAllNodesWithContentDescription(AD_STAND_IN).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aLevelsClassesHaveACardAfterTheThirdAndSkillsAfterTheFourthLadder() = runComposeUiTest {
        val model = model()
        model.adConsent.gather()
        setContent { StreetGymApp(model, PaddingValues(), startAt = Screen.Level(1)) }
        onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription(AD_STAND_IN))
        onAllNodesWithContentDescription(AD_STAND_IN).onFirst().assertExists()
        // Skills: one partway down the ladders, one closing the page.
        onNodeWithContentDescription("Progress").performClick()
        assertEquals(2, onAllNodesWithContentDescription(AD_STAND_IN).fetchSemanticsNodes().size)
    }

    @Test
    fun adPrivacySaysWhenGoogleOffersNoChoices() = runComposeUiTest {
        val ads = FakeAds(privacy = AdPrivacy.NONE)
        setContent { StreetGymApp(model(ads = ads), PaddingValues(), startAt = Screen.Settings) }
        onNodeWithText("AD PRIVACY").performScrollTo().performClick()
        onNodeWithText(AD_PRIVACY_NONE).assertExists()
        assertEquals(1, ads.privacyShown)
    }

    @Test
    fun theFullScreenAdWaitsForTheClassToEndThenShowsAtTheNextChangeOfScreen() = runComposeUiTest {
        var clock = 0L
        val ads = FakeAds()
        val model = model(ads = ads, clock = { clock })
        setContent { StreetGymApp(model, PaddingValues(), startAt = Screen.Today) }
        waitForIdle()
        // Minutes of use, ticked every second as the shell does.
        fun use(minutes: Int) = repeat(minutes * 60) {
            clock += 1_000L
            model.adBreaks.tick()
        }
        use(10)
        assertEquals(1, ads.loads)
        // Due, but never inside a class: not as it starts, not on its Timer, not on another tab while it runs.
        model.workoutView = WorkoutView.LIST
        onNodeWithText("START WORKOUT").performScrollTo().performClick()
        onNodeWithContentDescription("Timer").performClick()
        onNodeWithContentDescription("Training").performClick()
        assertEquals(0, ads.shows)
        // The class ended: the next change of tab is the break.
        model.training.abandon()
        onNodeWithContentDescription("Progress").performClick()
        assertEquals(1, ads.shows)
        ads.close()
        // Not again until ten more minutes.
        onNodeWithContentDescription("Training").performClick()
        assertEquals(1, ads.shows)
        // Settings carries the plans, as an offer does: never there.
        use(11)
        onNodeWithContentDescription("Settings").performClick()
        assertEquals(1, ads.shows)
        onNodeWithContentDescription("Today").performClick()
        assertEquals(2, ads.shows)
        ads.close()
        // Plus bought: no more.
        model.plans.buy(Products.PLUS)
        use(11)
        onNodeWithContentDescription("Training").performClick()
        assertEquals(2, ads.shows)
        assertEquals(Tier.PLUS, model.tier)
    }

    private companion object {
        val program: Program by lazy { runBlocking { loadProgram() } }
    }
}
