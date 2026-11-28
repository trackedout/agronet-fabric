package org.trackedout.audit

import org.trackedout.rewrite.BoxBounds

/**
 * The hermits' cubbies, where players keep cards of their own, so the audit skips them. The boxes are the
 * areas Brilliance clears in `do2:scoreboard/config/world_setup/hermit_changes/cubbies/clear_entities_inside_cubbies`,
 * a selector `x=-477,dx=13` there is the blocks -477 to -464 here
 */
object Cubbies {
    val AREAS: List<BoxBounds> = listOf(
        // Keralis
        BoxBounds(-477, 108, 1996, -464, 116, 2008),
        // Xisuma
        BoxBounds(-479, 108, 2008, -469, 116, 2016),
        // Doc
        BoxBounds(-479, 108, 2018, -469, 116, 2026),
        // False
        BoxBounds(-488, 108, 2027, -480, 116, 2037),
        // Cub
        BoxBounds(-498, 108, 2027, -490, 116, 2037),
        // Beef
        BoxBounds(-508, 108, 2027, -500, 116, 2037),
        // Stress
        BoxBounds(-518, 108, 2027, -510, 116, 2037),
        // XB
        BoxBounds(-538, 108, 2027, -530, 116, 2037),
        // GEM
        BoxBounds(-548, 108, 2027, -540, 116, 2037),
        // Iskall
        BoxBounds(-558, 108, 2027, -550, 116, 2037),
        // Ren
        BoxBounds(-568, 108, 2027, -560, 116, 2037),
        // Jevin
        BoxBounds(-579, 108, 2018, -569, 116, 2026),
        // Joe
        BoxBounds(-579, 108, 2008, -569, 116, 2016),
        // Etho
        BoxBounds(-579, 108, 1998, -569, 116, 2006),
        // Hypno
        BoxBounds(-568, 108, 1989, -560, 116, 1997),
        // Bdubs
        BoxBounds(-558, 108, 1989, -550, 116, 1997),
        // Cleo
        BoxBounds(-548, 108, 1987, -540, 116, 1997),
        // Scar
        BoxBounds(-538, 108, 1987, -530, 116, 1997),
        // Zedaph
        BoxBounds(-518, 108, 1987, -510, 116, 1997),
        // Pearl
        BoxBounds(-508, 108, 1987, -500, 116, 1997),
        // Grian
        BoxBounds(-498, 108, 1987, -490, 116, 1997),
        // Impulse
        BoxBounds(-488, 108, 1987, -480, 116, 1997),
    )
}
