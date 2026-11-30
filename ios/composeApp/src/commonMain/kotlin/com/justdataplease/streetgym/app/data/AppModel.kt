package com.justdataplease.streetgym.app.data

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.justdataplease.streetgym.app.figure.AnimationLibrary
import com.justdataplease.streetgym.app.resources.Res
import com.justdataplease.streetgym.app.theme.StreetTheme
import com.justdataplease.streetgym.billing.LevelAccess
import com.justdataplease.streetgym.billing.Tier
import com.justdataplease.streetgym.data.equipment.Equipment
import com.justdataplease.streetgym.data.equipment.EquipmentSwitches
import com.justdataplease.streetgym.billing.SavedLimit
import com.justdataplease.streetgym.data.library.CustomDay
import com.justdataplease.streetgym.data.library.CustomDays
import com.justdataplease.streetgym.data.library.ExerciseLibrary
import com.justdataplease.streetgym.data.library.LibraryState
import com.justdataplease.streetgym.data.library.ReadyWorkouts
import com.justdataplease.streetgym.data.library.WorkoutList
import com.justdataplease.streetgym.data.library.WorkoutLists
import com.justdataplease.streetgym.data.points.Points
import com.justdataplease.streetgym.data.points.PointsTotal
import com.justdataplease.streetgym.data.skills.SkillFamily
import com.justdataplease.streetgym.data.skills.SkillLevel
import com.justdataplease.streetgym.data.skills.SkillProgress
import com.justdataplease.streetgym.data.skills.SkillStatus
import com.justdataplease.streetgym.data.skills.SkillSwitches
import com.justdataplease.streetgym.data.skills.switchedOff
import com.justdataplease.streetgym.ui.WorkoutFlow
import com.justdataplease.streetgym.data.CurriculumJsonParser
import com.justdataplease.streetgym.data.effort.Effort
import com.justdataplease.streetgym.data.effort.WorkoutEffort
import com.justdataplease.streetgym.data.epochMillisNow
import com.justdataplease.streetgym.data.model.CurriculumCatalog
import com.justdataplease.streetgym.data.model.TrainingExercise
import com.justdataplease.streetgym.data.model.TrainingLevel
import com.justdataplease.streetgym.data.model.TrainingProgram
import com.justdataplease.streetgym.data.progress.ActiveWorkout
import com.justdataplease.streetgym.data.progress.DayAssignment
import com.justdataplease.streetgym.data.progress.ExamResult
import com.justdataplease.streetgym.data.progress.Intensity
import com.justdataplease.streetgym.data.progress.LevelReplay
import com.justdataplease.streetgym.data.progress.NextClass
import com.justdataplease.streetgym.data.progress.Placement
import com.justdataplease.streetgym.data.progress.Streak
import com.justdataplease.streetgym.data.progress.WorkoutSession
import com.justdataplease.streetgym.data.skills.SkillBook
import com.justdataplease.streetgym.data.skills.SkillCredit
import com.justdataplease.streetgym.data.skills.SkillCurriculumReader
import com.justdataplease.streetgym.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlin.time.Instant

/** The program, the ready workouts, the skills and the line man's movements, read once from the app's files. */
class Program(val catalog: CurriculumCatalog, val skills: SkillBook?, val motions: AnimationLibrary? = null)

/**
 * The program and the ready workouts from the app's files: the same `curriculum.json` and `workouts.json` as Android,
 * and the skills from the same JSON (Android: HomeActivity.loadCatalog). Without the skills a class still trains; it
 * credits no skill. The movements (`exercise_animations.json`) are read with them, as Android preloads them with the
 * catalog; without them every figure stands as Android's fallback.
 */
suspend fun loadProgram(): Program = withContext(Dispatchers.Default) {
    val root = JSONObject(Res.readBytes("files/curriculum.json").decodeToString())
    val workouts = runCatching { JSONObject(Res.readBytes("files/workouts.json").decodeToString()).optJSONArray("workouts") }.getOrNull()
    val skills = runCatching { SkillCurriculumReader.read(root) }.getOrNull()
    val motions = runCatching { AnimationLibrary.read(Res.readBytes("files/exercise_animations.json").decodeToString()) }.getOrNull()
    Program(CurriculumJsonParser.parse(root, workouts), skills, motions)
}

/** The line man's movements alone. */
suspend fun loadMotions(): AnimationLibrary = withContext(Dispatchers.Default) {
    AnimationLibrary.read(Res.readBytes("files/exercise_animations.json").decodeToString())
}

/** The program alone. */
suspend fun loadCatalog(): CurriculumCatalog = loadProgram().catalog

/** The streak now, with the seven days of this week for the week row. */
class StreakSnapshot(val streak: Streak, val week: List<Streak.Day>)

/**
 * The [Streak] from this phone's history and clock. A day is the local date in the phone's time zone; it turns at
 * local midnight (Android: StreakDays).
 */
object LocalDays {
    private const val DAY_MILLIS = 86_400_000L

    /** The local calendar day of [millis] in [zone], as days since 1970-01-01. */
    fun epochDay(millis: Long, zone: TimeZone): Long =
        (millis + zone.offsetAt(Instant.fromEpochMilliseconds(millis)).totalSeconds * 1_000L).floorDiv(DAY_MILLIS)

    /** The local days with a workout finished ([Streak.counts]). */
    fun trained(sessions: List<WorkoutSession>, zone: TimeZone): Set<Long> =
        sessions.filter(Streak::counts).mapTo(HashSet()) { epochDay(it.completedAtEpochMillis, zone) }

    /** [firstWeekday]: 1 Monday to 7 Sunday ([Streak]'s numbering), where the phone's region starts its weeks. */
    fun snapshot(sessions: List<WorkoutSession>, now: Long, zone: TimeZone, firstWeekday: Int = Streak.MONDAY): StreakSnapshot {
        val days = trained(sessions, zone)
        val today = epochDay(now, zone)
        return StreakSnapshot(Streak.of(days, today), Streak.week(days, today, firstWeekday))
    }

    /**
     * A calendar's first weekday, 1 Sunday to 7 Saturday (java.util.Calendar's and NSCalendar's numbering), as [Streak]'s
     * 1 Monday to 7 Sunday (Android: StreakDays.isoWeekday).
     */
    fun isoWeekday(calendarDay: Int): Int = (calendarDay + 5) % 7 + 1
}

/** The words over the class's title on Today (Android: renderDashboard's label). */
sealed interface TodayLabel {
    /** "Repeat: …": a repeat in progress. */
    data object Repeat : TodayLabel
    /** "Repeating for the exam": an exam's block repeated. */
    data object Exam : TodayLabel
    /** "Repeating from Level N": a level gone back to. */
    data class Replay(val level: Int) : TodayLabel
}

/**
 * What Today shows. [next] is null once every class is complete. [repeating]: the class in progress is a completed one
 * trained again, which Today resumes as a repeat. [canComplete]: Complete day is offered.
 */
