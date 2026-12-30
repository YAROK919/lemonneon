package com.lumen.launcher.rpc

/**
 * The Discord application id in force, or an empty string when none is configured.
 *
 * No id ships in the build. An application id belongs to one Discord application, and Discord
 * answers any id it does not know with an error frame — which is indistinguishable, on screen,
 * from "presence is broken". So the launcher asks its owner for one: the value saved in
 * Settings → Внешний вид first, then the `LUMEN_DISCORD_CLIENT_ID` environment variable.
 *
 * An empty result is not an error. The presence switch stays where the user left it and
 * [DiscordRpc.connect] skips silently, so a machine without an id simply shows nothing.
 *
 * @param stored the saved id exactly as typed; a half-typed value is ignored rather than sent
 *   to Discord, because the settings field saves on every keystroke.
 * @param environment the process environment, injectable so the resolution is testable.
 */
fun discordApplicationId(
    stored: String?,
    environment: Map<String, String> = System.getenv(),
    property: String? = System.getProperty("lumen.discord.clientId"),
    defaultId: String = "",
): String = listOf(stored, property, environment["LUMEN_DISCORD_CLIENT_ID"], defaultId)
    .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
    .firstOrNull { isDiscordApplicationId(it) }
    .orEmpty()
