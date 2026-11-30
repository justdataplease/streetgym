package com.justdataplease.streetgym.ads

/** Only foreground use counts. A missed break never creates an ad backlog. */
class AdBreakClock(private var banked: Long = 0, val interval: Long = GAP_MS) {
    private var started: Long? = null
    fun resume(now: Long) { if (started == null) started = now }
    fun elapsed(now: Long) = banked + (started?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
    fun pause(now: Long): Long { banked = elapsed(now); started = null; return banked }
    fun due(now: Long) = elapsed(now) >= interval
    fun shown(now: Long) { banked = 0; if (started != null) started = now }

    companion object {
        /** At most one full-screen ad every ten minutes of use (the owner, 2026-11-30; five since 2026-10-30, ten before). */
        const val GAP_MS = 10 * 60_000L
    }
}

/**
 * When the full-screen ad may show: Free only, at a change of screen or tab, once the gap has passed, never inside a
 * class ([inClass]; the owner, 2026-11-30: the ad waits until the class is finished or left), never while a timer,
 * stopwatch or alarm runs, never over the paywall or the consent form, and only with ad consent. Never within
 * [AFTER_RESUME_MS] of the app opening or coming back, so the ad never greets an opening app.
 */
object AdBreakPolicy {
    const val AFTER_RESUME_MS = 10_000L

    /** A class left open this long no longer holds the full-screen ad back, so one never finished can't end the ads. */
    const val CLASS_HOLD_MS = 3 * 60 * 60_000L

    /** A class started at [startedAt] is under way at [now]: no full-screen ad inside it. */
    fun inClass(startedAt: Long?, now: Long): Boolean = startedAt != null && now - startedAt < CLASS_HOLD_MS

    fun mayShow(adFree: Boolean, due: Boolean, resumed: Boolean, timing: Boolean, covered: Boolean, consent: Boolean): Boolean =
        !adFree && due && resumed && !timing && !covered && consent

    /** Loads a minute before the gap ends, so an ad is ready at the next break. */
    fun mayLoad(adFree: Boolean, consent: Boolean, elapsed: Long, interval: Long = AdBreakClock.GAP_MS): Boolean =
        !adFree && consent && elapsed >= interval - 60_000L
}
