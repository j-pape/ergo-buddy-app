package nl.ergobuddy.core.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The lines of the games of 0.7.0 as the owner approved them (block A of the text list), each with its clip. */
class GameCuesTest {
    private fun said(u: Utterance?): String = assertNotNull(u).text

    @Test fun everyCommandoOrderIsSaidAndShownWithAndWithoutCommandoInTheSameWords() {
        val expected = mapOf(
            CommandWord.FASTER to ("Sneller!" to "Commando: sneller!"),
            CommandWord.SLOWER to ("Langzamer!" to "Commando: langzamer!"),
            CommandWord.STRONGER to ("Krachtiger!" to "Commando: krachtiger!"),
            CommandWord.SOFTER to ("Minder krachtig!" to "Commando: minder krachtig!"),
            CommandWord.FASTER_AND_STRONGER to ("Sneller en krachtiger!" to "Commando: sneller en krachtiger!"),
            CommandWord.FULL_POWER to ("Vol kracht!" to "Commando: vol kracht!"),
        )
        for ((word, pair) in expected) {
            assertEquals(pair.first, said(VoiceTemplates.command(CommandCue.Order(word, false))))
            assertEquals(pair.second, said(VoiceTemplates.command(CommandCue.Order(word, true))))
            assertEquals(pair.first, VoiceTemplates.commandOrderLine(word, false))
        }
        assertEquals("Commando: stop!", said(VoiceTemplates.command(CommandCue.Order(CommandWord.STOP, true))))
        assertEquals("Commando: houd vast!", said(VoiceTemplates.command(CommandCue.Order(CommandWord.HOLD, true))))
        assertNull(VoiceTemplates.command(CommandCue.Order(CommandWord.STOP, false)), "stop only exists with commando")
        assertNull(VoiceTemplates.command(CommandCue.Order(CommandWord.HOLD, false)))
    }

    @Test fun theReactionsAndTheResultOfCommando() {
        assertEquals("We meten je normale tempo. Roei rustig door.", said(VoiceTemplates.command(CommandCue.Measuring)))
        assertEquals("Goed zo!", said(VoiceTemplates.command(CommandCue.Followed)))
        assertEquals("Goed gehoord!", said(VoiceTemplates.command(CommandCue.Ignored)))
        assertEquals("Gefopt!", said(VoiceTemplates.command(CommandCue.Fooled)))
        assertEquals("Je bent af!", said(VoiceTemplates.command(CommandCue.Out)))
        val twentyThree = VoiceTemplates.command(CommandCue.Held(23))!!
        assertEquals(listOf("t_je_hield_het", "n_23", "t_bevelen_vol"), twentyThree.clipIds)
        assertTrue(twentyThree.text.startsWith("Je hield het ") && twentyThree.text.endsWith(" bevelen vol."), twentyThree.text)
        assertEquals("Je hield het één bevel vol.", said(VoiceTemplates.command(CommandCue.Held(1))))
        assertNull(VoiceTemplates.command(CommandCue.Held(900))!!.clipIds)
    }

    @Test fun touwtrekkenForTeamsAndForARowerAlone() {
        val expected = mapOf(
            TugCue.PULL to "Trek!", TugCue.TEAM_AHEAD to "Jullie liggen voor!", TugCue.TEAM_BEHIND to "Jullie liggen achter, kom op!",
            TugCue.TEN_SECONDS to "Nog tien seconden!", TugCue.ROUND_WON to "Ronde gewonnen!", TugCue.ROUND_LOST to "Ronde verloren.",
            TugCue.TEAM_WON to "Jullie hebben gewonnen!", TugCue.TEAM_LOST to "Volgende keer beter!", TugCue.SOLO_AHEAD to "Je ligt voor!",
            TugCue.SOLO_BEHIND to "Je ligt achter, kom op!", TugCue.SOLO_WON to "Je hebt gewonnen!",
        )
        assertEquals(TugCue.entries.toSet(), expected.keys)
        for ((cue, text) in expected) assertEquals(text, said(VoiceTemplates.tug(cue)))
    }

