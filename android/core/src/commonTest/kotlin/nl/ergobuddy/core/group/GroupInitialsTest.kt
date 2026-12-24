package nl.ergobuddy.core.group

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GroupInitialsTest {
    private fun assignAll(names: List<String>): List<String> {
        val taken = LinkedHashSet<String>()
        return names.mapIndexed { i, name -> GroupInitials.assign(name, i + 1, taken).also(taken::add) }
    }

    @Test
    fun theTableOfTheDesign() {
        val table = listOf(
            "Jos Pape" to "JP", "Jos" to "JO", "Joost" to "JS", "Eva" to "EV", "Eva" to "EA", "Éva" to "E6", "E" to "E7", "😀" to "R8", "123" to "R9",
            "Ana María" to "AM", "Jan-Willem de Vries" to "JV", "Maria Jansen" to "MJ", "Mark" to "MA", "Maud" to "MU", "Mark Smit" to "MS",
        )
        assertEquals(table.map { it.second }, assignAll(table.map { it.first }))
    }

    @Test
    fun twentyOfTheSameNameAllDiffer() {
        for (name in listOf("Jo", "E", "😀", "Aa", "Jan Jansen", "李")) {
            val given = assignAll(List(GroupConfig.MAX_LETTERS) { name })
            assertEquals(given.size, given.toSet().size, name)
            assertTrue(given.all { it.length == 2 && it.all { c -> c.isLetterOrDigit() && !c.isLowerCase() } }, "$name: $given")
        }
    }
}
