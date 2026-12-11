package com.example.quickupdate

import com.example.data.FormatUtils
import com.example.data.ProjectStage
import com.example.data.TrackerProject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * Deterministic, on-device Hindi (Devanagari) & Hinglish (Roman Hindi + English) parser for
 * SAMYGRAPHER Smart Quick Project Updates.
 *
 * Examples supported out of the box:
 * - "Niharika ka teaser client ko bhej diya." -> CLIENT_KO_BHEJA
 * - "Siddharth ke changes aa gaye." -> CLIENT_NE_CHANGES_DIYE (creates a new numbered change round)
 * - "Umang ke changes complete ho gaye." -> CHANGES_HO_GAYE
 * - "Aman Deep ka project close kar do." -> PROJECT_CLOSE
 * - Multi-command utterances separated by "aur", "and", ".", ",", ";"
 *
 * Safety Guarantees:
 * - If client/project identification OR workflow event is uncertain or matches multiple projects,
 *   flags `needsConfirmation = true` and provides ranked `candidateProjects` so the wrong project
 *   is NEVER updated automatically.
 */
object HindiHinglishVoiceParser {

    private val STOP_WORDS = setOf(
        "ka", "ki", "ke", "ko", "se", "me", "mein", "par", "pe", "ne", "hai", "hain", "ho",
        "gaya", "gaye", "gayi", "diya", "diye", "di", "kar", "karo", "do", "dena", "de",
        "the", "a", "an", "to", "for", "of", "is", "are", "was", "has", "have", "please",
        "bhai", "bro", "sir", "ji", "abhi", "aaj", "mera", "mere", "project", "video",
        "client", "send", "sent", "bhej", "bheja", "change", "changes", "complete", "completed",
        "done", "finish", "finished", "ready", "close", "closed", "band", "edit", "edited",
        "editing", "aa", "aaya", "aaye", "aayi", "mila", "mile", "mili", "update", "mark",
        "status", "round", "naya", "new", "dubara", "dobara", "phir", "fir"
    )