class Today(
    val next: TrainingProgram?,
    val level: TrainingLevel?,
    val resume: Boolean,
    val locked: Boolean,
    val done: Int,
    val total: Int,
    val streak: StreakSnapshot,
    val repeating: Boolean = false,
    val label: TodayLabel? = null,
    val canComplete: Boolean = !repeating,
)

/** What asking to start a class did. */
enum class Start {
    /** The class is in progress: started now, or resumed. */
    STARTED,
    /** Another class is in progress; starting this one ends it, so the athlete is asked first. */
    ASK_REPLACE,
    /** Not a class that can start now: not today's, or behind a tier. */
    LOCKED,
}

/** Where a level stands for the athlete (Android: ThemeDecor.LevelState). */
enum class LevelState { DONE, CURRENT, UPCOMING }

/**
 * Why an exercise is left out of the athlete's classes (Android: HomeActivity.LeftOut): its skill switched off, named
 * by the family ([Skill]), or equipment their spot lacks ([Gear]).
 */
sealed interface LeftOut {
    data class Skill(val name: String) : LeftOut
    data class Gear(val equipment: Equipment) : LeftOut
}

/** What the athlete tried to open that a higher tier gives (Android: TiersPanel.Paywall). */
sealed interface Paywall {
    /** Level [number]: Plus opens 4 to 6, Pro 7 to 10. */
    data class Level(val number: Int) : Paywall
    /** The ready workouts of the Library: Pro. */
    data object Ready : Paywall
    /** Training › Parks: Plus. */
    data object Parks : Paywall
    /** All [limit] saved and own days are used. */
    data class Saved(val limit: Int) : Paywall
    /** Making own workouts: Plus. */
    data object Custom : Paywall
    /** Own lists: Plus, or more of them with Pro once Plus has made all of its [limit]. */
    data class Lists(val limit: Int) : Paywall
    /** Progress › Leaderboard: Plus. */
    data object Leaderboard : Paywall
    /** The title bar's Remove ads: both plans end the ads, so it locks nothing. */
    data object Ads : Paywall
}

/**
 * Which plans an offer shows, and its tag (Android: TiersPanel's proOnly, its badge and render's visibility): an offer
 * shows only the plans that unlock what was tried; Settings ([paywall] null) shows both with what is owned.
 */
object Offers {
    /** Only Pro opens it: the ready workouts, and Levels 7 to 10. */
    fun proOnly(paywall: Paywall?): Boolean =
        paywall == Paywall.Ready || paywall is Paywall.Level && LevelAccess.tierFor(paywall.number) == Tier.PRO

    /** The tag over an offer: Pro past Plus or for what only Pro opens, else Plus; none in Settings or on Remove ads. */
    fun badge(paywall: Paywall?, tier: Tier): Tier? = when {
        paywall == null || paywall == Paywall.Ads -> null
        proOnly(paywall) || tier >= Tier.PLUS -> Tier.PRO
        else -> Tier.PLUS
    }

    /** The Plus plan shows: always in Settings; in an offer, unless only Pro opens it or Plus is already owned. */
    fun showsPlus(paywall: Paywall?, tier: Tier): Boolean = !(proOnly(paywall) || paywall != null && tier >= Tier.PLUS)

    /** The Pro plan shows: always in Settings; in an offer, until Pro is owned. */
    fun showsPro(paywall: Paywall?, tier: Tier): Boolean = !(paywall != null && tier == Tier.PRO)

    /**
     * The plan an offer leads with, as Google Analytics' paywall_view tells it: Pro when only Pro opens it or the athlete
     * has Plus, else Plus (Android: TiersPanel.offeredTier).
     */
    fun offered(paywall: Paywall?, tier: Tier): Tier = if (proOnly(paywall) || tier >= Tier.PLUS) Tier.PRO else Tier.PLUS
}

/** A limit of My workouts reached: the [Offer] of a higher tier, or on Pro, nothing more to give. */
sealed interface Limit {
    data class Offer(val paywall: Paywall) : Limit
    /** Pro's own limit, of [lists] or of saved and own days: nothing more to give. */
    data class ProFull(val lists: Boolean) : Limit
}

/** What "Save workout" still needs: a name, or an exercise. */
enum class DraftProblem { NAME, EXERCISE }

/** A level's card on Training › Levels: [complete] of its classes passed; [locked] behind a tier. */
class LevelCard(val level: TrainingLevel, val state: LevelState, val complete: Int, val locked: Boolean)

/** Training › Levels: the replay in effect, the class the athlete stopped at, and every level. */
class Levels(val replay: LevelReplay?, val furthest: TrainingProgram?, val cards: List<LevelCard>)

/**
 * One class in its level's list (Android: ProgramListAdapter). [assigned]: today's; [off]: passed by the skill and
 * equipment switches; [exam]: an exam's latest result.
 */
class ClassRow(val program: TrainingProgram, val completed: Boolean, val assigned: Boolean, val off: Boolean, val exam: ExamResult?) {
    /** Reached: its details show. */
    val unlocked: Boolean get() = completed || assigned
}

/**
 * A level's page (Android: renderWorkouts). [complete]: classes completed or switched off. [current]: the open level of
 * today's class, which offers Complete level ([levelOneHint] on Level 1 outside a replay); [canGoBack]: an earlier
 * level, which offers to go back to it.
 */
class LevelPage(
    val level: TrainingLevel,
    val complete: Int,
    val locked: Boolean,
    val current: Boolean,
    val levelOneHint: Boolean,
    val canGoBack: Boolean,
    val rows: List<ClassRow>,
)

/**
 * The app's state over the shared engine: the program, the athlete's saved progress and choices, and what each screen
 * reads from them. Screens call it while they draw, so a change here redraws them.
 *
 * [plans] is what the athlete bought, and the [tier] every screen reads from it; [tier] given alone is the lowest tier
 * the model shows (previews and tests; Pro by default, as Android's development builds). [ads] is the phone's ad SDK,
 * whose consent ([adConsent]) and full-screen breaks ([adBreaks]) follow Android's rules, keeping their time in
 * [adStore] on [elapsed], a clock that only moves on. [skills] credits a finished class's sets to skills. [device] keeps the screen on and cues the end of a rest.
 * [motions] are the line man's movements; [settings] keeps the athlete's choices. [firstWeekday] (1 Monday to 7
 * Sunday) starts the streak's week where the phone's region starts it.
 */
