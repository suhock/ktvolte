package net.suhock.ktvolte

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigTest {
    @Test fun overridesAreExactlyTheTwoConfirmedValues() {
        assertEquals(
            mapOf(
                "carrier_volte_available_bool" to true,
                "ims.ims_user_agent_string" to "TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD",
            ),
            Kt.OVERRIDES,
        )
    }

    @Test fun userAgentKeepsTokensLiteral() {
        assertTrue("#MODEL#" in Kt.UA && "#BUILD#" in Kt.UA)
        assertFalse("Pixel" in Kt.UA)
    }

    @Test fun keysMatchFrameworkNames() {
        // CarrierConfigManager.KEY_CARRIER_VOLTE_AVAILABLE_BOOL and CarrierConfigManager.Ims.KEY_IMS_USER_AGENT_STRING
        assertEquals("carrier_volte_available_bool", Kt.KEY_VOLTE)
        assertEquals("ims.ims_user_agent_string", Kt.KEY_UA)
    }
}

class KtMatchTest {
    @Test fun matchesKt() = assertTrue(Kt.isKt("450", "08"))

    @Test fun rejectsOtherKoreanCarriers() {
        assertFalse(Kt.isKt("450", "05")) // SKT
        assertFalse(Kt.isKt("450", "06")) // LG U+
        assertFalse(Kt.isKt("450", "8"))
        assertFalse(Kt.isKt("451", "08"))
        assertFalse(Kt.isKt(null, null))
    }

    @Test fun picksOnlyKtSubscriptionsIncludingEsim() {
        val subs = listOf(sub(1, slot = 0, mnc = "05"), sub(2, slot = 1, embedded = true))
        val plan = plan(subs)
        assertEquals(Action.FIX, plan.action)
        assertEquals(listOf(2), plan.apply)
    }

    @Test fun dualKtAppliesToBoth() =
        assertEquals(listOf(1, 2), plan(listOf(sub(1, slot = 0), sub(2, slot = 1, embedded = true))).apply)
}

class RestorationDecisionTest {
    private val applied = sub(1, volte = true, ua = Kt.UA)

    @Test fun nothingWhenApplied() = assertEquals(Action.NONE, plan(listOf(applied)).action)

    @Test fun fixWhenVolteMissing() = assertEquals(listOf(1), plan(listOf(applied.copy(volte = false))).apply)

    @Test fun fixWhenUaMissing() = assertEquals(listOf(1), plan(listOf(applied.copy(ua = "stock"))).apply)

    @Test fun noWriteWhenAlreadyApplied() = assertTrue(plan(listOf(applied, sub(2, mnc = "05"))).apply.isEmpty())

    @Test fun waitWithoutSubscriptions() = assertEquals(Action.WAIT, plan(emptyList()).action)

    @Test fun waitUntilKtConfigLoaded() = assertEquals(Action.WAIT, plan(listOf(sub(1, loaded = false))).action)

    @Test fun unloadedForeignSimDoesNotBlock() =
        assertEquals(Action.FIX, plan(listOf(sub(1), sub(2, mnc = "05", loaded = false))).action)

    @Test fun noKtNothingToDo() = assertEquals(Action.NONE, plan(listOf(sub(1, mnc = "05"))).action)

    @Test fun neverInterruptsCall() = assertEquals(Action.WAIT, plan(listOf(sub(1, inCall = true))).action)

    @Test fun callOnOtherSimAlsoWaits() =
        assertEquals(Action.WAIT, plan(listOf(sub(1), sub(2, mnc = "05", inCall = true))).action)

    @Test fun disabledAutoDoesNothing() = assertEquals(Action.NONE, plan(listOf(sub(1)), auto = false).action)

    @Test fun applyNowOverridesDisabledAuto() =
        assertEquals(Action.FIX, plan(listOf(sub(1)), auto = false, force = true).action)

    @Test fun applyNowRewritesEvenIfPresent() = assertEquals(listOf(1), plan(listOf(applied), force = true).apply)

