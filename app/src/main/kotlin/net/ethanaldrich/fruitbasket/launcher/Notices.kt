package net.ethanaldrich.fruitbasket.launcher

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.ethanaldrich.fruitbasket.library.counted

/**
 * assets/licenses/notices.json (schema 1), written by scripts/gen-licences.py (shared with
 * fruit-basket-ios) and checked by CI: every crate, core, Maven module, font and the data
 * compiled into the cores, each with its full licence texts, deduplicated by id.
 */
@Serializable
data class Notices(val schema: Int, val entries: List<Entry>, val texts: Map<String, String>) {
    @Serializable
    data class Entry(
        val name: String,
        val versions: List<String>,
        /** The SPDX expression the package declares. */
        val licence: String,
        /** The licence(s) whose text is shipped, when the expression offers a choice. */
        val chosen: String,
        val copyright: List<String>,
        val texts: List<String>,
        val notices: List<String>,
        /** The fruits that link it; empty for the app's own. */
        val usedBy: List<String>,
        val kind: String,
        val credit: String? = null,
        val root: Boolean = false,
    )

    /**
     * One row of the Licences screen (UI-SPEC 3.6, About): the name with the licence shipped;
     * opened, the facts (versions, SPDX expression, the cores that use it), the copyright lines,
     * the credit, then each licence and NOTICE text. On Android a Maven group gathers its modules
     * into one row, listing each module's version.
     */
    data class Row(
        val key: String,
        val title: String,
        val licence: String,
        val facts: List<String>,
        val copyright: List<String>,
        val credit: String?,
        val texts: List<String>,
        val notices: List<String>,
    )

    data class Section(val title: String, val rows: List<Row>)

    /** The sections in the generator's kind order; an empty one is left out. */
    fun sections(): List<Section> {
        val byKind = entries.groupBy { it.kind }
        fun text(ids: List<String>) = ids.distinct().map { texts.getValue(it) }
        fun row(e: Entry) = Row(e.name, e.name, e.chosen, facts(e), e.copyright, e.credit, text(e.texts), text(e.notices))
        val maven = byKind["maven"].orEmpty().groupBy { it.name.substringBefore(':') }.map { (group, es) ->
            Row(
                key = group,
                title = group,
                licence = es.map { it.chosen }.distinct().joinToString(", ") + " · " + counted(es.size, "module"),
                facts = es.map { "${it.name.substringAfter(':')} ${it.versions.joinToString(", ")}" } +
                    "Licence: " + es.map { it.licence }.distinct().joinToString(", "),
                copyright = es.flatMap { it.copyright }.distinct(),
                credit = null,
                texts = text(es.flatMap { it.texts }),
                notices = text(es.flatMap { it.notices }),
            )
        }
        return listOf(
            Section("Fruit Basket", byKind["core"].orEmpty().map(::row)),
            Section("Rust standard library", byKind["std"].orEmpty().map(::row)),
            Section("Libraries", byKind["crate"].orEmpty().map(::row)),
            Section("Data", byKind["data"].orEmpty().map(::row)),
            Section("Fonts", byKind["font"].orEmpty().map(::row)),
            Section("Maven libraries", maven),
        ).filter { it.rows.isNotEmpty() }
    }

    private fun facts(e: Entry): List<String> = listOfNotNull(
        e.versions.takeIf { it.isNotEmpty() }?.let { vs -> (if (vs.size == 1) "Version " else "Versions ") + vs.joinToString(", ") },
        "Licence: " + e.licence + (if (e.chosen != e.licence) ", used under ${e.chosen}" else ""),
        usedBy(e)?.let { "Used by $it" },
    )

    /** A crate no core links is the app's own (jni, minisign-verify); cores, std and fonts say nothing. */
    private fun usedBy(e: Entry): String? = when {
        e.kind == "core" || e.usedBy.isEmpty() -> if (e.kind == "crate") "the app" else null
        e.usedBy.size == coreCount -> "every core"
        else -> e.usedBy.joinToString(", ")
    }

    private val coreCount get() = entries.count { it.kind == "core" && !it.root }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): Notices = json.decodeFromString(serializer(), text)

        /** A line that starts its own line even inside a paragraph: a list item or a copyright. */
        private val keepBreak = Regex("""^(\d+\.|\([a-z0-9]+\)|[-*•]|Copyright\b|\(c\)\s|©)""", RegexOption.IGNORE_CASE)

        /**
         * A licence text for a phone's width: the files are hard-wrapped near 80 columns, which a
         * narrow screen wraps a second time. Each paragraph's lines are joined, except before a
         * list item or a copyright line; blank lines stay.
         */
        fun reflow(text: String): String = text.trimEnd().split(Regex("\n\\s*\n")).joinToString("\n\n") { para ->
            val out = StringBuilder()
            for (raw in para.lines()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                if (out.isNotEmpty()) out.append(if (keepBreak.containsMatchIn(line)) "\n" else " ")
                out.append(line)
            }
            out.toString()
        }
    }
}
