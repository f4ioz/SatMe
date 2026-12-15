package fr.f4ioz.satcombo.pc

/**
 * The FT4/FT8 list starts afresh when the operator changes satellite: the decodes of the satellite left are not shown
 * with those of the new one. [depuis] gives the first slot (UTC ms) to keep; 0 until a change was seen.
 */
class ListeFt8Satellite {
    private var vu = false
    private var sat: Int? = null
    private var depuisMs = 0L

    @Synchronized
    fun depuis(satellite: Int?, maintenant: Long): Long {
        if (!vu) { vu = true; sat = satellite }
        else if (satellite != sat) { sat = satellite; depuisMs = maintenant }
        return depuisMs
    }
}
