package nl.ergobuddy.ui

import nl.ergobuddy.storage.CustomWorkoutEntity

/** Own and shared workouts as synchronisation would store them. */
object OwnWorkoutFixtures {
    const val OWN = "01a29ef0-2e63-7536-a979-51bba483c180"
    const val SHARED = "01a29ef0-2e63-7536-a979-51bba483c181"
    const val NEWER = "01a29ef0-2e63-7536-a979-51bba483c182"
    const val TEST = "01a29ef0-2e63-7536-a979-51bba483c183"
    const val LONG_NAME = "Superlange piramide met heel veel herhalingen voor de donderdagavondploeg 🚣"

    private fun block(name: String, kind: String, seconds: Int, target: String? = """{"type":"powerPctFtp","min":90,"max":100}""") =
        """{"type":"block","name":"$name","kind":"$kind","length":{"type":"time","seconds":$seconds}""" + (target?.let { ""","target":$it""" } ?: "") + "}"

    private fun document(name: String, category: String, description: String, steps: String) =
        """{"schemaVersion":1,"name":"$name","category":"$category","description":"$description","steps":[$steps]}"""

    private fun entity(id: String, name: String, document: String, shared: Boolean = false, schema: Int = 1, category: String? = null) = CustomWorkoutEntity(
        id, if (shared) CustomWorkoutEntity.SHARED else CustomWorkoutEntity.OWN, name, category, if (shared) "Jos" else null, 1, schema, document, "acc-1", null, 1,
    )

    fun own(name: String = "Mijn 5×3 intervallen") = entity(
        OWN, name,
        document(
            name, "interval", "Vijf keer drie minuten hard.",
            block("Warming-up", "warmup", 600, """{"type":"powerPctFtp","min":50,"max":60}""") +
                "," + """{"type":"repeat","times":5,"steps":[${block("Interval", "interval", 180)}],"restBetween":${block("Rust", "rest", 60, null)}},""" +
                block("Cooldown", "cooldown", 300, """{"type":"heartRateZone","min":1,"max":1}"""),
        ),
    )

    fun shared() = entity(
        SHARED, LONG_NAME,
        document(
            LONG_NAME, "duur", "Gedeeld door Jos.",
            block("Een blok met een uitzonderlijk lange naam die nergens past", "warmup", 300, """{"type":"split","min":130,"max":140}""") + "," +
                """{"type":"repeat","times":3,"steps":[${block("Nog een heel lange bloknaam voor de herhaling", "interval", 40, """{"type":"strokeRate","min":22,"max":24}""")}]}""" + "," +
                """{"type":"block","name":"Afstand","kind":"interval","length":{"type":"distance","meters":2000},"target":{"type":"powerWatts","min":150,"max":170}}""",
        ),
        shared = true,
    )

    fun newer() = entity(NEWER, "Met hellingen", "{}", schema = 2)

    fun allOut() = entity(TEST, "Alles geven", document("Alles geven", "test", "", block("Sprint", "test", 120, null)))
}
