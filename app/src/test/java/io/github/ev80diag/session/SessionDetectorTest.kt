package io.github.ev80diag.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionDetectorTest {
    private val charge1228 = 1793273488_000L        // 2026-10-29 12:31:28 CET
    private val complete1251 = 1793274700_000L      // 12:51:40
    private val trip1149 = 1792748950_000L          // 2026-10-23 11:49:10

    @Test
    fun etStart_becomesDcCharge_afterAttempt() {
        val r = Run.fixture("et_terra54_start.log.gz")
        val started = r.eventsOf<SessionEvent.Started>().single().second as SessionEvent.Started
        assertEquals(SessionType.CHARGE_ATTEMPT, started.type)
        assertTrue(started.startMs < charge1228)
        assertEquals(started.startMs - 120_000, started.preRollFromMs)
        val changed = r.eventsOf<SessionEvent.TypeChanged>().single()
        assertEquals(SessionType.CHARGE_DC, (changed.second as SessionEvent.TypeChanged).type)
        assertTrue("changed at ${changed.first}", changed.first in charge1228 - 3_000..charge1228 + 3_000)
        assertTrue(r.eventsOf<SessionEvent.Ended>().isEmpty())
    }

    @Test
    fun etEnd_completes_andEndsAfter60s() {
        val r = Run.fixture("et_terra54_end.log.gz")
        val started = r.eventsOf<SessionEvent.Started>().single().second as SessionEvent.Started
        assertEquals(SessionType.CHARGE_DC, started.type)           // already charging when the fixture begins
        val complete = r.states.first { it.second.power == PowerState.CHARGE_COMPLETE }.first
        assertTrue("complete at $complete", complete in complete1251 - 3_000..complete1251 + 3_000)
        assertTrue(r.eventsOf<SessionEvent.Ended>().isEmpty())
        r.tick(complete + 30_000)
        assertTrue(r.eventsOf<SessionEvent.Ended>().isEmpty())
        r.tick(complete + 61_000)
        val ended = r.eventsOf<SessionEvent.Ended>().single().second as SessionEvent.Ended
        assertEquals(SessionOutcome.COMPLETE, ended.outcome)
        assertEquals(complete, ended.endMs)
    }

    @Test
    fun terra60lTrip_stoppedByBms_withInsulationFault_heldFor30s() {
        val r = Run.fixture("terra60l_trip.log.gz")             // ends 12 s after the stop
        assertTrue("still open at the end of the fixture", r.eventsOf<SessionEvent.Ended>().isEmpty())
        r.tick(trip1149 + 31_000)
        val ended = r.eventsOf<SessionEvent.Ended>().single()
        val e = ended.second as SessionEvent.Ended
        assertEquals(SessionOutcome.STOPPED_BY_BMS, e.outcome)
        assertTrue("ends at ${e.endMs}", e.endMs in trip1149..trip1149 + 5_000)
        // the event (and with it the raw log's stop) comes 30 s later, so the current cut is in the log
        assertTrue("closed at ${ended.first}", ended.first - e.endMs >= 30_000)
        assertTrue(r.insulationFaultAt.any { it in trip1149..trip1149 + 5_000 })
    }

    @Test
    fun bmsStop_thenChargingAgainWithinTheHold_isANewSession() {
        val r = Run()
        var t = 1_000_000L
        repeat(50) { r.feed(Run.bms("16", t)); t += 200 }
        r.feed(Run.bms("12", t)); val stop = t; t += 200
        repeat(50) { r.feed(Run.bms("16", t)); t += 200 }             // 10 s later it charges again
        val ended = r.eventsOf<SessionEvent.Ended>().single().second as SessionEvent.Ended
        assertEquals(SessionOutcome.STOPPED_BY_BMS, ended.outcome)
        assertEquals(stop, ended.endMs)
        assertEquals(2, r.eventsOf<SessionEvent.Started>().size)
    }

    @Test
    fun linkLost_closesAsRecordingLost_butKeepsAKnownEnd() {
        val r = Run()
        var t = 1_000_000L
        repeat(50) { r.feed(Run.bms("16", t)); t += 200 }
        val lost = r.detector.onLinkLost(t - 200).single() as SessionEvent.Ended
        assertEquals(SessionOutcome.LINK_LOST, lost.outcome)
        assertEquals(t - 200, lost.endMs)

        val r2 = Run()
        t = 1_000_000L
        repeat(50) { r2.feed(Run.bms("16", t)); t += 200 }
        r2.feed(Run.bms("12", t))
        assertEquals(SessionOutcome.STOPPED_BY_BMS, (r2.detector.finish(t + 1_000, linkLost = true).single() as SessionEvent.Ended).outcome)
        assertTrue(r2.detector.onLinkLost(t).isEmpty())
    }

    @Test
    fun shortGap_doesNotSplitSession() {
        val r = Run()
        for (i in 0 until 100) r.feed(Run.bms("16", 1_000_000L + i * 200L))
        for (i in 0 until 100) r.feed(Run.bms("16", 1_024_000L + i * 200L))   // after a 4 s gap
        assertEquals(1, r.eventsOf<SessionEvent.Started>().size)
        assertTrue(r.eventsOf<SessionEvent.Ended>().isEmpty())
    }

    @Test
    fun attemptWithoutCharge_isRecordedAsNoCharge() {
        val r = Run()
        for (i in 0 until 450) r.feed(Run.bms("06", 1_000_000L + i * 200L))       // 90 s awake while plugged
        val started = r.eventsOf<SessionEvent.Started>().single().second as SessionEvent.Started
        assertEquals(SessionType.CHARGE_ATTEMPT, started.type)
        var t = r.lastTs
        while (t < r.lastTs + 140_000 && r.eventsOf<SessionEvent.Ended>().isEmpty()) { t += 5_000; r.tick(t) }
        val ended = r.eventsOf<SessionEvent.Ended>().single().second as SessionEvent.Ended
        assertEquals(SessionOutcome.NO_CHARGE, ended.outcome)
    }

    @Test
    fun drive_startsWhenReady_and_endsAfterIdle() {
        val r = Run.fixture("lx_state_changes.log.gz")
        val s = r.eventsOf<SessionEvent.Started>().single().second as SessionEvent.Started
        assertEquals(SessionType.DRIVE, s.type)
        assertTrue(r.eventsOf<SessionEvent.Ended>().isEmpty())     // READY ended only 50 s before the log ends
        r.tick(r.lastTs + 200_000)
        assertEquals(SessionOutcome.ENDED, (r.eventsOf<SessionEvent.Ended>().single().second as SessionEvent.Ended).outcome)
    }

    @Test
    fun acCharge_readyInParkAroundPauses_isOneSession() {
        // AC prep and both pauses show READY with gear P (drive side awake, contactors closed, DC link 344 V)
        val r = Run.fixture("ac_charge_pauses.log.gz")
        val started = r.eventsOf<SessionEvent.Started>().map { (it.second as SessionEvent.Started).type }
        assertEquals(listOf(SessionType.CHARGE_AC), started)
        assertTrue(r.eventsOf<SessionEvent.Ended>().isEmpty())     // last pause began 35 s before the log ends
        r.tick(r.lastTs + 61_000)
        val ended = r.eventsOf<SessionEvent.Ended>().single().second as SessionEvent.Ended
        assertEquals(SessionOutcome.ENDED, ended.outcome)
        assertTrue("ended at ${ended.endMs}", ended.endMs in 1789056788_000L..1789056790_000L)   // 0x15 left at +473.5 s
    }

    @Test
    fun drive_startsWhenGearLeavesPark_backdatedToReady() {
        val r = Run.fixture("lx_state_changes.log.gz")
        val readyAt = r.states.first { it.second.power == PowerState.READY }.first
        val firstGear = r.states.first { it.second.power == PowerState.READY && it.second.gear != 'P' }.first
        val (at, ev) = r.eventsOf<SessionEvent.Started>().single()
        assertEquals(firstGear, at)
        assertEquals(readyAt, (ev as SessionEvent.Started).startMs)
    }

    @Test
    fun readyInPark_withoutDriving_startsNothing() {
        val r = Run()
        for (i in 0 until 300) r.feedAll(Run.readyInPark(1_000_000L + i * 100L))     // 30 s READY, gear P
        assertTrue(r.eventsOf<SessionEvent.Started>().isEmpty())
    }

    @Test
    fun finish_closesOpenSession() {
        val r = Run.fixture("et_terra54_end.log.gz")
        val ev = r.detector.finish(r.lastTs)
        assertEquals(1, ev.size)
        assertTrue(ev[0] is SessionEvent.Ended)
    }

    private val t0 = 2_000_000L

    @Test
    fun readyInPark_2min_startsHvOn_backdated() {
        val r = Run()
        r.feedFor(t0, 130, Run::readyInPark)
        val (at, ev) = r.eventsOf<SessionEvent.Started>().single()
        ev as SessionEvent.Started
        assertEquals(SessionType.HV_ON, ev.type)
        assertEquals(t0, ev.startMs)
        assertTrue("started at $at", at >= t0 + 120_000)
    }

    @Test
    fun shortReadyInPark_noSession() {
        val r = Run()
        val t = r.feedFor(t0, 90, Run::readyInPark)
        r.feedFor(t, 60, Run::ignitionOn)
        assertTrue(r.eventsOf<SessionEvent.Started>().isEmpty())
    }

    @Test
    fun attemptStoppedByBms_keepsThatOutcome_onStopAndOnDriveOff() {
        fun attemptThenStop(): Pair<SessionDetector, Long> {
            val d = SessionDetector()
            var t = 1_000_000L
            while (t <= 1_007_000L) { d.onState(VanState(PowerState.PLUGGED, 'P', t), t); t += 1_000 }
            d.onState(VanState(PowerState.STOPPED_BY_BMS, 'P', t), t)
            return d to t
        }
        val (a, stop) = attemptThenStop()
        assertEquals(SessionOutcome.STOPPED_BY_BMS, (a.finish(stop + 5_000).single() as SessionEvent.Ended).outcome)
        val (b, stop2) = attemptThenStop()
        val ended = b.onState(VanState(PowerState.READY, 'D', stop2 + 5_000), stop2 + 5_000).filterIsInstance<SessionEvent.Ended>().single()
        assertEquals(SessionOutcome.STOPPED_BY_BMS, ended.outcome)
        assertEquals(stop2, ended.endMs)
    }

    @Test
    fun hvOn_bmsStop_endsAsEnded_notStoppedByBms() {
        val d = SessionDetector()
        var t = 1_000_000L
        while (t <= 1_000_000L + 121_000) { d.onState(VanState(PowerState.READY, 'P', t), t); t += 1_000 }
        d.onState(VanState(PowerState.STOPPED_BY_BMS, 'P', t), t)
        val ended = (t + 1_000..t + 61_000 step 1_000).flatMap { d.onState(VanState(PowerState.STOPPED_BY_BMS, 'P', it), it) }
            .filterIsInstance<SessionEvent.Ended>().single()
        assertEquals(SessionOutcome.ENDED, ended.outcome)
    }

    @Test
    fun hvOn_thenDrive_becomesDrive() {
        val r = Run()
        val t = r.feedFor(t0, 130, Run::readyInPark)
        r.feedFor(t, 10, Run::readyDriving)
        assertEquals(1, r.eventsOf<SessionEvent.Started>().size)
        assertEquals(SessionType.DRIVE, (r.eventsOf<SessionEvent.TypeChanged>().single().second as SessionEvent.TypeChanged).type)
        assertTrue(r.eventsOf<SessionEvent.Ended>().isEmpty())
    }

    @Test
    fun hvOn_endsAfter60sNotReady() {
        val r = Run()
        val t = r.feedFor(t0, 130, Run::readyInPark)
        r.feedFor(t, 61, Run::ignitionOn)
        val ended = r.eventsOf<SessionEvent.Ended>().single().second as SessionEvent.Ended
        assertEquals(SessionOutcome.ENDED, ended.outcome)
        assertTrue("ended at ${ended.endMs}", ended.endMs in t - 500..t + 500)
    }

    @Test
    fun hvOn_thenAcCharge_becomesCharge() {
        val r = Run()
        val t = r.feedFor(t0, 130, Run::readyInPark)
        for (i in 0 until 10) r.feed(Run.bms("15", t + i * 200L))
        assertEquals(SessionType.CHARGE_AC, (r.eventsOf<SessionEvent.TypeChanged>().single().second as SessionEvent.TypeChanged).type)
        assertEquals(1, r.eventsOf<SessionEvent.Started>().size)
    }

    @Test
    fun hvOn_thenPlugged_becomesAttempt() {
        val r = Run()
        val t = r.feedFor(t0, 130, Run::readyInPark)
        for (i in 0 until 100) r.feed(Run.bms("06", t + i * 200L))       // 20 s of BMS only
        assertEquals(SessionType.CHARGE_ATTEMPT, (r.eventsOf<SessionEvent.TypeChanged>().single().second as SessionEvent.TypeChanged).type)
    }

    @Test
    fun acPauseInsideCharge_noHvOn() {
        val r = Run()
        var t = t0
        for (i in 0 until 100) r.feed(Run.bms("15", t + i * 200L)); t += 20_000
        t = r.feedFor(t, 100, Run::readyInPark)                     // 100 s pause: READY in P, no 0x200
        for (i in 0 until 100) r.feed(Run.bms("15", t + i * 200L))   // charging resumes
        assertTrue(r.eventsOf<SessionEvent.Started>().none { (it.second as SessionEvent.Started).type == SessionType.HV_ON })
    }

    /** Key-off as the live pipeline sees it: the frames stop and a tick arrives every second. */
    private fun Run.silenceWithTicks(from: Long, seconds: Int) { for (k in 1..seconds) tick(from + k * 1000L) }

    private fun readyInParkWithBms(ts: Long) = Run.readyInPark(ts) + Run.bms("0D", ts)

    @Test fun hvOn_keyOff_endsAsHvOn_notAsAttempt() {
        val r = Run()
        val t = r.feedFor(t0, 130, ::readyInParkWithBms)
        r.silenceWithTicks(t, 200)
        assertTrue("no type change at key-off: ${r.eventsOf<SessionEvent.TypeChanged>()}", r.eventsOf<SessionEvent.TypeChanged>().isEmpty())
        val ended = r.eventsOf<SessionEvent.Ended>().single().second as SessionEvent.Ended
        assertEquals(SessionOutcome.ENDED, ended.outcome)
    }

    @Test fun drive_keyOff_startsNoPhantomAttempt() {
        val r = Run()
        val t = r.feedFor(t0, 30, { ts -> Run.readyDriving(ts) + Run.bms("0D", ts) })
        r.silenceWithTicks(t, 200)
        assertEquals(listOf(SessionType.DRIVE), r.eventsOf<SessionEvent.Started>().map { (it.second as SessionEvent.Started).type })
    }

    @Test fun bmsAloneAfterKeyOff_isStillPlugged() {
        // the AC plug-in case: drive side goes quiet, the BMS keeps talking
        val r = Run()
        val t = r.feedFor(t0, 10, { ts -> Run.ignitionOn(ts) + Run.bms("0D", ts) })
        for (i in 0 until 100) r.feed(Run.bms("06", t + i * 200L))
        assertEquals(SessionType.CHARGE_ATTEMPT, (r.eventsOf<SessionEvent.Started>().single().second as SessionEvent.Started).type)
    }
}
