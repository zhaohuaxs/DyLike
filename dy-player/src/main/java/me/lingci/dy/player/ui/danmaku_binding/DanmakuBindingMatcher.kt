package me.lingci.dy.player.ui.danmaku_binding

import me.lingci.dy.player.entity.VideoData
import me.lingci.dy.player.util.SeriesKey
import me.lingci.lib.base.storage.entity.FileEntity
import me.lingci.lib.base.util.Comparators
import java.text.Normalizer
import java.util.Locale

object DanmakuBindingMatcher {

    private const val CN_NUMBER = "[0-9]+|[零〇一二三四五六七八九十百千万两]+"

    private val tagTokens = setOf(
        "1080p", "2160p", "720p", "480p", "4320p", "4k", "8k", "bd", "bdrip", "bluray", "web", "webrip",
        "webdl", "dl", "x264", "x265", "h264", "h265", "hevc", "avc", "aac", "flac", "dts", "truehd",
        "10bit", "8bit", "12bit", "gb", "big5", "chs", "cht", "sc", "tc", "中字", "简中", "繁中", "双语",
        "国语", "粤语", "日语", "英语", "高清", "修复", "合集"
    )

    private val seasonEpisodePattern = Regex("(?<![a-z0-9])s(\\d{1,2})e(\\d{1,4})(?!\\d)")
    private val episodePattern = Regex("(?<![a-z0-9])(?:episode|ep|e)[\\s._-]*(\\d{1,4})(?!\\d)")
    private val chineseEpisodePattern = Regex("第\\s*($CN_NUMBER)\\s*[集话話期]")
    private val versionEpisodePattern = Regex("(?<![a-z0-9])(\\d{1,4})v\\d{1,2}(?![a-z0-9])")
    private val numberPattern = Regex("(?<![a-z0-9])(\\d{1,4})(?![a-z0-9])")
    private val chineseSeasonPattern = Regex("第\\s*($CN_NUMBER)\\s*季")
    private val seasonPattern = Regex("(?<![a-z0-9])season[\\s._-]*(\\d{1,2})(?!\\d)")
    private val shortSeasonPattern = Regex("(?<![a-z0-9])s(\\d{1,2})(?!\\d)")
    private val yearPattern = Regex("(?<![a-z0-9])(?:19|20)\\d{2}(?![a-z0-9])")
    private val episodeRangePattern = Regex("\\d{1,4}\\s*(?:-|~|～|至|到)\\s*\\d{1,4}")
    private val repeatedEpisodePattern = Regex("(?<![a-z0-9])(?:s\\d{1,2})?e\\d{1,4}\\s*e\\d{1,4}")
    private val conflictingTitleTokens = setOf(
        "最终季", "完结", "后半", "前半", "新章", "第二章", "第一部", "第二部", "总集篇", "特别篇",
        "final", "season", "part", "arc", "movie", "film", "ova", "oad", "sp", "special", "recap",
        "second", "third", "fourth", "fifth"
    )
    private val numberedTitleTokenPattern = Regex("(?:part|arc|chapter|vol)\\d{1,3}")
    private val titleStopWords = setOf("the", "a", "an", "of", "and", "to", "in", "on", "for", "with")

    data class Candidate(
        val file: FileEntity,
        val score: Int,
        val detail: String,
        val episodeSame: Boolean? = null,
        val autoBindable: Boolean = false,
        val episodeBindable: Boolean = false,
        val episodeOnlyBindable: Boolean = false
    )

    data class AutoBindMatch(val candidate: Candidate, val margin: Int)

    /** 批量按集数对齐的结果；mediaIndex 对应传入的媒体列表下标。 */
    data class EpisodeAlignment(val mediaIndex: Int, val candidate: Candidate)