@Stable
class AppModel(
    private val catalog: CurriculumCatalog,
    val progress: StoredProgress,
    val skills: SkillBook? = null,
    tier: Tier = Tier.PRO,
    private val now: () -> Long = ::epochMillisNow,
    /** The phone's time zone: days, and the dates shown. */
    val zone: TimeZone = TimeZone.currentSystemDefault(),
    val device: WorkoutDevice = WorkoutDevice.None,
    val motions: AnimationLibrary? = null,
    private val settings: AppSettings = AppSettings(MemoryStore()),
    val firstWeekday: Int = Streak.MONDAY,
    /** My workouts: saved days, own workouts and their lists. */
    private val library: LibraryStore = LibraryStore(MemoryStore()),
    /** The Timer tab's clocks and their alerts. */
    val timing: Timing = Timing(TimingStore(MemoryStore(), WallClock(now)), device, { zone }),
    /** Training › Parks: the parks, the athlete's location and the map. */
    parksSource: ParksSource = BundledParks,
    location: PhoneLocation = PhoneLocation.Fixed(),
    val plans: Plans = Plans(floor = tier),
    val ads: Ads = Ads.None,
    adStore: KeyValueStore = MemoryStore(),
    elapsed: () -> Long = now,
    /** The widget, the account, the cloud documents and what the phone says about itself. */
    val services: PhoneServices = PhoneServices(),
) {
    constructor(
        program: Program,
        progress: StoredProgress,
        tier: Tier = Tier.PRO,
        now: () -> Long = ::epochMillisNow,
        zone: TimeZone = TimeZone.currentSystemDefault(),
        device: WorkoutDevice = WorkoutDevice.None,
        settings: AppSettings = AppSettings(MemoryStore()),
        firstWeekday: Int = Streak.MONDAY,
        library: LibraryStore = LibraryStore(MemoryStore()),
        timing: Timing = Timing(TimingStore(MemoryStore(), WallClock(now)), device, { zone }),
        parksSource: ParksSource = BundledParks,
        location: PhoneLocation = PhoneLocation.Fixed(),
        plans: Plans = Plans(floor = tier),
        ads: Ads = Ads.None,
        adStore: KeyValueStore = MemoryStore(),
        elapsed: () -> Long = now,
        services: PhoneServices = PhoneServices(),
    ) : this(program.catalog, progress, program.skills, tier, now, zone, device, program.motions, settings, firstWeekday, library,
        timing, parksSource, location, plans, ads, adStore, elapsed, services)

    /**
     * The tier every screen reads (Android: Entitlement.tier): from what was bought, so a purchase, a refund, a lapse or
     * a restore redraws whatever shows.
     */
    val tier: Tier get() = plans.tier

    /**
     * Google Analytics 4 (Android: analytics/GoogleAnalytics.kt, set up in onCreate): Firebase Analytics when the build
     * has Firebase ([PhoneServices.analytics]), else nothing at all. Collection follows the saved consent and Share my
     * progress from the start; kept under Android's names with the rest.
     */
    val googleAnalytics = GoogleAnalytics(services.analytics, adStore) { settings.shareProgress }.also { it.start() }

    /** Google Analytics' consent, from Google's consent form (Android: ConsentWatcher). */
    val analyticsConsent = ConsentWatcher(ads, googleAnalytics)

    /**
     * Consent first: Google's form, Apple's tracking question, then the ad SDK (Android: NativeAdOwner). Each answer of
     * Google's decides Google Analytics' consent again.
     */
    val adConsent = AdConsent(ads, analyticsConsent::update) { plans.adFree }

    /** Training › Parks (Android: renderParks, its search and location, ParksUpdater). */
    val parks = ParksState(parksSource, location, settings, now)

    private val written: List<TrainingProgram> = NextClass.ordered(catalog)
    private val byId: Map<String, TrainingProgram> = written.associateBy(TrainingProgram::id)
    /** The ready workouts of the Library, by id (Android: readyIndex), as written: they run at Normal. */
    private val readyById: Map<String, TrainingProgram> = catalog.workouts.associateBy(TrainingProgram::id)

    private val saves = Saves()

    private var screenAwake by mutableStateOf(settings.keepScreenAwake)
    private var sounds by mutableStateOf(settings.soundCues)
    private var skillsOff by mutableStateOf(settings.skillSwitches)
    private var equipmentOff by mutableStateOf(settings.equipment)
    private var look by mutableStateOf(settings.theme)
    private var inspecting by mutableStateOf(settings.inspectAllDays)
    private var developer by mutableStateOf(settings.developerUnlocked)
    /**
     * Per class, the exercises the athlete chose to do anyway though switched off ("Continue"), by exercise key, while
     * the app runs; starting another class forgets them (Android: offAllowed).
     */
    private var allowed by mutableStateOf<Map<String, Set<String>>>(emptyMap())

    /** The class in training: its sets, the rest timer and finishing it. */
    val training = Training(
        progress, skills, catalog.movementGrades, now, zone, device, saves,
        sound = { sounds },
        leftOutOfExam = { exercise -> exercise.movementId?.let(skillSwitches::isOff) == true || equipment.isOff(exercise) },
        leftOut = { program, flow -> leftOutKeys(program, flow) },
    ) { id, intensity -> programAt(id, intensity) }

    /** The full-screen ad's breaks on Free (Android: WorkoutAdBreak and adBreakNow). */
    val adBreaks = AdBreaks(ads, adConsent, adStore, elapsed, adFree = { plans.adFree }, timingBusy = { timing.state.busy },
        resting = { training.resting() }, inClass = { training.inClass() })

    /**
     * The account, the profile, Pro's cloud copy, the leaderboard and progress analytics (Android: account/,
     * leaderboard/, analytics/), kept with the rest under Android's names. Without Firebase in the build it does nothing.
     */
    val cloud = CloudAccount(services.account, services.documents?.takeIf { services.account.available }, adStore, progress, library,
        tier = { this.tier }, now = now, score = { pointsTotal()?.let(Scores::from) }, refresh = { saves.bump() },
        sharing = { shareProgress }, appSet = services.appSet)

    /** Each skill's rank before the class finishing now, for Google Analytics' skill_rank_up (only while it collects). */
    private var ranksBefore: Map<String, SkillLevel>? = null

    init {
        training.finishing = {
            ranksBefore = skillProgress()?.takeIf { googleAnalytics.collecting }?.statuses?.associate { it.skill.id to it.level }
        }
        // A finished class: the cloud copy and the score follow, its sets go to progress analytics, and Google Analytics
        // counts it with the ranks it raised (Android: askEffortAndFinish).
        training.finished = { session, program, flow, active, leftOut, movementOf ->
            cloud.changed()
            cloud.analytics.classFinished(AnalyticsPayload.sessionId(session),
                AnalyticsPayload.session(session, program, flow, active, leftOut, movementOf), ::installSnapshot)
            googleAnalytics.classComplete(program, session.intensity, session.repeat, session.durationSeconds)
            val before = ranksBefore
            ranksBefore = null
            // A rank a harder rung carries isn't a rank of its own: only the rung that earned it counts.
            if (before != null) skillProgress()?.statuses
                ?.filter { it.carriedBy == null && it.level > (before[it.skill.id] ?: it.level) }
                ?.forEach { googleAnalytics.skillRankUp(it.skill.id, it.level) }
        }
    }

    /** The look picked in Settings, kept on the phone (Android: AppSettings.theme); every screen follows at once. */
    /**
     * The app's version, as Settings › About shows it and progress analytics sends it: the Android app's versionName
     * ("Version 2.14.1"), with Android's debug suffix in a debug build (App sets it). Null: Settings reads the build's
     * versionName itself (previews, tests).
     */
    var version: String? by mutableStateOf(null)

    /** The taps on the version line toward the developer settings, while the app runs. */
    val versionTaps = com.justdataplease.streetgym.app.ui.VersionTaps()

    var theme: StreetTheme
        get() = look
        set(value) {
            look = value
            settings.theme = value
        }

    /** Settings › Skills in your classes: what is switched off, kept under Android's key; the screens follow at once. */
    var skillSwitches: SkillSwitches
        get() = skillsOff
        set(value) {
            skillsOff = value
            settings.skillSwitches = value
            saves.bump()
        }

    /** Settings › Equipment you have: what the athlete's spot lacks. */
    var equipment: EquipmentSwitches
        get() = equipmentOff
        set(value) {
            equipmentOff = value
            settings.equipment = value
            saves.bump()
        }

    /** Developer settings › Inspect all days: classes not reached open read-only. */
    var inspectAllDays: Boolean
        get() = inspecting
        set(value) {
            inspecting = value
            settings.inspectAllDays = value
        }

    /** The developer settings were opened by ten taps on the version; one tap opens them again. */
    var developerUnlocked: Boolean
        get() = developer
        set(value) {
            developer = value
            settings.developerUnlocked = value
        }

    /**
     * The local day the screens were drawn for; [refreshDay] moves it on after midnight, which redraws Today's flame
     * and puts today's pick back to Normal (Android: onResume and streakDrawnOn).
     */
    var day by mutableLongStateOf(LocalDays.epochDay(now(), zone))
        private set

    /**
     * How often the app came back to the screen; the park scene starts again each time, as Android's does when its
     * window shows again.
     */
    var resumes by mutableIntStateOf(0)
        private set

    /** The app is on screen again: the park scene starts over and Today looks at the clock (Android: onResume). */
    fun resumed() {
        resumes++
        refreshDay()
        timing.resumed()
        plans.connect()
        adBreaks.resume()
        opened()
    }

    /**
     * The app is on screen, at its start too (Android: onResume): Pro catches up with the cloud at most every six hours,
     * progress analytics writes the install's record at most every ten minutes, and Google Analytics' consent is decided
     * again from what Google's consent SDK knows, asked once per launch (Android: onCreate's ConsentWatcher.refresh and
     * onResume's update).
     */
    fun opened() {
        cloud.resumed()
        syncAnalytics()
        analyticsConsent.refresh()
    }

    /**
     * Google Analytics' screen_view for the screen [name] now on view, [key] telling a redraw from a new screen, and the
     * user properties on the way (Android: trackScreen); ui/Shell.kt calls it as the screen, its tab or the tier changes.
     */
    fun trackScreen(name: String, key: Any) {
        googleAnalytics.screen(name, key)
        syncUserProperties()
    }

    /** Google Analytics' user properties: the tier, the next class's level and the theme (Android: syncUserProperties). */
    fun syncUserProperties() = googleAnalytics.userProperties(tier, assigned()?.levelNumber, theme.key)

    /** The offer for [paywall] opened (Android: showPaywall's paywall_view), with the plan it leads with. */
    fun offerShown(paywall: Paywall) = googleAnalytics.paywallView(paywall.analyticsSource, Offers.offered(paywall, tier))

    /** Progress analytics, once the first screen with its sharing note was answered (Android: syncAnalytics). */
    fun syncAnalytics(force: Boolean = false) {
        if (!settings.placementDone) return
        cloud.analytics.sync(force, ::installSnapshot)
    }

    /** This install's training for progress analytics (Android: analyticsSnapshot). */
    fun installSnapshot(): InstallSnapshot {
        val history = progress.sessionHistory()
        val at = furthest()
        return InstallSnapshot(
            versionName = version.orEmpty(),
            versionCode = services.versionCode,
            tier = tier,
            debug = plans.canSimulate,
            skills = skillProgress()?.let(AnalyticsPayload::skills),
            score = null,
            switches = SkillSwitches.format(skillSwitches),
            completedClasses = progress.completedProgramIds().size,
            trainedClasses = history.count { !it.manuallyCompleted },
            markedClasses = Scores.markedComplete(history),
            atLevel = at?.levelNumber,
            atDay = at?.number,
        )
    }

    /** The username the park greets ("Well done, <name>!"), once a profile has one (Android: renderDashboard's ParkSceneView). */
    fun greetedName(): String? = cloud.profile()?.username

    /** The app left the screen (Android: onPause): the ad clock stops. */
    fun paused() {
        adBreaks.pause()
    }

    /** The strength test was answered or skipped (Android: AppSettings.placementDone); Start over asks it again. */
    private var placed by mutableStateOf(settings.placementDone)

    /** The strength test's rules over the program. */
    val strengthTest = StrengthTest(written)

    /** The strength test's answers while the app runs. */
    val placementForm = PlacementForm()

    /**
     * True for a new athlete, who is asked the strength test on Today in place of the day's class: nothing answered or
     * skipped, no class completed and none in progress. Any progress, even from before the test existed, settles it for
     * good (Android: askPlacement and Placement.shouldAsk).
     */
    fun placementAsked(): Boolean {
        saves.count
        val ask = Placement.shouldAsk(placed, progress.completedProgramIds().size, progress.activeWorkout() != null)
        // Kept on the phone only: what the screens show doesn't change, so nothing needs drawing again.
        if (!ask && !placed && !settings.placementDone) settings.placementDone = true
        return ask
    }

    /** The strength test's answer for the counts on the form, on this tier. */
    fun placementResult(): StrengthResult? {
        val form = placementForm
        if (!form.ready) return null
        val (pullUps, pushUps, squats) = form.counts.toList()
        return strengthTest.result(pullUps, pushUps, squats, form.skill, tier)
    }

    /**
     * "Start at …", "Start from scratch" or "Skip and start at Level 1" (Android: startPlacement): every class before
     * [start] is marked done as placed, worth no points or ranks, and the test is settled.
     */
    fun startPlacement(start: Placement.Start) {
        val skipped = strengthTest.skipped(start)
        if (skipped.isNotEmpty()) {
            progress.completePrograms(skipped, at = now(), placed = true)
            cloud.changed()
        }
        settings.placementDone = true
        placed = true
        // The counts and the start go with the install's record from the next write on (Android: analytics.placed).
        val counts = placementForm.counts.toList()
        cloud.analytics.placed(PlacementRecord(counts.getOrNull(0)?.takeIf { it >= 0 }, counts.getOrNull(1)?.takeIf { it >= 0 },
            counts.getOrNull(2)?.takeIf { it >= 0 }, placementForm.skill, start.level, start.day))
        // tutorial_complete: a level test picked, the counts' start (Calculate), or skipped (Android: startPlacement).
        googleAnalytics.tutorialComplete(start.level, start.day, when {
            placementForm.skill > 0 -> GoogleAnalytics.METHOD_SKILL
            placementForm.shown -> GoogleAnalytics.METHOD_TEST
            else -> GoogleAnalytics.METHOD_SKIP
        })
        syncAnalytics(force = true)
        placementForm.clear()
        training.skipRest()
        saves.bump()
    }

    /** Share my progress, at the end of the strength test (Android: AppSettings.shareProgress). */
    var shareProgress: Boolean
        get() = sharing
        set(value) {
            sharing = value
            settings.shareProgress = value
            // Off deletes what this install shared; on writes at the next sync (Android: Analytics.shareChanged). Google
            // Analytics stops or starts with it (Android: ShareProgressView's GoogleAnalytics.sharingChanged).
            cloud.analytics.shareChanged(value)
            googleAnalytics.sharingChanged(value)
        }

    private var sharing by mutableStateOf(settings.shareProgress)

    /** Looks at the clock: true when a new local day began since the screens were drawn. */
    fun refreshDay(): Boolean {
        val today = LocalDays.epochDay(now(), zone)
        if (today == day) return false
        day = today
        return true
    }

    private var view by mutableStateOf(settings.workoutView)

    /**
     * Focus or List, as the athlete last picked it on a class page, in Settings or in the workout's title bar
     * (Android: AppSettings.workoutView); both show the same class in progress, so switching keeps every tick and the rest.
     */
    var workoutView: WorkoutView
        get() = view
        set(value) {
            view = value
            settings.workoutView = value
        }

    /** Settings › Keep screen awake (Android: AppSettings.keepScreenAwake): the list view keeps the screen on only with it. */
    var keepScreenAwake: Boolean
        get() = screenAwake
        set(value) {
            screenAwake = value
            settings.keepScreenAwake = value
        }

    /** Settings › Rest timer sound (Android: AppSettings.soundCues): the beeps at the end of a rest and of a timed set. */
    var soundCues: Boolean
        get() = sounds
        set(value) {
            sounds = value
            settings.soundCues = value
        }

    /** Today's pick in "How do you feel today?" and the local day it was made on (Android: AppSettings.intensityToday). */
    private var pick by mutableStateOf(settings.intensityToday(now(), zone) to LocalDays.epochDay(now(), zone))

    /** The day's pick: Normal again on a new local day. */
    private fun todayPick(): Intensity = pick.takeIf { it.second == day }?.first ?: Intensity.NORMAL

    /**
     * Easier, Normal or Harder for the strength work: the class in progress's, else today's pick, kept on the phone for
     * the day. A change applies to the class in progress too, so its reps follow at once (Android: currentIntensity and
     * setIntensity).
     */
    var intensity: Intensity
        get() = training.active()?.intensity ?: todayPick()
        set(value) {
            refreshDay()
            pick = value to day
            settings.setIntensityToday(value, now(), zone)
            if (progress.activeWorkout() != null) {
                progress.setIntensity(value)
                saves.bump()
            }
        }

    /** A class as it is trained today, at [intensity]; an own workout or a ready workout as written. */
    fun program(id: String): TrainingProgram? = programAt(id, intensity)

    /** A class at [intensity]; an own workout or a ready workout always runs as written (Android: intensityFor). */
    private fun programAt(id: String, intensity: Intensity): TrainingProgram? =
        if (CustomDays.offProgram(id)) programById(id) else byId[id]?.let(intensity::scale)

    /**
     * Any day by its id, as written: a class of the program, one of the athlete's own workouts while it exists, or a
     * ready workout (Android: programById).
     */
    fun programById(id: String): TrainingProgram? {
        saves.count
        return when {
            CustomDays.isCustom(id) -> library.customDay(id)?.let(CustomDays::toProgram)
            ReadyWorkouts.isReady(id) -> readyById[id]
            else -> byId[id]
        }
    }

    fun level(number: Int): TrainingLevel? = catalog.levels.firstOrNull { it.number == number }

    fun levelLocked(number: Int): Boolean = LevelAccess.locked(number, tier)

    /** Whether [id] is the class the sequence offers now: the one that can be started or marked complete. */
    fun isToday(id: String): Boolean {
        saves.count
        // The sequence's class, whatever is in progress: a repeat in progress is not today's (Android: assignedProgram).
        return assigned()?.id == id
    }

    fun isCompleted(id: String): Boolean {
        saves.count
        return progress.isProgramCompleted(id)
    }

    fun today(): Today {
        saves.count
        day
        val completed = progress.completedProgramIds()
        val active = progress.activeWorkout()
        // The class in progress, if it may run, else the sequence's (Android: renderDashboard).
        // An own or ready workout in progress takes the card too, until it is finished or ended.
        val next = active?.takeIf(::canRun)?.programId?.let(::programById) ?: assigned()
        val repeating = active?.repeat == true && active.programId == next?.id
        val replay = levelReplay()
        return Today(
            next = next?.let { program(it.id) ?: it },
            level = next?.let { level(it.levelNumber) },
            resume = active != null && active.programId == next?.id,
            locked = next != null && levelLocked(next.levelNumber),
            done = written.count { it.id in completed },
            total = written.size,
            streak = LocalDays.snapshot(progress.sessionHistory(), now(), zone, firstWeekday),
            repeating = repeating,
            label = when {
                repeating -> TodayLabel.Repeat
                replay == null -> null
                replay.fromProgramId != null -> TodayLabel.Exam
                else -> TodayLabel.Replay(replay.levelNumber)
            },
            canComplete = next != null && canStart(next.id) && !repeating,
        )
    }

    /**
     * Classes completed, or left with nothing to train by the skill or equipment switches: the sequence steps over both
     * (Android: passedIds).
     */
    private fun passed(completed: Set<String> = progress.completedProgramIds()): Set<String> =
        NextClass.passed(written, completed, skillSwitches, equipment)

    /**
     * The level replay in effect, or null; one that has caught up with the furthest class ends here (Android:
     * levelReplay). Ending it changes nothing a screen shows, so it needs no redraw.
     */
    fun levelReplay(): LevelReplay? {
        saves.count
        val replay = progress.levelReplay() ?: return null
        if (DayAssignment.replaying(written, passed(), replay, TrainingProgram::id, TrainingProgram::levelNumber)) return replay
        progress.endLevelReplay()
        return null
    }

    /** The class the sequence assigns, whatever is in progress, a replay's included (Android: assignedProgram). */
    private fun assigned(): TrainingProgram? = NextClass.of(written, passed(), levelReplay())

    /** The first class never completed: where the athlete stopped, whatever they repeat (Android: furthestProgram). */
    private fun furthest(passed: Set<String> = passed()): TrainingProgram? = written.firstOrNull { it.id !in passed }

    /**
     * Today's class, one of the athlete's own workouts, or a ready workout the tier opens: those start any time; never in
     * a level the tier doesn't open (Android: canStart).
     */
    fun canStart(id: String): Boolean =
        (assigned()?.id == id || CustomDays.isCustom(id) && library.customDay(id) != null ||
            ReadyWorkouts.isReady(id) && id in readyById && !readyLocked(id)) &&
            programById(id)?.levelNumber?.let(::levelLocked) != true

    /** A completed class can be trained again, in a level the tier opens (Android: canRepeat). */
    fun canRepeat(id: String): Boolean = progress.isProgramCompleted(id) && programById(id)?.levelNumber?.let(::levelLocked) == false

    /**
     * A ready workout on a tier without them, which shows only its name and the Pro offer; the free ones open on every
     * tier (Android: readyLocked).
     */
    fun readyLocked(id: String): Boolean = ReadyWorkouts.isReady(id) && !tier.readyWorkouts && readyById[id]?.free != true

    /** The class in progress may go on: a repeat of a completed class, or today's (Android: canRun). */
    private fun canRun(active: ActiveWorkout): Boolean = if (active.repeat) canRepeat(active.programId) else canStart(active.programId)

    /**
     * Starts class [id], or with [repeat] a completed one again; the class already in progress is resumed. Another
     * class in progress is ended only with [replace] (Android: requestStart and its "Another workout is active").
     */
    fun start(id: String, repeat: Boolean = false, replace: Boolean = false): Start {
        if (!(if (repeat) canRepeat(id) else canStart(id))) return Start.LOCKED
        val current = progress.activeWorkout()
        if (current?.programId != id) allowed = allowed - id
        if (current != null && current.programId == id && current.repeat == repeat) return Start.STARTED
        if (current != null) {
            if (!replace) return Start.ASK_REPLACE
            training.abandon()
        }
        // An own day or a ready workout runs as written (Android: intensityFor).
        val picked = if (CustomDays.offProgram(id)) Intensity.NORMAL else todayPick()
        progress.startWorkout(id, now(), repeat = repeat, intensity = picked)
        // A new workout, not a resumed one, counts as class_start (Android: startWorkout).
        programById(id)?.let { googleAnalytics.classStart(it, picked, repeat) }
        saves.bump()
        return Start.STARTED
    }

    /** "Complete day": marks the class done without training, so the sequence moves on. It earns nothing. */
    fun completeDay(id: String) {
        progress.completePrograms(listOf(id), at = now())
        training.skipRest()
        saves.bump()
        cloud.changed()
    }

    /** Training › Levels: every level with how far the athlete is through it (Android: renderLevels and levelCard). */
    fun levels(): Levels {
        saves.count
        val passed = passed()
        val current = assigned()?.levelNumber
        val cards = catalog.levels.sortedBy { it.number }.map { level ->
            val state = when {
                level.number == current -> LevelState.CURRENT
                level.programs.all { it.id in passed } -> LevelState.DONE
                else -> LevelState.UPCOMING
            }
            LevelCard(level, state, level.programs.count { it.id in passed }, levelLocked(level.number))
        }
        return Levels(levelReplay(), furthest(passed), cards)
    }

    /** A level's page and its classes (Android: renderWorkouts). */
    fun levelPage(number: Int): LevelPage? {
        saves.count
        val level = level(number) ?: return null
        val completed = progress.completedProgramIds()
        val passed = passed(completed)
        // Classes the switches leave with nothing to train count as passed, greyed in the list.
        val switchedOff = passed - completed
        val locked = levelLocked(number)
        val assigned = assigned()
        val exams = progress.examLog()
        val current = assigned?.levelNumber == number && !locked
        val rows = level.programs.sortedBy { it.number }.map { program ->
            ClassRow(program, program.id in completed, program.id == assigned?.id, program.id in switchedOff,
                if (program.isExam) exams.latest(program.id) else null)
        }
        return LevelPage(
            level = level,
            complete = level.programs.count { it.id in completed || it.id in switchedOff },
            locked = locked,
            current = current,
            levelOneHint = current && number == 1 && levelReplay() == null,
            // Any level before the furthest class can be trained again; nothing completed is undone.
            canGoBack = number < (furthest(passed)?.levelNumber ?: Int.MAX_VALUE) && assigned?.levelNumber != number && !locked,
            rows = rows,
        )
    }

    /** "Complete level": every class of [number] done without training (Android: renderWorkouts' Complete level). */
    fun completeLevel(number: Int) {
        val level = level(number) ?: return
        progress.completePrograms(level.programs.map(TrainingProgram::id), at = now())
        training.skipRest()
        saves.bump()
        cloud.changed()
    }

    /** "Go back to this level": Today starts again at its first class (Android: requestLevelReplay). */
    fun goBackTo(number: Int) {
        progress.startLevelReplay(number)
        training.skipRest()
        saves.bump()
    }

    /** "Return to my furthest day" (Android: replayCard). */
    fun returnToFurthest() {
        progress.endLevelReplay()
        training.skipRest()
        saves.bump()
    }

    /** The latest attempt at exam class [id], or null when it was never taken. */
    fun examResult(id: String): ExamResult? {
        saves.count
        return progress.examLog().latest(id)
    }

    /**
     * Saves which of [question]'s targets were [reached] (Android: askExam's Save results), each by its movement as
     * Android keeps them.
     */
    fun saveExam(question: ExamQuestion, reached: List<Boolean>): ExamResult {
        val ids = question.tests.map { (exercise, _) -> exercise.movementId ?: exercise.id }
        val result = ExamResult(question.exam.id, now(), ids.filterIndexed { index, _ -> reached[index] },
            ids.filterIndexed { index, _ -> !reached[index] })
        progress.recordExam(result)
        googleAnalytics.examComplete(question.exam, result.passed)
        saves.bump()
        cloud.changed()
        return result
    }

    /** The classes from the one after the previous exam up to [exam]: the first and how many (Android: askRepeatBlock). */
    fun examBlock(exam: TrainingProgram): Pair<TrainingProgram, Int>? {
        val index = written.indexOfFirst { it.id == exam.id }.takeIf { it >= 0 } ?: return null
        val start = (index - 1 downTo 0).firstOrNull { written[it].isExam }?.plus(1) ?: 0
        return written[start] to index - start + 1
    }

    /** "Repeat N classes": Today goes back to the block's first class and comes through [exam] again. */
    fun repeatBlock(exam: TrainingProgram) {
        val (first, _) = examBlock(exam) ?: return
        progress.startLevelReplay(first.levelNumber, fromProgramId = first.id)
        training.skipRest()
        saves.bump()
    }

    // The athlete's workout rater and what it was made from: the history, the level and the day's intensity.
    private var effortCache: Pair<List<Any?>, WorkoutEffort>? = null

    /** Rates workouts for this athlete (Android: workoutEffort): the typical class of their level and their best sets. */
    private fun workoutEffort(): WorkoutEffort {
        val history = progress.sessionHistory()
        val levelNumber = assigned()?.levelNumber ?: catalog.levels.firstOrNull()?.number ?: 1
        val intensity = intensity
        val key = listOf(history.size, history.firstOrNull()?.completedAtEpochMillis, levelNumber, intensity)
        effortCache?.takeIf { it.first == key }?.let { return it.second }
        val bests = skills?.let { book -> book.progress(Scores.credits(history)).statuses.associate { it.skill.id to it.best } }.orEmpty()
        val classes = level(levelNumber)?.programs.orEmpty().map(intensity::scale)
        return WorkoutEffort(catalog.movementGrades, bests, levelNumber, classes).also { effortCache = key to it }
    }

    /** "Easy / Moderate / Hard for you" for class [id] as it is trained today (Android: effortOf). */
    fun effortOf(id: String): Effort? {
        saves.count
        // A class of the ten levels also speaks for its own level by its RPE and exam (Android: effortOf's onProgram).
        return program(id)?.let { workoutEffort().rate(it, onProgram = !CustomDays.offProgram(id)) }
    }

    /**
     * The exercise class [id]'s tile plays: its hardest, a moving one before a hold of the same grade (Android:
     * EffortUi.tileExercise).
     */
    fun tileOf(id: String): TrainingExercise? {
        saves.count
        return program(id)?.let { program ->
            workoutEffort().hardest(program) { tiles.moves(it.movementId, it.name.resolve(), it.category, it.equipment) }
        }
    }

    private val tiles: AnimationLibrary by lazy { motions ?: AnimationLibrary.fallbackLibrary() }

    /**
     * The skill, or the equipment the athlete lacks, that leaves [exercise] (the [index]th of [section]) out of
     * [program]; null when it is in: on, or chosen anyway in this workout (Android: leftOutBy). An own day or a ready
     * workout runs as written.
     */
    fun leftOutBy(program: TrainingProgram, section: String, exercise: TrainingExercise, index: Int): LeftOut? {
        if (CustomDays.offProgram(program.id)) return null
        val family = exercise.movementId?.let(skillSwitches::offFamily)?.let { id -> SkillBook.DEFAULT_FAMILIES.firstOrNull { it.id == id } }
        val lacks = if (family == null) equipment.missing(exercise.equipment) else null
        if (family == null && lacks == null) return null
        if (WorkoutFlow.exerciseKey(section, exercise, index) in allowed[program.id].orEmpty()) return null
        return family?.let { LeftOut.Skill(it.name) } ?: lacks?.let(LeftOut::Gear)
    }

    /** The set keys of [flow] that the switches leave out (Android: leftOutKeys). */
    fun leftOutKeys(program: TrainingProgram, flow: WorkoutFlow): Set<String> =
        if (!skillSwitches.any && !equipment.any) emptySet()
        else flow.steps.filter { leftOutBy(program, it.section, it.exercise, it.exerciseIndex) != null }.mapTo(HashSet()) { it.key }

    /** "Continue" on "Handstand is switched off": the exercises with [exerciseKeys] count in this workout of [programId]. */
    fun allowAnyway(programId: String, exerciseKeys: Collection<String>) {
        allowed = allowed + (programId to (allowed[programId].orEmpty() + exerciseKeys))
    }

    /** A class the switches leave with nothing to train counts as passed, and its page says so (Android: renderOverview). */
    fun switchedOff(program: TrainingProgram): Boolean {
        saves.count
        return !CustomDays.offProgram(program.id) && program.switchedOff(skillSwitches, equipment) && !progress.isProgramCompleted(program.id)
    }

    /** Whether a movement needs equipment the athlete switched off (Android: lacksEquipment). */
    fun lacksEquipment(movementId: String): Boolean = equipment.missing(catalog.movementEquipment[movementId].orEmpty()) != null

    /** Every movement's equipment tags, to count the exercises each switch leaves out. */
    val movementEquipment: Map<String, List<String>> get() = catalog.movementEquipment

    /** Developer inspection opens a class not reached yet, or behind a tier, read-only (Android: renderOverview's inspecting). */
    fun inspects(id: String): Boolean {
        val program = programById(id) ?: return false
        return inspectAllDays && !isCompleted(id) && (levelLocked(program.levelNumber) || !canStart(id))
    }

    // ---- The home-screen widget (Android: widget/NextClassWidget.kt NextClassState)

    /** Writes the widget's snapshot whenever what it shows changes (ui/WidgetCard.kt WidgetUpdates feeds it). */
    val widgetFeed = WidgetFeed(services.widget)

    /**
     * The next class as Today works it out, with the tier's lock, for the widget; every class done gives the last
     * class's lead and opens Today, and so does a class while the strength test waits (Android: NextClassState.card).
     */
    fun widgetCard(): NextClassCard {
        saves.count
        val moves = { exercise: TrainingExercise -> tiles.moves(exercise.movementId, exercise.name.resolve(), exercise.category, exercise.equipment) }
        val next = assigned() ?: return NextClassCard.allDone(written.lastOrNull(), moves)
        return NextClassCard.of(next, levelLocked(next.levelNumber), opens = !placementAsked(), moves = moves)
    }

    /** Everything the widget draws now, with [words] from Android's string files; read again on any change it shows. */
    fun widgetSnapshot(words: WidgetWords): WidgetSnapshot {
        val card = widgetCard()
        day
        val trained = LocalDays.trained(progress.sessionHistory(), zone)
        return WidgetSnapshot(theme, card, WidgetText.of(card, words), WidgetLinks.of(card.programId),
            WidgetSnapshot.flames(trained, now(), zone, card, words))
    }

    /** Where a tap on the widget asked to go, until the shell has gone there (Android: onNewIntent's NextClassWidget.opened). */
    var opening by mutableStateOf<WidgetLinks.Opening?>(null)

    /** Every finished class and marked day, newest first. */
    fun history(): List<WorkoutSession> {
        saves.count
        return progress.sessionHistory()
    }

    /** The streak now, with this week's days (Android: StreakDays.snapshot). */
    fun streak(): StreakSnapshot {
        saves.count
        day
        return LocalDays.snapshot(progress.sessionHistory(), now(), zone, firstWeekday)
    }

    /** Today in the phone's time zone, as History's calendar keys its days (yyyymmdd). */
    fun todayKey(): Int {
        day
        return HistoryCalendar.dayKey(now(), zone)
    }


    /** The athlete's skills: every ladder with each skill's rank, from trained classes only (Android: skillProgress). */
    fun skillProgress(): SkillProgress? {
        saves.count
        return skills?.progress(Scores.credits(progress.sessionHistory()))
    }

    /** Points on Skills: every class's, plus the ranks' (Android: pointsTotal.all). */
    fun points(): Int {
        val history = history()
        return Points.classes(history) + (skillProgress()?.let { Points.chevrons(it.statuses) } ?: 0)
    }

    /**
     * The athlete's points all time and this UTC month, as the leaderboard ranks them (Android: pointsTotal): this
     * month's are its classes' and the ranks reached since it began. Null without the skills, as Android publishes
     * nothing before its skill book is read.
     */
    fun pointsTotal(at: Long = now()): PointsTotal? {
        val book = skills ?: return null
        val history = progress.sessionHistory()
        val start = Points.monthStart(at)
        val (before, during) = history.partition { it.completedAtEpochMillis < start }
        val ranks = Points.chevrons(book.progress(Scores.credits(history)).statuses)
        val ranksBefore = if (during.isEmpty()) ranks else Points.chevrons(book.progress(Scores.credits(before)).statuses)
        return PointsTotal(Points.classes(history) + ranks, Points.classes(during) + (ranks - ranksBefore).coerceAtLeast(0), Points.month(at))
    }

    /**
     * The tier a skill waits for: one the program first teaches in a level the tier doesn't open stays locked until it
     * has a rank (Android: SkillsScreen.lockFor). Null when it is open.
     */
    fun lockFor(status: SkillStatus): Tier? =
        status.skill.expected?.level?.takeIf { status.level == SkillLevel.NONE && levelLocked(it) }?.let(LevelAccess::tierFor)

    /** A skill switched off from its rung, or whose movement needs equipment switched off: its medal greys. */
    fun skillOff(family: SkillFamily, status: SkillStatus): Boolean =
        skillSwitches.isRungOff(family.spec.id, status.skill.rung) || lacksEquipment(status.skill.id)

    // ---- Training › Library (Android: renderReadyWorkouts)

    /** Every ready workout, as written in workouts.json. */
    val readyWorkouts: List<TrainingProgram> get() = catalog.workouts

    /** The Library's focus chips after Any focus: the groups and skill families some ready workout has. */
    fun readyFocuses(): List<String> = ReadyLibrary.focuses(catalog.workouts)

    /** The ready workouts [filter] lets through, in their order (Android: renderReadyWorkouts' shown). */
    fun readyShown(filter: ReadyFilter): List<TrainingProgram> {
        saves.count
        return ReadyLibrary.shown(catalog.workouts, filter) { effortOf(it.id) }
    }

    // ---- My workouts (Android: renderMyWorkouts, heartButton, showListPicker, renderEditDay; LibraryRepository)

    /** Everything in My workouts. */
    fun libraryState(): LibraryState {
        saves.count
        return library.state()
    }

    /** The day's heart is filled: an own workout always, a program or ready day once saved. */
    fun isSaved(id: String): Boolean {
        saves.count
        return CustomDays.isCustom(id) || library.isSaved(id)
    }

    /** The lists Plus and Pro may see; Free keeps them, hidden, until Plus brings them back. */
    fun visibleLists(): List<WorkoutList> = if (tier.lists) libraryState().activeLists else emptyList()

    /** Null when one more saved or own day fits the tier; else the offer, or on Pro that it is full (Android: roomForAnother). */
    fun savedLimit(): Limit? =
        if (SavedLimit.canAdd(tier, libraryState().used)) null
        else if (tier == Tier.PRO) Limit.ProFull(lists = false) else Limit.Offer(Paywall.Saved(tier.savedDays))

    /** Null when one more list fits the tier; else the offer, or on Pro that it is full (Android: roomForAnotherList). */
    fun listLimit(): Limit? =
        if (SavedLimit.canAddList(tier, libraryState().activeLists.size)) null
        else if (tier == Tier.PRO) Limit.ProFull(lists = true) else Limit.Offer(Paywall.Lists(tier.workoutLists))

    /** Free's heart: saves [id] to Favorites, or takes it out of My workouts (Android: library.setSaved). */
    fun setSaved(id: String, saved: Boolean) {
        library.setSaved(id, saved, now())
        saves.bump()
        cloud.changed()
    }

    /** Plus and Pro's "Save to lists": [id] saved, in exactly [listIds]. */
    fun saveToLists(id: String, listIds: Set<String>) {
        val state = library.state()
        library.saveToLists(id, listIds.filterTo(HashSet()) { state.lists[it]?.deleted == false }, now())
        saves.bump()
        cloud.changed()
    }

    /** Why [name] can't name a list, or null; [except] is the list being renamed; [favorites] the default list's name. */
    fun listNameProblem(name: String, favorites: String, except: String? = null): WorkoutLists.NameProblem? =
        WorkoutLists.nameProblem(name, library.state(), favorites, except)

    fun createList(name: String): WorkoutList = library.createList(name, now()).also {
        saves.bump()
        cloud.changed()
    }

    fun renameList(id: String, name: String) {
        library.renameList(id, name, now())
        saves.bump()
        cloud.changed()
    }

    fun deleteList(id: String) {
        library.deleteList(id, now())
        saves.bump()
        cloud.changed()
    }

    /** One of the athlete's own workouts, while it exists. */
    fun customDay(id: String): CustomDay? {
        saves.count
        return library.customDay(id)
    }

    /** Every movement of the program, for the builder's picker (Android: ExerciseLibrary.from). */
    val exercises: ExerciseLibrary by lazy { ExerciseLibrary.from(catalog) }

    /** The own workout being built or edited, until it is saved or the builder is left (Android: draft). */
    var draft by mutableStateOf<CustomDay?>(null)

    /** "Create a workout": a new, empty own workout in the builder (Android: requestNewDay, after its checks). */
    fun newDraft(): CustomDay = CustomDay(CustomDays.newId(), "", emptyList(), now()).also { draft = it }

    /** "Edit workout": the own workout [id] in the builder. */
    fun editDraft(id: String): CustomDay? = library.customDay(id)?.also { draft = it }

    /**
     * "Save workout": the draft kept with its name trimmed, if it has a name and an exercise (Android: renderEditDay's
     * Save). Returns what is missing, or null once saved.
     */
    fun saveDraft(): DraftProblem? {
        val day = draft ?: return null
        return when {
            day.name.isBlank() -> DraftProblem.NAME
            day.exercises.isEmpty() -> DraftProblem.EXERCISE
            else -> {
                library.saveDay(day.copy(name = day.name.trim(), updatedAt = now()))
                draft = null
                saves.bump()
                cloud.changed()
                null
            }
        }
    }

    /**
     * "Delete workout": the own workout goes from My workouts and its lists; its history stays, and it is ended if in
     * progress (Android: renderOverview's Delete).
     */
    fun deleteCustom(id: String) {
        if (progress.activeWorkout()?.programId == id) training.abandon()
        library.deleteDay(id, now())
        saves.bump()
        cloud.changed()
    }

    /**
     * Settings' Start over (Android: confirmReset): every finished class, the history, points, ranks and exam results
     * go, with the class in progress; the strength test is asked again. My workouts, the theme and the purchases stay.
     */
    fun reset() {
        training.reset()
        progress.reset(now())
        settings.placementDone = false
        placed = false
        placementForm.clear()
        saves.bump()
        cloud.progressReset()
    }
}