    @Test fun staleOverrideOnSwappedSimIsCleared() {
        val p = plan(listOf(sub(5, mnc = "05", volte = true, ua = Kt.UA)))
        assertEquals(Action.FIX, p.action)
        assertEquals(listOf(5), p.clear)
        assertTrue(p.apply.isEmpty())
    }

    @Test fun refreshKeyBeforeAdbAuthorizationExpires() {
        val week = 604_800_000L
        assertEquals(Action.REFRESH, plan(listOf(applied), now = week, lastAdb = 0, timeout = week).action)
        assertEquals(Action.NONE, plan(listOf(applied), now = week, lastAdb = week - 1000, timeout = week).action)
        // Timeout disabled ("Disable adb authorization timeout").
        assertEquals(Action.NONE, plan(listOf(applied), now = week, lastAdb = 0, timeout = 0).action)
        assertEquals(Action.NONE, plan(listOf(applied), now = week, lastAdb = 0, timeout = week, paired = false).action)
    }
}

class RetryTest {
    @Test fun exponential() = assertEquals(
        listOf(30_000L, 60_000L, 120_000L, 240_000L),
        (0..3).map {
            Retry.delayMs(it)
        },
    )

    @Test fun capped() = assertEquals(Retry.CAP_MS, Retry.delayMs(20))

    @Test fun noOverflow() = assertEquals(Retry.CAP_MS, Retry.delayMs(Retry.MAX_ATTEMPTS - 1))

    @Test fun bounded() = assertNull(Retry.delayMs(Retry.MAX_ATTEMPTS))

    @Test fun totalWaitAboutADay() {
        val total = (0 until Retry.MAX_ATTEMPTS).sumOf { Retry.delayMs(it)!! }
        assertTrue(total in 20 * 3_600_000L..30 * 3_600_000L)
    }
}

class ParseTest {
    @Test fun instrumentResults() {
        val out = """
            INSTRUMENTATION_RESULT: applied=3
            INSTRUMENTATION_RESULT: ims.3=registered
            INSTRUMENTATION_RESULT: result=ok
            INSTRUMENTATION_RESULT: error=java.lang.SecurityException: a=b
            INSTRUMENTATION_CODE: -1
        """.trimIndent()
        val r = Parse.instrumentResults(out)
        assertEquals("ok", r["result"])
        assertEquals("registered", r["ims.3"])
        assertEquals("java.lang.SecurityException: a=b", r["error"])
        assertEquals(4, r.size)
    }

    @Test fun instrumentFailureHasNoResult() =
        assertNull(Parse.instrumentResults("INSTRUMENTATION_FAILED: net.suhock.ktvolte/.Broker")["result"])

    @Test fun pairingCodeOnly() = assertEquals(null to "123456", Parse.pairingInput(" 123456 "))

    @Test fun pairingPortAndCode() = assertEquals(37123 to "654321", Parse.pairingInput("37123 654321"))

    @Test fun pairingHostPortAndCode() = assertEquals(37123 to "654321", Parse.pairingInput("192.168.0.5:37123 654321"))

    @Test fun pairingRejectsGarbage() {
        assertNull(Parse.pairingInput("12345"))
        assertNull(Parse.pairingInput("abc123"))
        assertNull(Parse.pairingInput("99999999 123456"))
        assertNull(Parse.pairingInput(""))
    }

    @Test fun ids() {
        assertEquals(listOf(3, 4), Parse.ids("3,4"))
        assertEquals(emptyList<Int>(), Parse.ids(""))
        assertEquals(emptyList<Int>(), Parse.ids(null))
    }
}

private fun sub(
    id: Int,
    slot: Int = 0,
    mnc: String = "08",
    embedded: Boolean = false,
    loaded: Boolean = true,
    volte: Boolean? = false,
    ua: String? = "",
    inCall: Boolean = false,
) = Sub(id, slot, "450", mnc, embedded, loaded, volte, ua, inCall)

private fun plan(
    subs: List<Sub>,
    auto: Boolean = true,
    force: Boolean = false,
    paired: Boolean = true,
    now: Long = 1_000L,
    lastAdb: Long = 1_000L,
    timeout: Long = 604_800_000L,
) = Policy.plan(subs, auto, force, paired, now, lastAdb, timeout)