    fun match(
        videoData: VideoData,
        files: List<FileEntity>,
        videoSeasonHint: Int? = null,
        fileSeasonHint: Int? = null
    ): List<Candidate> {
        if (files.isEmpty()) return emptyList()
        val videoName = videoData.name.ifBlank { videoData.videoUrl.substringAfterLast('/') }
        val videoParsed = parse(videoName)
        val videoSeason = videoParsed.season ?: videoSeasonHint?.takeIf { it >= 0 }
        val videoSeasonConflict = videoParsed.season != null && videoSeasonHint != null &&
            videoParsed.season != videoSeasonHint
        return files.map { file ->
            val fileParsed = parse(file.name.ifBlank { file.title })
            val fileSeason = fileParsed.season ?: fileSeasonHint?.takeIf { it >= 0 }
            val fileSeasonConflict = fileParsed.season != null && fileSeasonHint != null &&
                fileParsed.season != fileSeasonHint
            val episodeSame = if (videoParsed.episode != null && fileParsed.episode != null) {
                videoParsed.episode == fileParsed.episode
            } else {
                null
            }
            val seasonMismatch = videoSeason != null && fileSeason != null && videoSeason != fileSeason
            val seasonContextConflict = videoSeasonConflict || fileSeasonConflict
            val yearConflict = videoParsed.year != null && fileParsed.year != null &&
                videoParsed.year != fileParsed.year
            val titleScore = titleScore(videoParsed, fileParsed)
            val titleConflict = distinctiveTitleTokens(videoParsed.tokens) !=
                distinctiveTitleTokens(fileParsed.tokens)
            val titleCompatible = titleCompatible(videoParsed.tokens, fileParsed.tokens)
            val score = score(
                episodeSame, seasonMismatch, seasonContextConflict, yearConflict,
                videoSeason, fileSeason, titleScore
            )
            val episodeBaseMatch = !videoParsed.multipleEpisodes && !fileParsed.multipleEpisodes &&
                episodeSame == true && !seasonMismatch && !seasonContextConflict &&
                !yearConflict && !titleConflict
            val safeEpisodeMatch = episodeBaseMatch && titleCompatible
            val autoBindable = safeEpisodeMatch && titleScore >= 20
            val episodeBindable = safeEpisodeMatch
            Candidate(
                file = file,
                score = score,
                detail = buildDetail(episodeSame, score),
                episodeSame = episodeSame,
                autoBindable = autoBindable,
                episodeBindable = episodeBindable,
                episodeOnlyBindable = episodeBaseMatch
            )
        }.filter { it.score > 0 }
            .sortedWith(
                compareByDescending<Candidate> { it.score }
                    .thenBy(Comparators.stringComparator()) { it.file.name }
            )
    }

    fun autoBindMatch(candidates: List<Candidate>): AutoBindMatch? {
        val firstIndex = candidates.indexOfFirst { it.autoBindable || it.episodeBindable }
        val first = candidates.getOrNull(firstIndex) ?: return null
        val strictMatch = first.autoBindable && first.score >= 70
        val episodeMatch = first.episodeBindable && first.score >= 50
        if (!strictMatch && !episodeMatch) return null
        val second = candidates.getOrNull(firstIndex + 1)
        val requiredMargin = if (strictMatch) 12 else 8
        val margin = second?.let { first.score - it.score } ?: Int.MAX_VALUE
        return if (margin >= requiredMargin) AutoBindMatch(first, margin) else null
    }

    fun shouldAutoBind(candidates: List<Candidate>): Boolean = autoBindMatch(candidates) != null

    /**
     * 参考 dm-tool 的批量合并：按集数做唯一对齐，不再要求标题完全兼容。
     *
     * 只有同时满足以下条件才会返回结果，避免把不相关文件夹硬绑到剧集上：
     * - 至少 [minimumMatches] 个媒体与文件形成一对一集数关系；
     * - 每个媒体只能有一个候选，且该候选没有被其它媒体同时选中；
     * - 集数范围、重复集标记、年份、季数或特别篇冲突仍会阻止匹配。
     *
     * 单集匹配不会走这条宽松规则，仍交给 [autoBindMatch] 的标题+集数校验。
     */
    fun alignEpisodes(
        media: List<VideoData>,
        files: List<FileEntity>,
        mediaSeasonHints: List<Int?> = emptyList(),
        fileSeasonHint: Int? = null,
        excludedMedia: Set<Int> = emptySet(),
        excludedFiles: Set<String> = emptySet(),
        minimumMatches: Int = 2
    ): List<EpisodeAlignment> {
        if (media.isEmpty() || files.isEmpty()) return emptyList()
        val eligible = media.indices
            .filterNot { it in excludedMedia }
            .mapNotNull { index ->
                val candidates = match(
                    media[index],
                    files,
                    mediaSeasonHints.getOrNull(index),
                    fileSeasonHint
                ).filter {
                    it.episodeOnlyBindable && it.file.bindingKey() !in excludedFiles
                }
                if (candidates.isEmpty()) null else index to candidates
            }
        if (eligible.isEmpty()) return emptyList()

        // 同一个文件若能同时属于多个媒体，说明集数重复或媒体有歧义，不能宽松绑定。
        val fileDegree = mutableMapOf<String, Int>()
        eligible.forEach { (_, candidates) ->
            candidates.forEach { candidate ->
                val key = candidate.file.bindingKey()
                fileDegree[key] = (fileDegree[key] ?: 0) + 1
            }
        }
        val aligned = eligible.mapNotNull { (index, candidates) ->
            val unique = candidates.filter { fileDegree[it.file.bindingKey()] == 1 }
            unique.singleOrNull()?.let { EpisodeAlignment(index, it) }
        }
        return if (aligned.size >= minimumMatches) aligned else emptyList()
    }

    private fun score(
        episodeSame: Boolean?,
        seasonMismatch: Boolean,
        seasonContextConflict: Boolean,
        yearConflict: Boolean,
        videoSeason: Int?,
        fileSeason: Int?,
        titleScore: Int
    ): Int {
        var score = titleScore
        if (episodeSame != null) {
            score += if (episodeSame) 50 else -40
        }
        if (seasonMismatch || seasonContextConflict || yearConflict) {
            score -= 30
        } else if (videoSeason != null && fileSeason != null) {
            score += 10
        }
        return score.coerceAtLeast(0)
    }

