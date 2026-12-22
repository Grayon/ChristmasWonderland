package com.genesislab.christmas.core.alchemy

import com.genesislab.christmas.core.json.*
import com.genesislab.christmas.core.model.*
import java.io.InputStream
import java.util.Collections

class ChristmasCatalog(elements: List<ElementDef>, recipes: List<RecipeDef>) {
    val elements: List<ElementDef> = Collections.unmodifiableList(elements.toList())
    val recipes: List<RecipeDef> = Collections.unmodifiableList(recipes.toList())
    val byId: Map<String, ElementDef> = Collections.unmodifiableMap(elements.associateBy { it.id })
    private val byPair = recipes.associateBy { it.key }
    val primaryByResult: Map<String, RecipeDef> = Collections.unmodifiableMap(
        recipes.filter { it.isPrimary }.associateBy { it.result }
    )

    operator fun get(id: String): ElementDef = byId.getValue(id)
    fun lookup(a: String, b: String): RecipeDef? = byPair[RecipeDef.keyOf(a, b)]

    init {
        val idPattern = Regex("[a-z][a-z0-9]*(_[a-z0-9]+)*")
        val argb = Regex("#[0-9A-Fa-f]{8}")
        require(elements.size == 37 && byId.size == elements.size) { "Expected 37 unique elements" }
        require(elements.filter { it.isBasic }.map { it.id }.toSet() == BASIC_IDS.toSet())
        for (e in elements) {
            require(e.id.matches(idPattern) && e.modelName.matches(idPattern))
            require(e.accentHex.matches(argb) && e.secondaryHex.matches(argb))
            require(e.nameZh.isNotBlank() && e.nameEn.isNotBlank() && e.summaryZh.isNotBlank())
            require(e.targetScale.isFinite() && e.targetScale > 0f)
            val category = when (e.spatialRole) {
                SpatialRole.INGREDIENT -> if (e.isBasic) ElementCategory.BASIC else ElementCategory.MATERIAL
                SpatialRole.TABLE_PROP -> ElementCategory.TABLE_GIFT
                SpatialRole.FLOOR_CREATURE -> ElementCategory.CREATURE
                SpatialRole.FLOOR_LANDMARK, SpatialRole.WALL_DECOR -> ElementCategory.LANDMARK_WALL
                SpatialRole.ROOM_ATMOSPHERE -> ElementCategory.WONDERLAND
            }
            require(e.category == category && (!e.isBasic || category == ElementCategory.BASIC))
        }
        require(recipes.size >= 48 && byPair.size == recipes.size) { "Missing or duplicate recipe pairs" }
        for (r in recipes) {
            require(r.a in byId && r.b in byId && r.result in byId) { "Unknown element in $r" }
            require(r.result !in BASIC_IDS && r.result != r.a && r.result != r.b) { "Invalid result in $r" }
        }
        for (a in BASIC_IDS) for (b in BASIC_IDS) require(lookup(a, b) != null) { "Missing $a + $b" }
        val crafted = byId.keys - BASIC_IDS.toSet()
        require(primaryByResult.keys == crafted && recipes.count { it.isPrimary } == crafted.size) {
            "Each crafted element needs exactly one primary recipe"
        }
        // With one producer per non-basic, a stalled traversal also detects every primary cycle.
        val reached = BASIC_IDS.toMutableSet()
        while (reached.size < byId.size) {
            val before = reached.size
            for (r in primaryByResult.values) if (r.a in reached && r.b in reached) reached.add(r.result)
            require(reached.size > before) { "Unreachable primary recipes: ${crafted - reached}" }
        }
    }

    companion object {
        const val ASSET_PATH = "data/christmas_recipes.json"

        fun fromStream(input: InputStream) = input.bufferedReader().use { fromJson(it.readText()) }

        fun fromJson(text: String): ChristmasCatalog {
            val root = MiniJson.parse(text).obj()
            return ChristmasCatalog(
                root.array("elements").map {
                    with(it.obj()) {
                        ElementDef(
                            string("id"), string("nameZh"), string("nameEn"),
                            ElementCategory.valueOf(string("category")), SpatialRole.valueOf(string("spatialRole")),
                            string("modelName"), string("accentHex"), string("secondaryHex"),
                            string("summaryZh"), float("targetScale"), bool("isBasic"),
                        )
                    }
                },
                root.array("recipes").map {
                    with(it.obj()) { RecipeDef(string("a"), string("b"), string("result"), bool("isPrimary")) }
                },
            )
        }
    }
}
