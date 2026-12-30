package com.lumen.launcher

import com.lumen.launcher.db.Database
import com.lumen.launcher.db.Db
import com.lumen.launcher.downloader.Downloader
import com.lumen.launcher.instances.InstanceService
import com.lumen.launcher.java.RuntimeManager
import com.lumen.launcher.servers.ServerList
import com.lumen.launcher.versions.VersionInstaller
import com.lumen.launcher.versions.VersionRepository
import com.lumen.launcher.util.AppPaths
import com.lumen.launcher.util.Files2
import com.lumen.launcher.util.Log
import com.lumen.launcher.util.UrlSafety
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Manual service locator (no DI framework — the spec says so unless justified).
 *
 * Objects register a factory keyed by type; the UI asks for what it needs lazily. Everything
 * that touches the network or disk is created once and shared.
 *
 * The two invariants that matter:
 * 1. **[HttpClient] is registered exactly once.** Manifests, mods, auth, loaders and updates
 *    all resolve the same instance, so the process has one connection pool and one retry
 *    policy. A second client would mean a second pool, and rate-limited endpoints notice.
 * 2. **[Db] is registered exactly once.** One connection in WAL mode, no second handle to
 *    exhaust the same lock from.
 *
 * Every other service takes its collaborators as constructor parameters and receives them from
 * the registry through the factories below, so no subsystem constructs or discovers its own
 * dependencies. What is *not* registered here is registration-free by design (see
 * `LauncherServices.registerAll` in the desktop composition root for the desktop-only
 * services).
 */
object ServiceRegistry {

    private val factories = LinkedHashMap<Class<*>, () -> Any>()
    private val pendingTypes = HashSet<Class<*>>()
    private val singletons = HashMap<Class<*>, Any>()
    private var configured = false

    private val log = Log.get("ServiceRegistry")

    inline fun <reified T> register(noinline factory: () -> T) {
        register(T::class.java, factory)
    }

    fun <T> register(type: Class<T>, factory: () -> T) {
        require(!pendingTypes.contains(type)) {
            "${type.simpleName} already registered."
        }
        require(!singletons.containsKey(type)) {
            "${type.simpleName} already resolved; register it before first use."
        }
        factories[type] = { factory() as Any }
        pendingTypes.add(type)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> get(type: Class<T>): T = synchronized(this) {
        if (!configured) defaultConfig()
        singletons.getOrPut(type) {
            val factory = factories[type]
                ?: error("No factory registered for ${type.simpleName}")
            factory()
        } as T
    }

    inline fun <reified T> resolve(): T = get(T::class.java)

    /**
     * Replace an already-built singleton with a freshly built one.
     *
     * Needed when a service caches a value that the user can change at runtime (the
     * CurseForge API key is the only one): closing the old instance and re-running the
     * registered factory must not disturb the other services, so the client and the database
     * are simply not touched.
     */
    fun <T> replace(type: Class<T>, factory: () -> T) {
        synchronized(this) {
            if (!configured) defaultConfig()
            singletons.remove(type)?.let { old ->
                runCatching {
                    (old as? AutoCloseable)?.close()
                    (old as? HttpClient)?.close()
                }
            }
            pendingTypes.remove(type)
            factories[type] = { factory() as Any }
            pendingTypes.add(type)
        }
    }

    /** Number of registered factories (built or not). Exposed for a startup log line. */
    fun registeredCount(): Int = synchronized(this) {
        if (!configured) defaultConfig()
        factories.size
    }

    fun clear() {
        synchronized(this) {
            singletons.values.forEach { instance ->
                runCatching {
                    (instance as? AutoCloseable)?.close()
                    (instance as? HttpClient)?.close()
                }
            }
            singletons.clear()
            factories.clear()
            pendingTypes.clear()
            // The `Database` object memoises its handle, so closing the singleton alone would
            // leave it pointing at a dead connection; drop that too, so a later `get()` opens
            // a fresh one instead of handing out a closed socket.
            runCatching { Database.close() }
            configured = false
        }
    }

    private fun defaultConfig() {
        configured = true

        register<Json> {
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
                encodeDefaults = true
                prettyPrint = false
                isLenient = true
            }
        }

        // --- HTTP ---
        register(HttpClient::class.java) {
            val json = resolve<Json>()
            HttpClient(OkHttp) {
                expectSuccess = false
                install(ContentNegotiation) { json(json) }
                install(HttpTimeout) {
                    requestTimeoutMillis = 60_000
                    connectTimeoutMillis = 20_000
                    socketTimeoutMillis = 60_000
                }
                install(HttpRequestRetry) {
                    retryOnServerErrors(maxRetries = 3)
                    retryOnException(maxRetries = 3, retryOnTimeout = true)
                    exponentialDelay()
                }
                engine {
                    config {
                        followRedirects(true)
                        followSslRedirects(false)
                        retryOnConnectionFailure(true)
                        connectionPool(ConnectionPool(8, 60, TimeUnit.SECONDS))
                        addNetworkInterceptor(ssrfRedirectGuard())
                    }
                }
            }
        }

        // --- database ---
        // Registered here, not in the desktop module: the schema lives with the domain, and
        // the registry is what guarantees a single connection. WAL + `busy_timeout` are set by
        // `Db`'s initializer, so a second handle would be a second writer on the same file.
        register(Db::class.java) { Database.get() }

        // --- paths ---
        // `AppPaths` is an object, so the value is its own singleton; registering it keeps the
        // locator's rule "every shared service comes from here" without a special case.
        register(AppPaths::class.java) {
            AppPaths.also { runCatching { Files2.ensureDir(it.root) } }
        }

    }

    /**
     * Block SSRF redirects and DNS rebinding from public HTTPS origins into loopback/private
     * subnets while keeping intentional local loopback requests (tests / local dev) working.
     */
    private fun ssrfRedirectGuard(): Interceptor = Interceptor { chain ->
        val originalUrl = chain.call().request().url
        val currentUrl = chain.request().url
        val originalIsLoopback = UrlSafety.isLoopbackHost(originalUrl.host)
        if (!originalIsLoopback) {
            if (originalUrl.isHttps && !currentUrl.isHttps) {
                throw IOException("Blocked HTTPS-to-HTTP redirect downgrade to ${currentUrl.host}.")
            }
            if (UrlSafety.isBlockedHost(currentUrl.host)) {
                throw IOException("Blocked request to private or loopback host: ${currentUrl.host}.")
            }
            val connection = chain.connection()
            val isDirect = connection?.route()?.proxy?.type() == Proxy.Type.DIRECT
            val remoteAddress = connection?.socket()?.inetAddress
            if (isDirect && remoteAddress != null && UrlSafety.isBlockedAddress(remoteAddress)) {
                throw IOException("Blocked connection to private or loopback IP for ${currentUrl.host}.")
            }
        }
        chain.proceed(chain.request())
    }
}
