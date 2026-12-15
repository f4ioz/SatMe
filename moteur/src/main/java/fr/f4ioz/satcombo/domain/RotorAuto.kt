package fr.f4ioz.satcombo.domain

/**
 * « Connecter le rotor automatiquement quand je sélectionne un passage / un satellite » (Réglages › Poste et rotor).
 * Only the CONNECTION is automatic: nothing here moves, parks or disconnects the mast, and the pointing guards
 * (limits, parking, deadband) are untouched. Pure: the station gives the facts, this says whether to try once.
 */
object RotorAuto {

    enum class Decision {
        /** Open the mast, once. */
        CONNECTER,
        /** The box is unticked. */
        CASE_DECOCHEE,
        /** No mast set up (no simulated one, no rotctld host, no remembered port). */
        NON_CONFIGURE,
        /** Already connected: left as it is. */
        DEJA_CONNECTE,
        /** A connection is already under way (by hand, at start or from a previous selection). */
        EN_COURS,
        /** The last automatic try failed a moment ago: no loop of retries, the hand button stays. */
        PAUSE,
    }

    /** After a failed automatic try, the next one waits at least this long (ms). */
    const val PAUSE_APRES_ECHEC_MS = 60_000L

    fun decide(caseCochee: Boolean, configure: Boolean, connecte: Boolean, enCours: Boolean,
               dernierEchecMs: Long, maintenantMs: Long): Decision = when {
        !caseCochee -> Decision.CASE_DECOCHEE
        connecte -> Decision.DEJA_CONNECTE
        !configure -> Decision.NON_CONFIGURE
        enCours -> Decision.EN_COURS
        dernierEchecMs > 0L && maintenantMs - dernierEchecMs in 0 until PAUSE_APRES_ECHEC_MS -> Decision.PAUSE
        else -> Decision.CONNECTER
    }
}