    private fun titleScore(videoParsed: ParsedName, fileParsed: ParsedName): Int {
        if (videoParsed.normalized.isBlank() || fileParsed.normalized.isBlank()) return 0
        return when {
            videoParsed.normalized == fileParsed.normalized -> 35
            else -> overlapScore(videoParsed.tokens, fileParsed.tokens)
        }
    }

    private fun overlapScore(a: Set<String>, b: Set<String>): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        val common = a.intersect(b)
        if (common.isEmpty()) return 0
        return maxOf(1, (common.size * 20) / maxOf(a.size, b.size))
    }

    private fun distinctiveTitleTokens(tokens: Set<String>): Set<String> {
        return tokens.filterTo(linkedSetOf()) { token ->
            token in conflictingTitleTokens || numberedTitleTokenPattern.matches(token)
        }
    }

    private fun titleCompatible(a: Set<String>, b: Set<String>): Boolean {
        val meaningfulA = a - titleStopWords
        val meaningfulB = b - titleStopWords
        if (meaningfulA.isEmpty() || meaningfulB.isEmpty()) return false
        return meaningfulA.all { it in meaningfulB } || meaningfulB.all { it in meaningfulA }
    }

    private fun parse(name: String): ParsedName {
        val normalized = Normalizer.normalize(name, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        val base = normalized.substringAfterLast('/').substringBeforeLast('.')
        val multipleEpisodes = hasMultipleEpisodes(base)
        val compact = base
            .replace(Regex("[【】\\[\\](){}]"), " ")
            .replace(Regex("[_./\\-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val episode = extractEpisode(compact)
        val season = extractSeason(compact)
        val year = yearPattern.find(compact)?.value?.toIntOrNull()
        val titleText = compact
            .replace(chineseEpisodePattern, " ")
            .replace(chineseSeasonPattern, " ")
            .replace(seasonEpisodePattern, " ")
            .replace(episodePattern, " ")
            .replace(versionEpisodePattern, " ")
            .replace(seasonPattern, " ")
            .replace(shortSeasonPattern, " ")
            .replace(yearPattern, " ")
        val tokens = titleText.split(Regex("[\\s_./\\\\:-]+"))
            .map { it.trim() }
            .filter { token ->
                token.isNotBlank() &&
                    (token.length > 1 || token.first().code > 127) &&
                    token !in tagTokens &&
                    !token.matches(Regex("\\d+")) &&
                    !token.matches(Regex("v\\d+"))
            }
            .toSet()
        return ParsedName(
            normalized = tokens.joinToString(" "),
            episode = episode,
            season = season,
            year = year,
            tokens = tokens,
            multipleEpisodes = multipleEpisodes
        )
    }

    private fun extractEpisode(text: String): Int? {
        seasonEpisodePattern.find(text)?.groupValues?.getOrNull(2)?.toIntOrNull()?.let { return it }
        chineseEpisodePattern.find(text)?.groupValues?.getOrNull(1)?.let { parseNumber(it) }?.let { return it }
        episodePattern.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        versionEpisodePattern.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        val numbers = numberPattern.findAll(text).map { it.value }.toList()
        return numbers.singleOrNull()
            ?.takeIf { it.length <= 3 }
            ?.toIntOrNull()
    }

    private fun extractSeason(text: String): Int? {
        chineseSeasonPattern.find(text)?.groupValues?.getOrNull(1)?.let { parseNumber(it) }?.let { return it }
        seasonPattern.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        seasonEpisodePattern.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return shortSeasonPattern.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun hasMultipleEpisodes(text: String): Boolean {
        if (episodeRangePattern.containsMatchIn(text) || repeatedEpisodePattern.containsMatchIn(text)) return true
        val markerCount = seasonEpisodePattern.findAll(text).count() +
            episodePattern.findAll(text).count() +
            chineseEpisodePattern.findAll(text).count() +
            versionEpisodePattern.findAll(text).count()
        return markerCount > 1
    }

    private fun parseNumber(token: String): Int? {
        val value = SeriesKey.seasonNumberOf("第${token.replace('两', '二')}季")
        return value.takeIf { it != Int.MAX_VALUE }
    }

    private fun buildDetail(episodeSame: Boolean?, score: Int): String {
        val episode = when (episodeSame) {
            true -> "集数一致"
            false -> "集数不同"
            null -> ""
        }
        return listOf(episode, "匹配度$score").filter { it.isNotBlank() }.joinToString(" ")
    }

    private data class ParsedName(
        val normalized: String,
        val episode: Int?,
        val season: Int?,
        val year: Int?,
        val tokens: Set<String>,
        val multipleEpisodes: Boolean
    )
}
