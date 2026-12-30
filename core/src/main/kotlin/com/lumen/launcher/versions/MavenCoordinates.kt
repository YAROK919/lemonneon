package com.lumen.launcher.versions

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Maven coordinate of a library: `group:artifact:version[:classifier][@ext]`.
 *
 * Minecraft manifests write them as strings; the launcher needs the parts to build paths
 * (`libraries/<group with / >/<artifact>/<version>/<artifact>-<version>[-classifier].<ext>`)
 * and to resolve which classifier a platform needs.
 */
data class MavenCoordinates(
    val group: String,
    val artifact: String,
    val version: String,
    val classifier: String? = null,
    val extension: String = "jar",
) {
    /** Repository-relative path, e.g. `org/lwjgl/lwjgl/3.3.1/lwjgl-3.3.1.jar`. */
    fun artifactPath(): String {
        val fileName = buildString {
            append(artifact).append('-').append(version)
            classifier?.let { append('-').append(it) }
            append('.').append(extension)
        }
        return group.replace('.', '/') + "/" + artifact + "/" + version + "/" + fileName
    }

    /** `group:artifact:version[:classifier]` without the extension, for identity comparisons. */
    val id: String
        get() = buildString {
            append(group).append(':').append(artifact).append(':').append(version)
            classifier?.let { append(':').append(it) }
        }

    companion object {
        fun parse(raw: String): MavenCoordinates? {
            // Split off an @ext suffix first: `group:artifact:version@zip`.
            var rest = raw.trim()
            var ext = "jar"
            val at = rest.lastIndexOf('@')
            if (at > 0) {
                ext = rest.substring(at + 1)
                rest = rest.substring(0, at)
            }
            val parts = rest.split(':')
            if (parts.size < 3) return null
            return MavenCoordinates(
                group = parts[0],
                artifact = parts[1],
                version = parts[2],
                classifier = parts.getOrNull(3)?.takeIf { it.isNotEmpty() },
                extension = ext,
            )
        }
    }
}

/**
 * Renders a [MinecraftVersion] back to the JSON shape Mojang/loaders use, so an inherited
 * (loader → vanilla) version can be written to disk as a single merged JSON that the JVM
 * launch code consumes. Only the fields the launcher actually uses are emitted.
 */
object VersionJsonWriter {

    private val json = Json { prettyPrint = true }

    fun write(version: MinecraftVersion): String = json.encodeToString(MinecraftVersion.serializer(), version)

    /** Deep-merge a loader overlay onto its vanilla parent, loader wins on conflicts. */
    fun mergeLibraries(parent: List<Library>, overlay: List<Library>): List<Library> {
        val byId = LinkedHashMap<String, Library>()
        parent.forEach { lib -> byId[lib.coordinates?.id ?: lib.name] = lib }
        overlay.forEach { lib -> byId[lib.coordinates?.id ?: lib.name] = lib }
        return byId.values.toList()
    }
}

/**
 * Serializer for the polymorphic `arguments.game` / `arguments.jvm` entries.
 *
 * The JSON is either `"string"` or `{ "rules": [...], "value": "x" | ["x","y"] }`. Rather than
 * model the union with a sealed class (which would complicate the rest of the code), the
 * serializer normalises everything into [ArgumentValue].
 */
object ArgumentValueSerializer : kotlinx.serialization.KSerializer<ArgumentValue> {

    private val elementSerializer = JsonElement.serializer()

    override val descriptor: kotlinx.serialization.descriptors.SerialDescriptor =
        kotlinx.serialization.descriptors.PrimitiveSerialDescriptor(
            "com.lumen.launcher.versions.ArgumentValue",
            kotlinx.serialization.descriptors.PrimitiveKind.STRING,
        )

    override fun serialize(encoder: kotlinx.serialization.encoding.Encoder, value: ArgumentValue) {
        val jsonEncoder = encoder as? kotlinx.serialization.json.JsonEncoder
            ?: error("ArgumentValueSerializer requires a JSON encoder")
        jsonEncoder.encodeJsonElement(toJson(value))
    }

    override fun deserialize(decoder: kotlinx.serialization.encoding.Decoder): ArgumentValue {
        val jsonDecoder = decoder as? kotlinx.serialization.json.JsonDecoder
            ?: error("ArgumentValueSerializer requires a JSON decoder")
        return fromJson(jsonDecoder.decodeJsonElement())
    }

    fun toJson(value: ArgumentValue): JsonElement = when {
        value.isLiteral -> JsonPrimitive(value.value!!)
        value.rules.isEmpty() && value.values.size == 1 && value.values[0]
            .let { it.startsWith("-") || !it.contains(' ') } && value.value == null && value.values.size == 1 -> {
            // A single plain string with no rules can round-trip as a bare literal.
            JsonPrimitive(value.values.first())
        }
        else -> buildJsonObject {
            if (value.rules.isNotEmpty()) {
                put("rules", RuleListSerializer.toJson(value.rules))
            }
            if (value.values.size == 1) put("value", value.values.first())
            else put("value", JsonArray(value.values.map { JsonPrimitive(it) }))
        }
    }

    fun fromJson(element: JsonElement): ArgumentValue = when (element) {
        is JsonPrimitive -> ArgumentValue(value = element.contentOrNull ?: "")
        is JsonObject -> {
            val rawValue = element["value"]
            val values: List<String> = when (rawValue) {
                is JsonPrimitive -> listOfNotNull(rawValue.contentOrNull)
                is JsonArray -> rawValue.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                null -> emptyList()
                else -> emptyList()
            }
            val rules = RuleListSerializer.fromJson(element["rules"])
            ArgumentValue(value = null, values = values, rules = rules)
        }
        is JsonArray -> ArgumentValue(values = element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
    }
}

/** Rules list (de)serializer used by the argument serializer and the writer. */
object RuleListSerializer {

    fun toJson(rules: List<Rule>): JsonElement =
        JsonArray(rules.map { rule -> Json.encodeToJsonElement(Rule.serializer(), rule) })

    fun fromJson(element: JsonElement?): List<Rule> {
        if (element !is JsonArray) return emptyList()
        return element.mapNotNull { r ->
            runCatching { Json.decodeFromJsonElement(Rule.serializer(), r) }.getOrNull()
        }
    }
}