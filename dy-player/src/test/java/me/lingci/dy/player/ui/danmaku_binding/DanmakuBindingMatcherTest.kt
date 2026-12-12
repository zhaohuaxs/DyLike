package me.lingci.dy.player.ui.danmaku_binding

import me.lingci.dy.player.entity.VideoData
import me.lingci.lib.base.storage.entity.FileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuBindingMatcherTest {

    @Test
    fun sameEpisode_withDifferentNotation_isAutoBindable() {
        val candidates = match(
            "进击的巨人.S01E01.1080p.WEB-DL.mkv",
            "进击的巨人.第01集.1080p.xml"
        )

        assertTrue(candidates.single().autoBindable)
        assertTrue(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun yearPrefix_doesNotHideDifferentEpisodes() {
        val candidates = match("Show.2024.01.mkv", "Show.2024.02.xml")

        assertNull(candidates.single().episodeSame)
        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun differentSeason_blocksAutoBind() {
        val candidates = match("Show.S01E01.mkv", "Show.S02E01.xml")

        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun conflictingSeasonHints_blockAutoBind() {
        val candidates = DanmakuBindingMatcher.match(
            video("Show.E01.mkv"),
            listOf(file("Show.E01.xml")),
            videoSeasonHint = 1,
            fileSeasonHint = 2
        )

        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun matchingSeasonHints_allowAutoBind() {
        val candidates = DanmakuBindingMatcher.match(
            video("Show.E01.mkv"),
            listOf(file("Show.E01.xml")),
            videoSeasonHint = 1,
            fileSeasonHint = 1
        )

        assertTrue(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun episodeRange_isNeverAutoBound() {
        val candidates = match("Show.E01.mkv", "Show.E01-E02.xml")

        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun equalTopCandidates_requireManualConfirmation() {
        val candidates = match(
            "Show.E01.mkv",
            "Show.E01.xml",
            "Show.E01.ass"
        )

        assertTrue(candidates.all { it.autoBindable })
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun equalScores_useNaturalFileNameOrder() {
        val candidates = match(
            "Show.mkv",
            "Show.E10.xml",
            "Show.E02.xml"
        )

        assertEquals(listOf("Show.E02.xml", "Show.E10.xml"), candidates.map { it.file.name })
    }

    @Test
    fun chineseEpisodeNumber_isRecognized() {
        val candidates = match("Show.E12.mkv", "Show.第十二集.xml")

        assertTrue(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun singleBareEpisodeNumber_isRecognized() {
        val candidates = match("Show.01.mkv", "Show.E01.xml")

        assertTrue(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun sameEpisodeWithoutTitleEvidence_isNotAutoBound() {
        val candidates = match("Alpha.E01.mkv", "Beta.E01.xml")

        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun extraSequelTitleToken_blocksAutoBind() {
        val candidates = match("进击的巨人.S01E01.mkv", "进击的巨人.最终季.E01.xml")

        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun seasonZero_isARealSeason() {
        val candidates = DanmakuBindingMatcher.match(
            video("Show.E01.mkv"),
            listOf(file("Show.E01.xml")),
            videoSeasonHint = 0,
            fileSeasonHint = 1
        )

        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun adjacentEpisodeMarkers_areTreatedAsMultipleEpisodes() {
        val candidates = match("Show.E01.mkv", "Show.E01E02.xml")

        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun adjacentSeasonEpisodeMarkers_areTreatedAsMultipleEpisodes() {
        val candidates = match("Show.S01E01.mkv", "Show.S01E01E02.xml")

        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun sameEpisode_withMinorTitleDifference_isAutoBindable() {
        val candidates = match(
            "[SubGroup] Show.S01E01.1080p.WEB-DL.mkv",
            "Show.E01.xml"
        )

        assertFalse(candidates.single().autoBindable)
        assertTrue(candidates.single().episodeBindable)
        assertTrue(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun closeEpisodeCandidates_requireManualConfirmation() {
        val candidates = match(
            "Show.E01.mkv",
            "[A] Show.E01.xml",
            "[B] Show.E01.xml"
        )

        assertTrue(candidates.all { it.episodeBindable })
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun hundredEpisodes_allProduceAutoBindCandidates() {
        val files = (1..100).map { episode ->
            val number = episode.toString().padStart(2, '0')
            file("Show.E$number.xml")
        }
        (1..100).forEach { episode ->
            val number = episode.toString().padStart(2, '0')
            val candidates = DanmakuBindingMatcher.match(video("Show.S01E$number.mkv"), files)

            assertTrue("episode $number candidates=${candidates.size}", candidates.isNotEmpty())
            assertEquals("Show.E$number.xml", candidates.first().file.name)
            assertTrue("episode $number", DanmakuBindingMatcher.shouldAutoBind(candidates))
        }
    }

    @Test
    fun similarSeries_doesNotStealTheMatch() {
        val candidates = match(
            "The.Good.Place.S01E01.mkv",
            "[Group] The.Good.Place.E01.xml",
            "The.Good.Wife.S01E01.xml"
        )

        assertEquals(
            "[Group] The.Good.Place.E01.xml",
            DanmakuBindingMatcher.autoBindMatch(candidates)?.candidate?.file?.name
        )
    }

    @Test
    fun numberedPartConflict_blocksAutoBind() {
        val candidates = match("Show.Part1.E01.mkv", "Show.Part2.E01.xml")

        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun matchingNumberedPart_allowsAutoBind() {
        val candidates = match("Show.Part2.E01.mkv", "[Group] Show.Part2.E01.xml")

        assertTrue(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun multipleVersionEpisodeMarkers_areTreatedAsMultipleEpisodes() {
        val candidates = match("Show.01v2.mkv", "Show.01v2.02v2.xml")

        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun sameEpisode_differentYear_blocksAutoBind() {
        val candidates = match("Show.2023.E01.mkv", "Show.2024.E01.xml")

        assertEquals(1, candidates.size)
        assertEquals(true, candidates.single().episodeSame)
        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun sameEpisode_oneSidedYear_stillAutoBinds() {
        val candidates = match("Show.E01.mkv", "Show.2024.E01.xml")

        assertTrue(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun sameEpisode_matchingYear_autoBinds() {
        val candidates = match("Show.2024.E01.mkv", "Show.2024.E01.xml")

        assertTrue(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun chineseSeasonConflict_blocksAutoBind() {
        val candidates = match("Show.第二季.E01.mkv", "Show.S01E01.xml")

        assertFalse(candidates.single().autoBindable)
        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun differentEpisode_doesNotAutoBind() {
        val candidates = match("Show.E01.mkv", "Show.E02.xml")

        assertFalse(DanmakuBindingMatcher.shouldAutoBind(candidates))
    }

    @Test
    fun episodeAlignment_ignoresDifferentTitlesAcrossSeries() {
        val media = (1..4).map { video("Alpha.${it.toString().padStart(2, '0')}.mkv") }
        val files = (1..4).map { file("Beta.${it.toString().padStart(2, '0')}.xml") }

        val aligned = DanmakuBindingMatcher.alignEpisodes(media, files)

        assertEquals(4, aligned.size)
        assertEquals(listOf(0, 1, 2, 3), aligned.map { it.mediaIndex })
        assertEquals(
            listOf("Beta.01.xml", "Beta.02.xml", "Beta.03.xml", "Beta.04.xml"),
            aligned.map { it.candidate.file.name }
        )
    }

    @Test
    fun episodeAlignment_allowsTwoUniqueMatches() {
        val media = (1..2).map { video("Alpha.${it.toString().padStart(2, '0')}.mkv") }
        val files = (1..2).map { file("Beta.${it.toString().padStart(2, '0')}.xml") }

        val aligned = DanmakuBindingMatcher.alignEpisodes(media, files)

        assertEquals(2, aligned.size)
        assertEquals(listOf(0, 1), aligned.map { it.mediaIndex })
    }

    @Test
    fun episodeAlignment_singleUniqueMatchDoesNotAutoAlign() {
        val media = listOf(video("Alpha.01.mkv"))
        val files = listOf(file("Beta.01.xml"))

        assertTrue(DanmakuBindingMatcher.alignEpisodes(media, files).isEmpty())
    }

    @Test
    fun episodeAlignment_skipsAmbiguousDuplicateEpisodeFiles() {
        val media = (1..3).map { video("Alpha.${it.toString().padStart(2, '0')}.mkv") }
        val files = listOf(
            file("Beta.01.a.xml"),
            file("Beta.01.b.xml"),
            file("Beta.02.xml"),
            file("Beta.03.xml")
        )

        val aligned = DanmakuBindingMatcher.alignEpisodes(media, files)

        assertEquals(2, aligned.size)
        assertTrue(aligned.none { it.mediaIndex == 0 })
        assertEquals(listOf(1, 2), aligned.map { it.mediaIndex })
    }

    @Test
    fun episodeAlignment_blocksSeasonConflict() {
        val media = (1..3).map { video("Show.S02E${it.toString().padStart(2, '0')}.mkv") }
        val files = (1..3).map { file("Show.S01E${it.toString().padStart(2, '0')}.xml") }

        assertTrue(DanmakuBindingMatcher.alignEpisodes(media, files).isEmpty())
    }

    @Test
    fun episodeAlignment_blocksSpecialTitleConflict() {
        val media = (1..3).map { video("Show.E${it.toString().padStart(2, '0')}.mkv") }
        val files = (1..3).map { file("Show.最终季.E${it.toString().padStart(2, '0')}.xml") }

        assertTrue(DanmakuBindingMatcher.alignEpisodes(media, files).isEmpty())
    }

    @Test
    fun episodeAlignment_handlesRealDanmakuFolderNames() {
        val media = (1..3).map { video("沧元图 第0${it}集.mp4") }
        val files = listOf(
            file("1 所有妖怪都得死.xml"),
            file("2 第二集标题.xml"),
            file("镖人 第03话_o0046n4oux2.xml")
        )

        val aligned = DanmakuBindingMatcher.alignEpisodes(media, files)

        assertEquals(3, aligned.size)
        assertEquals(
            listOf("1 所有妖怪都得死.xml", "2 第二集标题.xml", "镖人 第03话_o0046n4oux2.xml"),
            aligned.map { it.candidate.file.name }
        )
    }

    @Test
    fun episodeAlignment_respectsExcludedMediaAndFiles() {
        val media = (1..5).map { video("Alpha.${it.toString().padStart(2, '0')}.mkv") }
        val files = (1..5).map { file("Beta.${it.toString().padStart(2, '0')}.xml") }

        val aligned = DanmakuBindingMatcher.alignEpisodes(
            media = media,
            files = files,
            excludedMedia = setOf(0),
            excludedFiles = setOf(files[1].bindingKey())
        )

        assertEquals(3, aligned.size)
        assertTrue(aligned.none { it.mediaIndex == 0 || it.mediaIndex == 1 })
    }

    private fun match(videoName: String, vararg fileNames: String): List<DanmakuBindingMatcher.Candidate> {
        return DanmakuBindingMatcher.match(video(videoName), fileNames.map(::file))
    }

    private fun video(name: String) = VideoData(name = name, videoUrl = "/videos/$name")

    private fun file(name: String) = FileEntity(name = name, title = name, path = "/danmaku/$name")
}
