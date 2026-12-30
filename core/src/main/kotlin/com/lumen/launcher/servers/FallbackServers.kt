package com.lumen.launcher.servers

/**
 * Offline fallback catalog of 46 addresses verified online against `api.mcsrvstat.us/3`.
 *
 * The live index is the primary source; this list only keeps the server browser usable when
 * the index is temporarily down or the machine has no network. Every address here answers the
 * Minecraft status protocol, so the live ping path still produces real player counts and MOTDs.
 */
object FallbackServers {

    private data class Seed(
        val name: String,
        val host: String,
        val description: String,
        val version: String? = null,
        val tags: List<String> = emptyList(),
    )

    private val seeds: List<Seed> = listOf(
        Seed("Hypixel", "mc.hypixel.net", "Крупнейшая сеть мини-игр: BedWars, SkyBlock, PvP.", "1.8–1.21", listOf("BedWars", "SkyBlock", "Mini-games")),
        Seed("CubeCraft Games", "play.cubecraft.net", "Мини-игры и SkyWars, регион EU.", "1.8–1.21", listOf("SkyWars", "EggWars", "Mini-games")),
        Seed("2b2t", "connect.2b2t.org", "Анархия без правил, старейший сервер выживания.", "1.21", listOf("Anarchy", "Survival")),
        Seed("Wynncraft", "play.wynncraft.com", "Большая RPG-сеть с собственным миром и квестами.", "1.20–1.21", listOf("RPG", "MMO", "Quests")),
        Seed("Pika Network", "play.pika-network.net", "Мини-игры, BedWars и SkyBlock на сети с SRV.", "1.8–1.21", listOf("BedWars", "SkyBlock", "Factions")),
        Seed("JartexNetwork", "play.jartexnetwork.com", "Мини-игры, SMP и режимы выживания.", "1.8–1.21", listOf("BedWars", "Prison", "SkyBlock")),
        Seed("Mineplex", "mc.mineplex.com", "Классическая сеть мини-игр и цифровых миров.", "1.8–1.21", listOf("Mini-games", "Survival Games")),
        Seed("InsanityCraft", "play.insanitycraft.net", "Сервер выживания и мини-игр для 1.8–1.21.", "1.8–1.21", listOf("Survival", "SkyBlock")),
        Seed("MinecraftOnline", "minecraftonline.com", "Классический сервер выживания без грифинга.", "1.20", listOf("Survival", "Classic")),
        Seed("Complex Gaming", "play.mc-complex.com", "Pixelmon, SkyFactory и сборки модов.", "1.21", listOf("Pixelmon", "Modded", "SkyBlock")),
        Seed("Funtime", "play.funtime.su", "Крупный русскоязычный проект с мини-играми и выживанием.", "1.8–1.21", listOf("Mini-games", "Survival", "RU")),
        Seed("FreshSMP", "play.freshsmp.fun", "Публичный SMP для Java и Bedrock, выживание и Lifesteal.", "1.21", listOf("SMP", "Survival", "Lifesteal")),
        Seed("AppleMC", "play.applemc.fun", "Выживание, приватные миры и ивенты.", "1.21", listOf("Survival", "SMP")),
        Seed("BlossomCraft", "play.blossomcraft.org", "Дружелюбное выживание, приваты и экономика.", "1.21", listOf("Survival", "SMP")),
        Seed("MellowCraft", "play.mellowcraft.org", "Спокойный SMP без грифинга.", "1.21", listOf("SMP", "Survival")),
        Seed("MysticMC", "org.MysticMC.co", "Сеть выживания и мини-игр.", "1.21", listOf("Survival", "Mini-games")),
        Seed("EarthMC", "play.earthmc.net", "Геополитический сервер на карте Земли.", "1.21", listOf("Earth", "Towny", "Survival")),
        Seed("MineWind", "mc.minewind.com", "Сетевой сервер с выживанием и кланами.", "1.21", listOf("Survival", "Factions")),
        Seed("OPBlocks", "play.opblocks.com", "SkyBlock, Prison и мини-игры.", "1.21", listOf("SkyBlock", "Prison")),
        Seed("Purple Prison", "play.purpleprison.org", "Классический Prison с шахтами и рангами.", "1.21", listOf("Prison")),
        Seed("HolyWorld", "play.holyworld.ru", "Русскоязычный сервер выживания и мини-игр.", "1.21", listOf("Survival", "RU")),
        Seed("Discord.SU", "play.discord.su", "Русскоязычная сеть мини-игр и выживания.", "1.21", listOf("Mini-games", "RU")),
        Seed("Complex Gaming Hub", "hub.mc-complex.com", "Хаб сети Complex Gaming со сборками.", "1.21", listOf("Hub", "Modded")),
        Seed("Complex Gaming (org)", "org.mc-complex.com", "Pixelmon, SkyFactory и моды.", "1.21", listOf("Pixelmon", "Modded")),
        Seed("OPBlocks Hub", "hub.opblocks.com", "Вход в режимы OPBlocks: SkyBlock и Prison.", "1.21", listOf("SkyBlock", "Prison")),
        Seed("ManaCube", "hub.manacube.com", "SkyBlock, Parkour, Prison и мини-игры.", "1.21", listOf("SkyBlock", "Parkour", "Prison")),
        Seed("Lifesteal", "play.lifesteal.net", "Lifesteal SMP с PvP и кланами.", "1.21", listOf("Lifesteal", "SMP", "PvP")),
        Seed("BagelSMP", "mcs.bagelsmp.com", "Крупный SMP с выживанием и ивентами.", "1.21", listOf("SMP", "Survival")),
        Seed("BlossomCraft (ms)", "ms.blossomcraft.org", "Выживание и сообщество BlossomCraft.", "1.21", listOf("Survival", "SMP")),
        Seed("MellowCraft (ms)", "mcs.mellowcraft.org", "Спокойный SMP MellowCraft.", "1.21", listOf("SMP", "Survival")),
        Seed("CobbleGalaxy", "hub.cobblegalaxy.com", "Cobblemon и приключения на покемонах.", "1.21", listOf("Cobblemon", "Pixelmon")),
        Seed("SnailCraft", "ms.snailcraftmc.com", "Неспешное выживание и строительство.", "1.21", listOf("Survival", "Building")),
        Seed("MinePiece", "mc.minepiece.net", "Сеть с выживанием, приватами и экономикой.", "1.21", listOf("Survival", "Towny")),
        Seed("Twenture Network", "org.twenture.net", "Приключения, RPG и мини-игры.", "1.21", listOf("RPG", "Adventure")),
        Seed("ZetrexMC Network", "top.zetrex.net", "SkyBlock, Prison и выживание.", "1.21", listOf("SkyBlock", "Prison")),
        Seed("TalonMC", "org.talonmc.net", "Сетевой SMP с кланами и PvP.", "1.21", listOf("SMP", "PvP")),
        Seed("Cobblemon Delta", "play.cobblemondelta.com", "Cobblemon-сервер с миром покемонов.", "1.21", listOf("Cobblemon", "Survival")),
        Seed("Bohol Network", "play.boholmc.net", "Мини-игры и выживание.", "1.21", listOf("Mini-games", "Survival")),
        Seed("Havoc Games", "go.havoc.games", "PvP-мини-игры и арены.", "1.21", listOf("PvP", "Mini-games")),
        Seed("RainyDay", "ms.rainyday.gg", "Уютный SMP с выживанием.", "1.21", listOf("SMP", "Survival")),
        Seed("LifeSteal SMP", "ms.lifestealsmp.com", "Lifesteal-выживание с дуэлями.", "1.21", listOf("Lifesteal", "SMP")),
        Seed("MineMalia Network", "play.minemalia.net", "Сеть с мини-играми и выживанием.", "1.21", listOf("Mini-games", "Survival")),
        Seed("LemonCloud", "one.lemoncloud.net", "Кластер мини-игр и SMP.", "1.21", listOf("Mini-games", "SMP")),
        Seed("Lord Of The Craft", "mc.lotc.co", "Ролевой сервер Средиземья.", "1.21", listOf("RPG", "Roleplay")),
        Seed("DiplomaticaMC", "diplomaticamc.com", "Геополитика и дипломатия на карте Земли.", "1.21", listOf("Earth", "Towny")),
        Seed("ArchMC", "arch.mc", "Анархия и выживание с историей.", "1.21", listOf("Anarchy", "Survival")),
    )

    val entries: List<DirectoryServer> = seeds.map { seed ->
        DirectoryServer(
            name = seed.name,
            host = seed.host,
            description = seed.description,
            version = seed.version,
            tags = seed.tags,
            online = true,
        )
    }
}

