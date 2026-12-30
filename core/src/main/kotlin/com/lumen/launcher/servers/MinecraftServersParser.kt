package com.lumen.launcher.servers

/** Pure HTML parsing for the `minecraftservers.org` listing and detail pages. */
object MinecraftServersParser {

    private val listingBlock = Regex("""(?s)<div data-id="(\d+)" class="server-listing[^"]*">(.*?)(?=<div data-ID="|<div data-id="|\Z)""")
    private val desktopBlock = Regex("""(?s)<div class="d-none d-lg-block">(.*?)<div class="d-lg-none""")
    private val namePattern = Regex("""(?s)<div class="col-md-48 name">\s*<a href="/server/\d+">(.*?)</a>""")
    private val urlPattern = Regex("""(?s)<div class="url">(.*?)</div>""")
    private val playersPattern = Regex("""(?s)<div class="value">(\d+)\s*/\s*(\d+)</div>""")
    private val statusPattern = Regex("""(?s)<div class="value (online|offline)">""")
    private val iconPattern = Regex("""(?s)https://status\.minecraftservers\.org/icon/\d+\.png""")
    private val versionPattern = Regex("""(?s)<div[^>]*>Version</div>\s*<div[^>]*>.*?>(.*?)</a>""")
    private val versionPlainPattern = Regex("""(?s)<div[^>]*>Version</div>\s*<div[^>]*>(.*?)</div>""")
    private val tagsPattern = Regex("""(?s)<div class="row tags">.*?<div class="buttons">(.*?)</div>""")
    private val tagLinkPattern = Regex("""(?s)<a[^>]*>(.*?)</a>""")
    private val descPattern = Regex("""(?s)<p class="desc">(.*?)</p>""")
    private val linkPattern = Regex("""(?s)<a href="(/index/\d+|/type/[^"]+|/version/[^"]+)""")

    /** Extract unique, ordered listing rows from one index or filter page. */
    fun parseListings(html: String): List<DirectoryServer> {
        val result = ArrayList<DirectoryServer>()
        val seen = HashSet<String>()
        for (match in listingBlock.findAll(html)) {
            val id = match.groupValues[1]
            val block = desktopBlock.find(match.groupValues[2])?.groupValues[1] ?: match.groupValues[2]
            val name = decode(namePattern.find(block)?.groupValues[1].orEmpty()).trim()
            val rawUrl = decode(urlPattern.find(block)?.groupValues[1].orEmpty()).trim()
            val address = ServerQuery.parseAddress(rawUrl) ?: continue
            val players = playersPattern.find(block)
            val online = statusPattern.containsMatchIn(block)
            val key = address.key
            if (!seen.add(key)) continue
            result += DirectoryServer(
                name = name.ifBlank { address.host },
                host = address.host,
                port = address.port,
                description = "",
                playersOnline = players?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0,
                playersMax = players?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0,
                online = online,
                sourceId = id,
                iconUrl = iconPattern.find(block)?.value,
            )
        }
        return result
    }

    /** Best-effort version/tags/description extraction from a server detail page. */
    fun parseDetails(html: String): Details {
        val version = decode(
            versionPattern.find(html)?.groupValues?.getOrNull(1)
                ?: versionPlainPattern.find(html)?.groupValues?.getOrNull(1).orEmpty(),
        ).trim().ifBlank { null }
        val tags = tagsPattern.find(html)?.groupValues?.getOrNull(1)
            ?.let { raw -> tagLinkPattern.findAll(raw).map { decode(it.groupValues[1]).trim() }.filter { it.isNotEmpty() }.toList() }
            ?: emptyList()
        val desc = descPattern.find(html)?.groupValues?.getOrNull(1)
            ?.let { decode(it.replace(Regex("""<br\s*/?>"""), "\n")).trim() }
            ?: ""
        return Details(version, tags, desc)
    }

    /** Available filter links on a page, used to discover category-specific queries. */
    fun parseFilterLinks(html: String): List<String> =
        linkPattern.findAll(html).map { it.groupValues[1] }.toSet().toList()

    data class Details(
        val version: String?,
        val tags: List<String>,
        val description: String,
    )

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
