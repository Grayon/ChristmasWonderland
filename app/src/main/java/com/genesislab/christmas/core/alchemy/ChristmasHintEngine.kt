package com.genesislab.christmas.core.alchemy

import com.genesislab.christmas.core.model.GameSnapshot
import com.genesislab.christmas.core.model.RecipeDef

data class ChristmasHint(val recipe: RecipeDef, val message: String) {
    val firstElementId get() = recipe.a
    val secondElementId get() = recipe.b
    val resultElementId get() = recipe.result
}

class ChristmasHintEngine(private val catalog: ChristmasCatalog) {
    private val milestones = listOf("cocoa", "snowman", "xmas_tree", "snowfall", "aurora")

    /** Prefer a ready alternate over disclosing a missing prerequisite. */
    fun nextHint(state: GameSnapshot): ChristmasHint? {
        val known = state.discoveredIds
        fun nextStep(id: String): RecipeDef? {
            if (id in known) return null
            val r = catalog.primaryByResult.getValue(id)
            if (r.a in known && r.b in known) return r
            return catalog.recipes.firstOrNull { it.result == id && it.a in known && it.b in known }
                ?: nextStep(r.a) ?: nextStep(r.b)
        }
        val recipe = milestones.drop(state.wonderlandLevel).firstNotNullOfOrNull(::nextStep)
            ?: nextStep("santa_miracle")
            ?: catalog.primaryByResult.keys.firstNotNullOfOrNull(::nextStep)
            ?: return null
        val a = catalog[recipe.a].nameZh
        val b = catalog[recipe.b].nameZh
        val message = if (a == b) "试着让两份${a}碰一碰。" else "试着把${a}和${b}合在一起。"
        return ChristmasHint(recipe, message)
    }
}
