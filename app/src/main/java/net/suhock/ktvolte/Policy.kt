package net.suhock.ktvolte

/** The fixed, known-good KT configuration and the pure decision logic (unit tested, no Android). */
object Kt {
    const val MCC = "450"
    const val MNC = "08"
    const val KEY_VOLTE = "carrier_volte_available_bool"
    const val KEY_UA = "ims.ims_user_agent_string"

    /** #MODEL# and #BUILD# stay literal: Android's IMS stack expands them. */
    const val UA = "TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD"

    /** The complete override set, written in one overrideConfig call. */
    val OVERRIDES: Map<String, Any> = linkedMapOf(KEY_VOLTE to true, KEY_UA to UA)

    fun isKt(mcc: String?, mnc: String?) = mcc == MCC && mnc == MNC
}

/** What the app can read about one active subscription without any privilege beyond READ_PHONE_STATE. */
data class Sub(
    val subId: Int,
    val slot: Int,
    val mcc: String?,
    val mnc: String?,
    val embedded: Boolean = false,
    /** Carrier config loaded for an identified carrier (KEY_CARRIER_CONFIG_APPLIED_BOOL). */
    val loaded: Boolean = true,
    val volte: Boolean? = null,
    val ua: String? = null,
    val inCall: Boolean = false,
) {
    val isKt get() = Kt.isKt(mcc, mnc)
    val volteOk get() = volte == true
    val uaOk get() = ua == Kt.UA
    val applied get() = volteOk && uaOk

    /** A non-KT SIM in a slot still carrying our override (overrides are per slot, not per SIM). */
    val stale get() = !isKt && loaded && uaOk
}

enum class Action { NONE, WAIT, FIX, REFRESH }

data class Plan(
    val action: Action,
    val apply: List<Int> = emptyList(),
    val clear: List<Int> = emptyList(),
    val why: String = "",
)

object Policy {
    /**
     * Decides what to do for the current telephony state.
     * [force] is a user request (Apply now) and ignores the automatic-restoration switch.
     * [lastAdbMs]/[keyTimeoutMs] keep the ADB pairing from expiring (adb_allowed_connection_time).
     */
    fun plan(
        subs: List<Sub>,
        auto: Boolean,
        force: Boolean,
        paired: Boolean,
        now: Long,
        lastAdbMs: Long,
        keyTimeoutMs: Long,
    ): Plan {
        if (!auto && !force) return Plan(Action.NONE, why = "automatic restoration disabled")
        if (subs.isEmpty()) return Plan(Action.WAIT, why = "no active subscription yet")
        if (subs.any {
                !it.loaded && (it.isKt || it.uaOk)
            }
        ) {
            return Plan(Action.WAIT, why = "carrier config not loaded yet")
        }
        val apply = subs.filter { it.isKt && (force || !it.applied) }.map { it.subId }
        val clear = subs.filter { it.stale }.map { it.subId }
        if (apply.isNotEmpty() || clear.isNotEmpty()) {
            if (subs.any { it.inCall }) return Plan(Action.WAIT, why = "call in progress")
            return Plan(
                Action.FIX,
                apply,
                clear,
                if (apply.isEmpty()) "stale override on non-KT SIM" else "override missing",
            )
        }
        if (subs.none { it.isKt }) return Plan(Action.NONE, why = "no KT subscription")
        if (paired && keyTimeoutMs > 0 &&
            now - lastAdbMs > keyTimeoutMs / 2
        ) {
            return Plan(Action.REFRESH, why = "keep ADB pairing alive")
        }
        return Plan(Action.NONE, why = "overrides in place")
    }
}

/** The one-line state the screen and the Quick Settings tile lead with. */
enum class Headline {
    NO_PERMISSION,
    NO_KT,
    NOT_NEEDED,
    READY,
    APPLIED,
    APPLYING,
    SETUP_NEEDED,
    AUTO_OFF,
    NO_WIFI,
    UNTRUSTED_WIFI,
    NOT_APPLIED,
}

/** How the status card looks: working, good news (the app is not needed), needs the user, or none of these. */
enum class Tone { GOOD, NOTICE, ATTENTION, NEUTRAL }

/** What the phone does with KT's own configuration, recorded before the app's first write after a boot. */
enum class Native { UNKNOWN, VOLTE_OFF, NEEDS_UA, HAS_ALL }