    // Devanagari -> Latin phonetic map so Hindi speech recognition output matches Roman client/project names seamlessly
    private val DEVANAGARI_TO_LATIN: Map<Char, String> = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo",
        'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au",
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "n",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "n",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh",
        'ष' to "sh", 'स' to "s", 'ह' to "h",
        '\u0958' to "q", '\u0959' to "kh", '\u095A' to "g", '\u095B' to "z",
        '\u095C' to "r", '\u095D' to "rh", '\u095E' to "f",
        'ा' to "a", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "u",
        'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
        'ं' to "n", 'ँ' to "n", 'ः' to "h", '्' to "", '\u093C' to "", 'ॉ' to "o", 'ॅ' to "e"
    )

    private val DEVANAGARI_CONSONANTS = setOf(
        'क', 'ख', 'ग', 'घ', 'ङ', 'च', 'छ', 'ज', 'झ', 'ञ',
        'ट', 'ठ', 'ड', 'ढ', 'ण', 'त', 'थ', 'द', 'ध', 'न',
        'प', 'फ', 'ब', 'भ', 'म', 'य', 'र', 'ल', 'व', 'श', 'ष', 'स', 'ह',
        '\u0958', '\u0959', '\u095A', '\u095B', '\u095C', '\u095D', '\u095E'
    )

    private val DEVANAGARI_VOWEL_SIGNS = setOf(
        'ा', 'ि', 'ी', 'ु', 'ू', 'ृ', 'े', 'ै', 'ो', 'ौ', '्', '\u093C', 'ॉ', 'ॅ'
    )

    /**
     * Parses a spoken/typed Hindi or Hinglish string that may contain one or multiple project updates.
     */
    fun parseUtterance(
        rawUtterance: String,
        projects: List<TrackerProject>,
        dateIso: String = FormatUtils.todayIso(),
        time24: String = FormatUtils.nowTime24()
    ): List<QuickUpdateEntry> {
        val cleaned = rawUtterance.trim()
        if (cleaned.isEmpty()) return emptyList()

        val segments = splitIntoCommandSegments(cleaned)
        return segments.map { segment ->
            parseSingleSegment(
                rawSegment = segment,
                projects = projects.distinctBy { it.id },
                dateIso = dateIso,
                time24 = time24
            )
        }
    }

    internal fun splitIntoCommandSegments(raw: String): List<String> {
        val normalizedSeparators = raw
            .replace("।", "\n")
            .replace(".", "\n")
            .replace(";", "\n")
            .replace(Regex("\\s+(?:aur|और|and|then|phir|fir)\\s+", RegexOption.IGNORE_CASE), "\n")

        val parts = normalizedSeparators
            .split("\n")
            .map { it.trim().trim(',', ' ') }
            .filter { it.isNotEmpty() }

        return if (parts.isEmpty()) listOf(raw.trim()) else parts
    }

    internal fun transliterateToLatin(input: String): String {
        val hasDevanagari = input.any { it in '\u0900'..'\u097F' }
        if (!hasDevanagari) return input.lowercase(Locale.ENGLISH)

        val sb = StringBuilder(input.length * 2)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch in '\u0900'..'\u097F') {
                val hasFollowingNukta = input.getOrNull(i + 1) == '\u093C'
                val mapped = if (hasFollowingNukta) {
                    when (ch) {
                        'क' -> "q"
                        'ख' -> "kh"
                        'ग' -> "g"
                        'ज' -> "z"
                        'ड' -> "r"
                        'ढ' -> "rh"
                        'फ' -> "f"
                        else -> DEVANAGARI_TO_LATIN[ch] ?: ""
                    }
                } else {
                    DEVANAGARI_TO_LATIN[ch] ?: ""
                }
                sb.append(mapped)
                val nextIdx = if (hasFollowingNukta) i + 2 else i + 1
                // Add inherent 'a' after a Devanagari consonant when followed by another consonant (not halant/matra/space)
                if (ch in DEVANAGARI_CONSONANTS) {
                    val next = input.getOrNull(nextIdx)
                    if (next != null && next !in DEVANAGARI_VOWEL_SIGNS && next in '\u0900'..'\u097F' && next != 'ं' && next != 'ँ') {
                        sb.append('a')
                    }
                }
                i = nextIdx
            } else {
                sb.append(ch.lowercaseChar())
                i++
            }
        }
        return sb.toString()
    }

    internal fun normalizeText(input: String): String {
        val latin = transliterateToLatin(input)
        return latin
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Detects the intended workflow stage from Hindi/Hinglish phrases.
     * Order matters: check "changes complete / ho gaye" BEFORE generic "changes" so
     * "Umang ke changes complete ho gaye" never gets misclassified as CLIENT_NE_CHANGES_DIYE!
     */
    internal fun detectWorkflowStage(rawSegment: String): ProjectStage? {
        val norm = normalizeText(rawSegment)
        if (norm.isEmpty()) return null

        // 1. PROJECT_CLOSE ("Aman Deep ka project close kar do", "close ho gaya", "band kar do")
        if (
            containsAnyPhrase(
                norm,
                "project close", "close kar", "close ho", "closed", "kloz", "kloj",
                "band kar", "band ho", "final close", "finalize", "finish project"
            ) || hasStandaloneWord(norm, "close")
        ) {
            return ProjectStage.PROJECT_CLOSE
        }

        // 2. CHANGES_HO_GAYE ("Umang ke changes complete ho gaye", "changes ho gaye", "changes done")
        val mentionsChanges = containsAnyPhrase(
            norm,
            "change", "changes", "chenj", "chenjes", "revision", "revisions", "correction", "corrections"
        )
        val mentionsCompletion = containsAnyPhrase(
            norm,
            "complete", "completed", "komplit", "ho gaye", "ho gaya", "ho gayi", "done",
            "finish", "finished", "clear", "cleared", "ready", "kar diye", "kar diya", "solve", "fixed"
        )
        if (mentionsChanges && mentionsCompletion) {
            return ProjectStage.CHANGES_HO_GAYE
        }

        // 3. CLIENT_NE_CHANGES_DIYE ("Siddharth ke changes aa gaye", "changes diye", "changes mile")
        if (
            mentionsChanges && (
                containsAnyPhrase(
                    norm,
                    "aa gaye", "aa gaya", "aa gayi", "aaye", "aaya", "diye", "diya", "di",
                    "mile", "mila", "mili", "bata", "bheje", "given", "requested", "new", "naya", "dobara", "dubara"
                ) || !mentionsCompletion
            )
        ) {
            return ProjectStage.CLIENT_NE_CHANGES_DIYE
        }

        // 4. CLIENT_KO_BHEJA ("Niharika ka teaser client ko bhej diya", "bhej diya", "sent to client")
        if (
            containsAnyPhrase(
                norm,
                "client ko bhej", "client ko bheja", "bhej diya", "bhej di", "bheja", "bhejna",
                "send kar", "sent to client", "sent", "deliver", "delivered", "share kar", "shared"
            )
        ) {
            return ProjectStage.CLIENT_KO_BHEJA
        }

        // 5. EDITED ("edit ho gaya", "editing complete", "edited")
        if (
            containsAnyPhrase(
                norm,
                "edited", "edit ho", "editing ho", "editing complete", "editing done",
                "edit complete", "edit done", "edit kar diya", "edit finish"
            )
        ) {
            return ProjectStage.EDITED
        }

        return null
    }

    private data class ScoredProject(
        val project: TrackerProject,
        val totalScore: Int,
        val clientScore: Int,
        val projectScore: Int
    )

    private fun parseSingleSegment(
        rawSegment: String,
        projects: List<TrackerProject>,
        dateIso: String,
        time24: String
    ): QuickUpdateEntry {
        val detectedStage = detectWorkflowStage(rawSegment)
        val normSegment = normalizeText(rawSegment)
        val compactSegment = normSegment.replace(" ", "")
        val queryTokens = normSegment.split(" ").filter { it.length >= 2 && it !in STOP_WORDS }

        if (projects.isEmpty()) {
            return QuickUpdateEntry(
                source = QuickUpdateSource.VOICE,
                rawUtterance = rawSegment,
                targetStage = detectedStage,
                needsConfirmation = true,
                uncertaintyReason = "Abhi koi project saved nahi hai.",
                dateIso = dateIso,
                time24 = time24
            )
        }

        val scored = projects.map { project ->
            scoreProjectMatch(
                project = project,
                normSegment = normSegment,
                compactSegment = compactSegment,
                queryTokens = queryTokens,
                targetStage = detectedStage
            )
        }.filter { it.totalScore > 0 }
            .sortedWith(
                compareByDescending<ScoredProject> { it.totalScore }
                    .thenByDescending { it.projectScore }
                    .thenByDescending { it.clientScore }
                    .thenBy { if (it.project.stageEnum() == ProjectStage.PROJECT_CLOSE) 1 else 0 }
                    .thenByDescending { it.project.editedSortKey() }
            )

        if (scored.isEmpty()) {
            val fallbackCandidates = projects
                .filter { it.stageEnum() != ProjectStage.PROJECT_CLOSE }
                .ifEmpty { projects }
                .take(8)
            return QuickUpdateEntry(
                source = QuickUpdateSource.VOICE,
                rawUtterance = rawSegment,
                selectedProjectId = "",
                candidateProjects = fallbackCandidates,
                targetStage = detectedStage,
                needsConfirmation = true,
                uncertaintyReason = if (detectedStage == null) {
                    "Client/project aur status dono unclear hain — niche se select karke confirm karein."
                } else {
                    "Exact client ya project match nahi mila — sahi project select karein."
                },
                dateIso = dateIso,
                time24 = time24
            )
        }

        val top = scored.first()
        val second = scored.getOrNull(1)

        // Check if multiple projects match closely (e.g., same client has 2 active projects and no specific video name spoken)
        val closeTies = scored.filter { candidate ->
            candidate.totalScore >= top.totalScore - 15 && candidate.totalScore >= 35
        }
        val isAmbiguousProject = closeTies.size > 1 && (second != null && (top.totalScore - second.totalScore) < 20)
        val isWeakMatch = top.totalScore < 45
        val isStageMissing = detectedStage == null

        val needsConfirm = isAmbiguousProject || isWeakMatch || isStageMissing
        val selectedId = if (isAmbiguousProject || isWeakMatch) "" else top.project.id
        val isDirectClose = detectedStage == ProjectStage.PROJECT_CLOSE &&
            top.project.stageEnum().canDirectClose()

        val reason = when {
            isStageMissing -> "Project mila (${top.project.client} • ${top.project.projectName}), par action clear nahi hai — status select karein."
            isAmbiguousProject -> "Ek se zyada projects match hue hain (${closeTies.size}) — sahi project select karke confirm karein."
            isWeakMatch -> "Match 100% sure nahi hai — confirm karein ya sahi project chunein."
            else -> ""
        }

        val candidates = if (needsConfirm) {
            (closeTies.map { it.project } + scored.take(6).map { it.project }).distinctBy { it.id }
        } else {
            scored.take(4).map { it.project }
        }

        return QuickUpdateEntry(
            source = QuickUpdateSource.VOICE,
            rawUtterance = rawSegment,
            selectedProjectId = selectedId,
            candidateProjects = candidates,
            targetStage = detectedStage,
            isDirectClose = isDirectClose,
            needsConfirmation = needsConfirm,
            uncertaintyReason = reason,
            dateIso = dateIso,
            time24 = time24,
            confirmedByUser = !needsConfirm
        )
    }

    private fun scoreProjectMatch(
        project: TrackerProject,
        normSegment: String,
        compactSegment: String,
        queryTokens: List<String>,
        targetStage: ProjectStage?
    ): ScoredProject {
        val normClient = normalizeText(project.client)
        val compactClient = normClient.replace(" ", "")
        val clientTokens = normClient.split(" ").filter { it.length >= 2 }

        val normProjName = normalizeText(project.projectName)
        val projTokens = normProjName.split(" ").filter { it.length >= 2 && it !in STOP_WORDS }

        var clientScore = 0
        if (normClient.length >= 3 && containsWholePhrase(normSegment, normClient)) {
            clientScore += 70
        } else if (compactClient.length >= 4 && compactSegment.contains(compactClient)) {
            // Handles "Amandeep" matching "Aman Deep"
            clientScore += 65
        } else {
            var matchedClientTokens = 0
            for (cTok in clientTokens) {
                if (cTok.length < 3) continue
                val exact = queryTokens.any { it == cTok }
                val fuzzy = !exact && queryTokens.any { isFuzzyTokenMatch(it, cTok) }
                if (exact) {
                    clientScore += 38
                    matchedClientTokens++
                } else if (fuzzy) {
                    clientScore += 28
                    matchedClientTokens++
                }
            }
            if (clientTokens.size > 1 && matchedClientTokens == clientTokens.size) {
                clientScore += 18
            }
        }

        var projectScore = 0
        if (normProjName.length >= 4 && containsWholePhrase(normSegment, normProjName)) {
            projectScore += 55
        } else {
            for (pTok in projTokens) {
                if (pTok.length < 3) continue
                val exact = queryTokens.any { it == pTok }
                val fuzzy = !exact && queryTokens.any { isFuzzyTokenMatch(it, pTok) }
                if (exact) {
                    projectScore += 26
                } else if (fuzzy) {
                    projectScore += 18
                }
            }
        }

        // Require at least a client or project name match before applying stage relevance bonuses
        if (clientScore == 0 && projectScore == 0) {
            return ScoredProject(project, 0, 0, 0)
        }

        var stageBonus = 0
        val currentStage = project.stageEnum()
        if (targetStage != null) {
            stageBonus = when (targetStage) {
                ProjectStage.EDITED -> if (currentStage == ProjectStage.EDITING_CHAL_RAHI_HAI) 12 else 0
                ProjectStage.CLIENT_KO_BHEJA -> when (currentStage) {
                    ProjectStage.EDITED -> 14
                    ProjectStage.CHANGES_HO_GAYE -> 10
                    ProjectStage.EDITING_CHAL_RAHI_HAI -> 4
                    else -> 0
                }
                ProjectStage.CLIENT_NE_CHANGES_DIYE -> when (currentStage) {
                    ProjectStage.CLIENT_KO_BHEJA -> 14
                    ProjectStage.CHANGES_HO_GAYE -> 12
                    ProjectStage.CLIENT_NE_CHANGES_DIYE -> 10
                    ProjectStage.EDITED -> 4
                    else -> 0
                }
                ProjectStage.CHANGES_HO_GAYE -> if (currentStage == ProjectStage.CLIENT_NE_CHANGES_DIYE) 16 else 0
                ProjectStage.PROJECT_CLOSE -> when (currentStage) {
                    ProjectStage.CHANGES_HO_GAYE -> 14
                    ProjectStage.CLIENT_KO_BHEJA -> 12
                    ProjectStage.EDITED -> 8
                    ProjectStage.PROJECT_CLOSE -> -20
                    else -> 4
                }
                ProjectStage.EDITING_CHAL_RAHI_HAI -> 0
            }
        }
        // Strongly deprioritize already-closed projects unless user explicitly asks to add a change round
        if (currentStage == ProjectStage.PROJECT_CLOSE && targetStage != ProjectStage.CLIENT_NE_CHANGES_DIYE) {
            stageBonus -= 18
        }

        val total = (clientScore + projectScore + stageBonus).coerceAtLeast(1)
        return ScoredProject(project, total, clientScore, projectScore)
    }

    private fun containsAnyPhrase(normText: String, vararg phrases: String): Boolean {
        return phrases.any { phrase -> containsWholePhrase(normText, phrase) }
    }

    private fun containsWholePhrase(normText: String, phrase: String): Boolean {
        val padded = " $normText "
        return padded.contains(" $phrase ")
    }

    private fun hasStandaloneWord(normText: String, word: String): Boolean {
        return " $normText ".contains(" $word ")
    }

    internal fun isFuzzyTokenMatch(a: String, b: String): Boolean {
        if (a == b) return true
        if (min(a.length, b.length) < 4) return false
        if (abs(a.length - b.length) > 2) return false
        val maxDist = if (min(a.length, b.length) >= 6) 2 else 1
        return levenshteinDistance(a, b) <= maxDist
    }

    private fun levenshteinDistance(s: String, t: String): Int {
        val m = s.length
        val n = t.length
        val prev = IntArray(n + 1) { it }
        val curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            for (j in 1..n) {
                val cost = if (s[i - 1] == t[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost
                )
            }
            System.arraycopy(curr, 0, prev, 0, n + 1)
        }
        return prev[n]
    }
}