class StatusTest {
    private val kt = Sub(1, 0, "450", "08")
    private val applied = kt.copy(volte = true, ua = Kt.UA)

    private fun headline(
        subs: List<Sub>? = listOf(kt),
        setupDone: Boolean = true,
        auto: Boolean = true,
        busy: Boolean = false,
        onWifi: Boolean = true,
        untrustedHere: Boolean = false,
        ims: Boolean? = null,
        native: Native = Native.VOLTE_OFF,
    ) = Status.headline(subs, setupDone, auto, busy, onWifi, untrustedHere, ims, native)

    @Test fun noPermission() = assertEquals(Headline.NO_PERMISSION, headline(subs = null))

    @Test fun noKt() = assertEquals(Headline.NO_KT, headline(subs = listOf(kt.copy(mnc = "05"))))

    @Test fun readyOnlyWhenImsRegistered() {
        assertEquals(Headline.READY, headline(subs = listOf(applied), ims = true))
        assertEquals(Headline.APPLIED, headline(subs = listOf(applied), ims = false))
        assertEquals(Headline.APPLIED, headline(subs = listOf(applied), ims = null))
    }

    @Test fun nativeConfigMakesAppUnneeded() =
        assertEquals(Headline.NOT_NEEDED, headline(subs = listOf(applied), native = Native.HAS_ALL))

    @Test fun appliedWinsOverMissingSetup() =
        assertEquals(Headline.APPLIED, headline(subs = listOf(applied), setupDone = false))

    @Test fun reasonsInOrder() {
        assertEquals(Headline.APPLYING, headline(busy = true, setupDone = false))
        assertEquals(Headline.SETUP_NEEDED, headline(setupDone = false, auto = false))
        assertEquals(Headline.AUTO_OFF, headline(auto = false, onWifi = false))
        assertEquals(Headline.NO_WIFI, headline(onWifi = false, untrustedHere = true))
        assertEquals(Headline.UNTRUSTED_WIFI, headline(untrustedHere = true))
        assertEquals(Headline.NOT_APPLIED, headline())
    }

    @Test fun yellowOnlyWhenTheUserHasToAct() {
        val yellow = Headline.entries.filter { Status.tone(it) == Tone.ATTENTION }
        assertEquals(
            listOf(Headline.NO_PERMISSION, Headline.NO_KT, Headline.AUTO_OFF, Headline.UNTRUSTED_WIFI),
            yellow,
        )
    }

    @Test fun readyAndNotNeededLookDifferent() {
        assertEquals(listOf(Headline.READY), Headline.entries.filter { Status.tone(it) == Tone.GOOD })
        assertEquals(listOf(Headline.NOT_NEEDED), Headline.entries.filter { Status.tone(it) == Tone.NOTICE })
    }

    @Test fun applyIsProminentOnlyWhenTheSettingsAreMissing() {
        assertEquals(
            listOf(Headline.AUTO_OFF, Headline.UNTRUSTED_WIFI, Headline.NOT_APPLIED),
            Headline.entries.filter { Status.applyIsNext(it) },
        )
    }

    @Test fun applyIsHiddenWhenItCannotWorkOrIsNotNeeded() {
        assertEquals(
            listOf(Headline.NO_PERMISSION, Headline.NO_KT, Headline.NOT_NEEDED, Headline.SETUP_NEEDED),
            Headline.entries.filterNot { Status.canApply(it) },
        )
    }

    @Test fun applyIsARepeatOnceTheSettingsAreInPlace() {
        assertEquals(listOf(Headline.READY, Headline.APPLIED), Headline.entries.filter { Status.alreadyApplied(it) })
    }

    @Test fun nativeClassification() {
        assertEquals(Native.UNKNOWN, Status.native(emptyList()))
        assertEquals(Native.VOLTE_OFF, Status.native(listOf(kt.copy(volte = false))))
        assertEquals(Native.NEEDS_UA, Status.native(listOf(kt.copy(volte = true, ua = "stock"))))
        assertEquals(Native.HAS_ALL, Status.native(listOf(applied)))
    }
}