    @Test fun schatduikenReusesTheLinesThatExist() {
        assertEquals("Duiken maar!", said(VoiceTemplates.dive(DiveCue.DIVE)))
        assertEquals("Schat gevonden!", said(VoiceTemplates.dive(DiveCue.TREASURE)))
        assertEquals("Au, een rots!", said(VoiceTemplates.dive(DiveCue.ROCK)))
        assertEquals("Klaar, mooi gedoken!", said(VoiceTemplates.dive(DiveCue.DONE)))
        assertEquals(VoiceTemplates.race(nl.ergobuddy.core.race.RaceCue(nl.ergobuddy.core.race.RaceCue.Kind.HALFWAY))!!.clipIds, VoiceTemplates.dive(DiveCue.HALFWAY).clipIds)
        assertEquals(VoiceTemplates.bingo(nl.ergobuddy.core.bingo.BingoCue.THIRTY_SECONDS).clipIds, VoiceTemplates.dive(DiveCue.THIRTY_SECONDS).clipIds)
    }

    @Test fun bergopSaysEveryTopByItsName() {
        assertEquals("Duwen maar!", said(VoiceTemplates.climb(ClimbCue.Push)))
        assertEquals("De rots rolt terug!", said(VoiceTemplates.climb(ClimbCue.RollBack)))
        assertEquals("Nog één minuut.", said(VoiceTemplates.climb(ClimbCue.OneMinute)))
        assertEquals("Klaar, wat een klim!", said(VoiceTemplates.climb(ClimbCue.Done)))
        val tops = ClimbPeak.entries.map { said(VoiceTemplates.climb(ClimbCue.Top(it))) }
        assertEquals(
            listOf(
                "Je bent op de Vaalserberg!", "Je bent op Snowdon!", "Je bent op de Ben Nevis!", "Je bent op de Mont Ventoux!", "Je bent op de Olympus!",
                "Je bent op de Teide!", "Je bent op de Matterhorn!", "Je bent op de Mont Blanc!", "Je bent op de Kilimanjaro!", "Je bent op de Denali!",
                "Je bent op de Mount Everest!",
            ),
            tops,
        )
        assertEquals(11, tops.toSet().size)
    }

    @Test fun deAfvalraceLines() {
        assertEquals("Je zit onderaan, iets harder!", said(VoiceTemplates.knockout(KnockoutCue.BOTTOM)))
        assertEquals("Je blijft erin!", said(VoiceTemplates.knockout(KnockoutCue.STAY)))
        assertEquals("Je bent af. Roei rustig uit.", said(VoiceTemplates.knockout(KnockoutCue.OUT)))
        assertEquals("Finale!", said(VoiceTemplates.knockout(KnockoutCue.FINAL)))
        assertEquals("Gewonnen!", said(VoiceTemplates.knockout(KnockoutCue.WON)))
    }

    @Test fun everySentenceHasAClip() {
        val all = VoiceTemplates.requiredClips()
        val utterances = buildList {
            for (w in CommandWord.entries) for (c in listOf(true, false)) VoiceTemplates.command(CommandCue.Order(w, c))?.let { add(it) }
            listOf(CommandCue.Measuring, CommandCue.Followed, CommandCue.Ignored, CommandCue.Fooled, CommandCue.Out, CommandCue.Held(1), CommandCue.Held(12))
                .forEach { add(VoiceTemplates.command(it)!!) }
            TugCue.entries.forEach { add(VoiceTemplates.tug(it)) }
            DiveCue.entries.forEach { add(VoiceTemplates.dive(it)) }
            listOf(ClimbCue.Push, ClimbCue.RollBack, ClimbCue.OneMinute, ClimbCue.Done).forEach { add(VoiceTemplates.climb(it)) }
            ClimbPeak.entries.forEach { add(VoiceTemplates.climb(ClimbCue.Top(it))) }
            KnockoutCue.entries.forEach { add(VoiceTemplates.knockout(it)) }
        }
        for (u in utterances) assertTrue(u.segs.all { it.id != null && all.containsKey(it.id!!) }, "no clip for: ${u.text}")
    }
}
