package com.lumen.launcher.servers

/**
 * Pure HTML parsing for `mclist.io` server cards.
 *
 * Why regex over a DOM library: the project has no HTML parser dependency, and each card is a
 * self-contained `<div class="card mclist-servercard">` with `itemprop` metadata. The host is
 * taken from the copy-to-clipboard input, which is the exact address the site hands to players.
 */
object MclistParser {

    private val cardBlock = Regex("""(?s)<div class="card mclist-servercard"[^>]*>(.*?)(?=<div class="card mclist-servercard"|\Z)""")
    private val sourceIdPattern = Regex("""href="/server/(\d+)-""")
    private val statusPattern = Regex("""itemprop="serverStatus" content="([^"]*)"""")
    private val playersPattern = Regex("""itemprop="playersOnline" content="(\d+)"""")
    private val namePattern = Regex("""(?s)<h5[^>]*itemprop="name"[^>]*>(.*?)</h5>""")
    private val descriptionPattern = Regex("""(?s)<p[^>]*itemprop="description"[^>]*>(.*?)</p>""")
    private val ipPattern = Regex("""class="mclist-servercard-ip"[^>]*value="([^"]*)"""")
    private val versionPattern = Regex("""(?s)<span class="mclist-servercard-version">(.*?)</span>""")
    private val tagPattern = Regex("""(?s)<span class="badge mclist-badge-tag">(.*?)</span>""")

    /** Extract unique, ordered rows from one `mclist.io` listing or filter page. */
    fun parseCards(html: String): List<DirectoryServer> {
        val result = ArrayList<DirectoryServer>()
        val seen = HashSet<String>()
        for (match in cardBlock.findAll(html)) {
            val block = match.groupValues[1]
            val rawIp = decode(ipPattern.find(block)?.groupValues?.getOrNull(1).orEmpty()).trim()
            val address = ServerQuery.parseAddress(rawIp) ?: continue
            if (!seen.add(address.key)) continue

            val status = decode(statusPattern.find(block)?.groupValues?.getOrNull(1).orEmpty())
            val version = decode(versionPattern.find(block)?.groupValues?.getOrNull(1).orEmpty())
                .removePrefix("Minecraft ")
                .trim()
                .ifBlank { null }
            val tags = tagPattern.findAll(block)
                .map { decode(it.groupValues[1]).trim().removePrefix("#") }
                .filter { it.isNotEmpty() }
                .toList()
            val description = decode(descriptionPattern.find(block)?.groupValues?.getOrNull(1).orEmpty()).trim()
            val name = decode(namePattern.find(block)?.groupValues?.getOrNull(1).orEmpty()).trim()

            result += DirectoryServer(
                name = name.ifBlank { address.host },
                host = address.host,
                port = address.port,
                description = description,
                version = version,
                tags = tags,
                playersOnline = playersPattern.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0,
                playersMax = 0,
                online = status.equals("Online", ignoreCase = true),
                sourceId = sourceIdPattern.find(block)?.groupValues?.getOrNull(1),
            )
        }
        return result
    }

    private fun decode(value: String): String = value
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("""<[^>]+>"""), "")
        .replace(Regex("""\s+"""), " ")
}
