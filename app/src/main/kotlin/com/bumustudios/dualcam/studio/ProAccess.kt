package com.bumustudios.dualcam.studio

import android.content.Context
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.billing.ProFeature
import com.bumustudios.dualcam.billing.ProGate
import com.bumustudios.dualcam.data.Prefs
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted

/**
 * The only place Studio and Reaction touch billing (see docs/COORD.md): a small seam so tests can replace it. The default
 * goes through [ProGate] with [ProFeature.STUDIO] / [ProFeature.REACTION]; the fdroid flavour owns Pro.
 */
interface ProAccess {
    /** Pro is owned (or the build unlocks everything). */
    val isPro: StateFlow<Boolean>
    /** Saves with a Pro feature left without Pro (a lifetime count, no clock). */
    fun freeSavesLeft(): Int
    /** Counts one free Pro save; called once the file is saved. */
    fun useFreeSave()
    /** Opens the Duovue Pro screen (one tap = one sheet; closing it comes back to the same state). */
    fun openPro(context: Context)

    /** What a save with [feature] may do right now. */
    fun decide(feature: ProFeature): Decision = when {
        isPro.value -> Decision.ALLOWED
        freeSavesLeft() > 0 -> Decision.FREE_SAVE
        else -> Decision.BLOCKED
    }

    enum class Decision { ALLOWED, FREE_SAVE, BLOCKED }

    companion object {
        const val FREE_PRO_SAVES = ProGate.FREE_PRO_SAVES

        /** Tests replace this. */
        @Volatile var override: ProAccess? = null

        @Volatile private var default: ProAccess? = null

        fun get(context: Context): ProAccess = override ?: default ?: synchronized(this) {
            default ?: DefaultProAccess(context.applicationContext).also { default = it }
        }
    }
}

/** Backed by the lead's seams: [Pro] for the entitlement (always owned in the fdroid flavour), [ProGate] and the free-save counter in [Prefs]. */
private class DefaultProAccess(private val app: Context) : ProAccess {
    override val isPro: StateFlow<Boolean> = Pro.get(app).state.map { it.owned }
        .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), SharingStarted.Eagerly, Pro.get(app).state.value.owned)

    override fun freeSavesLeft(): Int = ProGate.freeLeft(Prefs.get(app).freeProSavesUsed.value)
    override fun useFreeSave() = Prefs.get(app).useFreeProSave()
    override fun openPro(context: Context) = context.startActivity(ProHostActivity.intent(context))
    override fun decide(feature: ProFeature): ProAccess.Decision =
        when (val d = ProGate.decide(Pro.get(app).state.value.owned, Prefs.get(app).freeProSavesUsed.value, setOf(feature))) {
            is ProGate.Decision.Allowed -> if (d.consumesFreeSave) ProAccess.Decision.FREE_SAVE else ProAccess.Decision.ALLOWED
            is ProGate.Decision.Blocked -> ProAccess.Decision.BLOCKED
        }
}
