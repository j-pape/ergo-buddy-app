package nl.ergobuddy.core.voice

import nl.ergobuddy.core.language.Language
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
            assertEquals(pair.first, said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Order(word, false))))
            assertEquals(pair.second, said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Order(word, true))))
            assertEquals(pair.first, VoiceTemplates.of(Language.DUTCH).commandOrderLine(word, false))
        }
        assertEquals("Commando: stop!", said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Order(CommandWord.STOP, true))))
        assertEquals("Commando: houd vast!", said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Order(CommandWord.HOLD, true))))
        assertNull(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Order(CommandWord.STOP, false)), "stop only exists with commando")
        assertNull(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Order(CommandWord.HOLD, false)))
    }

    @Test fun theReactionsAndTheResultOfCommando() {
        assertEquals("We meten je normale tempo. Roei rustig door.", said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Measuring)))
        assertEquals("Goed zo!", said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Followed)))
        assertEquals("Goed gehoord!", said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Ignored)))
        assertEquals("Gefopt!", said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Fooled)))
        assertEquals("Je bent af!", said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Out)))
        val twentyThree = VoiceTemplates.of(Language.DUTCH).command(CommandCue.Held(23))!!
        assertEquals(listOf("t_je_hield_het", "n_23", "t_bevelen_vol"), twentyThree.clipIds)
        assertTrue(twentyThree.text.startsWith("Je hield het ") && twentyThree.text.endsWith(" bevelen vol."), twentyThree.text)
        assertEquals("Je hield het één bevel vol.", said(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Held(1))))
        assertNull(VoiceTemplates.of(Language.DUTCH).command(CommandCue.Held(900))!!.clipIds)
    }

    @Test fun touwtrekkenForTeamsAndForARowerAlone() {
        val expected = mapOf(
            TugCue.PULL to "Trek!", TugCue.TEAM_AHEAD to "Jullie liggen voor!", TugCue.TEAM_BEHIND to "Jullie liggen achter, kom op!",
            TugCue.TEN_SECONDS to "Nog tien seconden!", TugCue.ROUND_WON to "Ronde gewonnen!", TugCue.ROUND_LOST to "Ronde verloren.",
            TugCue.TEAM_WON to "Jullie hebben gewonnen!", TugCue.TEAM_LOST to "Volgende keer beter!", TugCue.SOLO_AHEAD to "Je ligt voor!",
            TugCue.SOLO_BEHIND to "Je ligt achter, kom op!", TugCue.SOLO_WON to "Je hebt gewonnen!",
        )
        assertEquals(TugCue.entries.toSet(), expected.keys)
        for ((cue, text) in expected) assertEquals(text, said(VoiceTemplates.of(Language.DUTCH).tug(cue)))
    }

    @Test fun schatduikenReusesTheLinesThatExist() {
        assertEquals("Duiken maar!", said(VoiceTemplates.of(Language.DUTCH).dive(DiveCue.DIVE)))
        assertEquals("Schat gevonden!", said(VoiceTemplates.of(Language.DUTCH).dive(DiveCue.TREASURE)))
        assertEquals("Au, een rots!", said(VoiceTemplates.of(Language.DUTCH).dive(DiveCue.ROCK)))
        assertEquals("Klaar, mooi gedoken!", said(VoiceTemplates.of(Language.DUTCH).dive(DiveCue.DONE)))
        assertEquals(VoiceTemplates.of(Language.DUTCH).race(nl.ergobuddy.core.race.RaceCue(nl.ergobuddy.core.race.RaceCue.Kind.HALFWAY))!!.clipIds, VoiceTemplates.of(Language.DUTCH).dive(DiveCue.HALFWAY).clipIds)
        assertEquals(VoiceTemplates.of(Language.DUTCH).bingo(nl.ergobuddy.core.bingo.BingoCue.THIRTY_SECONDS).clipIds, VoiceTemplates.of(Language.DUTCH).dive(DiveCue.THIRTY_SECONDS).clipIds)
    }

    @Test fun bergopSaysEveryTopByItsName() {
        assertEquals("Duwen maar!", said(VoiceTemplates.of(Language.DUTCH).climb(ClimbCue.Push)))
        assertEquals("De rots rolt terug!", said(VoiceTemplates.of(Language.DUTCH).climb(ClimbCue.RollBack)))
        assertEquals("Nog één minuut.", said(VoiceTemplates.of(Language.DUTCH).climb(ClimbCue.OneMinute)))
        assertEquals("Klaar, wat een klim!", said(VoiceTemplates.of(Language.DUTCH).climb(ClimbCue.Done)))
        val tops = ClimbPeak.entries.map { said(VoiceTemplates.of(Language.DUTCH).climb(ClimbCue.Top(it))) }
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
        assertEquals("Je zit onderaan, iets harder!", said(VoiceTemplates.of(Language.DUTCH).knockout(KnockoutCue.BOTTOM)))
        assertEquals("Je blijft erin!", said(VoiceTemplates.of(Language.DUTCH).knockout(KnockoutCue.STAY)))
        assertEquals("Je bent af. Roei rustig uit.", said(VoiceTemplates.of(Language.DUTCH).knockout(KnockoutCue.OUT)))
        assertEquals("Finale!", said(VoiceTemplates.of(Language.DUTCH).knockout(KnockoutCue.FINAL)))
        assertEquals("Gewonnen!", said(VoiceTemplates.of(Language.DUTCH).knockout(KnockoutCue.WON)))
    }

    @Test fun everySentenceHasAClip() {
        val all = VoiceTemplates.of(Language.DUTCH).requiredClips()
        val utterances = buildList {
            for (w in CommandWord.entries) for (c in listOf(true, false)) VoiceTemplates.of(Language.DUTCH).command(CommandCue.Order(w, c))?.let { add(it) }
            listOf(CommandCue.Measuring, CommandCue.Followed, CommandCue.Ignored, CommandCue.Fooled, CommandCue.Out, CommandCue.Held(1), CommandCue.Held(12))
                .forEach { add(VoiceTemplates.of(Language.DUTCH).command(it)!!) }
            TugCue.entries.forEach { add(VoiceTemplates.of(Language.DUTCH).tug(it)) }
            DiveCue.entries.forEach { add(VoiceTemplates.of(Language.DUTCH).dive(it)) }
            listOf(ClimbCue.Push, ClimbCue.RollBack, ClimbCue.OneMinute, ClimbCue.Done).forEach { add(VoiceTemplates.of(Language.DUTCH).climb(it)) }
            ClimbPeak.entries.forEach { add(VoiceTemplates.of(Language.DUTCH).climb(ClimbCue.Top(it))) }
            KnockoutCue.entries.forEach { add(VoiceTemplates.of(Language.DUTCH).knockout(it)) }
        }
        for (u in utterances) assertTrue(u.segs.all { it.id != null && all.containsKey(it.id!!) }, "no clip for: ${u.text}")
    }
}