object Status {
    /**
     * [subs] is null without the phone permission. [imsRegistered] is null when not checked since boot.
     * [untrustedHere] is true when the current Wi-Fi refused wireless debugging.
     */
    fun headline(
        subs: List<Sub>?,
        setupDone: Boolean,
        auto: Boolean,
        busy: Boolean,
        onWifi: Boolean,
        untrustedHere: Boolean,
        imsRegistered: Boolean?,
        native: Native,
    ): Headline {
        val kt = subs?.filter { it.isKt } ?: return Headline.NO_PERMISSION
        return when {
            kt.isEmpty() -> Headline.NO_KT
            native == Native.HAS_ALL -> Headline.NOT_NEEDED
            kt.all { it.applied } -> if (imsRegistered == true) Headline.READY else Headline.APPLIED
            busy -> Headline.APPLYING
            !setupDone -> Headline.SETUP_NEEDED
            !auto -> Headline.AUTO_OFF
            !onWifi -> Headline.NO_WIFI
            untrustedHere -> Headline.UNTRUSTED_WIFI
            else -> Headline.NOT_APPLIED
        }
    }

    fun tone(headline: Headline): Tone = when (headline) {
        Headline.READY -> Tone.GOOD

        Headline.NOT_NEEDED -> Tone.NOTICE

        Headline.NO_PERMISSION, Headline.NO_KT, Headline.AUTO_OFF, Headline.UNTRUSTED_WIFI -> Tone.ATTENTION

        Headline.APPLIED, Headline.APPLYING, Headline.SETUP_NEEDED, Headline.NO_WIFI, Headline.NOT_APPLIED ->
            Tone.NEUTRAL
    }

    /** False when Apply now could not work, or when the phone does not need it. */
    fun canApply(headline: Headline): Boolean =
        headline !in setOf(Headline.NO_PERMISSION, Headline.NO_KT, Headline.SETUP_NEEDED, Headline.NOT_NEEDED)

    /** True when Apply now is the thing to do next, rather than an optional extra. */
    fun applyIsNext(headline: Headline): Boolean =
        headline in setOf(Headline.AUTO_OFF, Headline.UNTRUSTED_WIFI, Headline.NOT_APPLIED)

    /** True when the settings are in place, so that applying them would only repeat it. */
    fun alreadyApplied(headline: Headline): Boolean = headline in setOf(Headline.READY, Headline.APPLIED)

    /** Classifies KT's own values (no override of this app in place yet). */
    fun native(kt: List<Sub>): Native = when {
        kt.isEmpty() -> Native.UNKNOWN
        kt.all { it.applied } -> Native.HAS_ALL
        kt.all { it.volteOk } -> Native.NEEDS_UA
        else -> Native.VOLTE_OFF
    }
}

/** Bounded exponential backoff: 30 s, 1 min, 2 min, ... capped at 1 h, at most 30 tries (about a day). */
object Retry {
    const val BASE_MS = 30_000L
    const val CAP_MS = 3_600_000L
    const val MAX_ATTEMPTS = 30

    fun delayMs(attempt: Int): Long? = when {
        attempt < 0 -> BASE_MS
        attempt >= MAX_ATTEMPTS -> null
        else -> minOf(CAP_MS, BASE_MS shl minOf(attempt, 20))
    }
}

object Parse {
    /** Collects `INSTRUMENTATION_RESULT: key=value` lines printed by `am instrument -w`. */
    fun instrumentResults(output: String): Map<String, String> = output.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("INSTRUMENTATION_RESULT: ") }
        .map { it.removePrefix("INSTRUMENTATION_RESULT: ") }
        .filter { '=' in it }
        .associate { it.substringBefore('=') to it.substringAfter('=') }

    /** The pairing notification accepts "CODE" or "PORT CODE" (port from the pairing dialog). */
    fun pairingInput(text: String): Pair<Int?, String>? {
        val parts = text.trim().split(Regex("[\\s:]+")).filter { it.isNotEmpty() }
        val code = parts.lastOrNull()?.takeIf { it.length == 6 && it.all(Char::isDigit) } ?: return null
        val port = if (parts.size >=
            2
        ) {
            parts[parts.size - 2].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        } else {
            null
        }
        return port to code
    }

    fun ids(csv: String?): List<Int> = csv.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }
}
