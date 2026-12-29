package ai.espalha.elook.data

import android.content.Context
import ai.espalha.elook.AppSettingsDto
import ai.espalha.elook.UpstreamType
import ai.espalha.elook.dns.UpstreamResolver
import ai.espalha.elook.dns.UpstreamProtocol

/// Preferências persistidas localmente (SharedPreferences, sem telemetria).
class Preferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("elook_prefs", Context.MODE_PRIVATE)

    val upstreamType: UpstreamProtocol
        get() = when (prefs.getString(KEY_UPSTREAM_TYPE, "DOH")) {
            "DOT" -> UpstreamProtocol.DOT
            "UDP" -> UpstreamProtocol.UDP
            else -> UpstreamProtocol.DOH
        }

    val upstreamEndpoint: String
        get() = prefs.getString(KEY_UPSTREAM_ENDPOINT, UpstreamResolver.DEFAULT_DOH) ?: UpstreamResolver.DEFAULT_DOH

    val logAllowedQueries: Boolean
        get() = prefs.getBoolean(KEY_LOG_ALLOWED, true)

    val logRetentionDays: Int
        get() = prefs.getInt(KEY_RETENTION_DAYS, 7).coerceIn(1, 30)

    val maxLogEntries: Int
        get() = prefs.getInt(KEY_MAX_LOG_ENTRIES, 5000).coerceIn(100, 50_000)

    val autoStartOnBoot: Boolean
        get() = prefs.getBoolean(KEY_AUTO_START, false)

    val apiSyncEnabled: Boolean
        get() = prefs.getBoolean(KEY_API_SYNC, false)

    val apiEndpoint: String?
        get() = prefs.getString(KEY_API_ENDPOINT, null)

    val builtinListVersion: String?
        get() = prefs.getString(KEY_BUILTIN_VERSION, null)

    val lastLogPruneMs: Long
        get() = prefs.getLong(KEY_LAST_PRUNE_MS, 0L)

    fun toDto(): AppSettingsDto = AppSettingsDto(
        upstreamType = when (upstreamType) {
            UpstreamProtocol.DOH -> UpstreamType.DOH
            UpstreamProtocol.DOT -> UpstreamType.DOT
            UpstreamProtocol.UDP -> UpstreamType.UDP
        },
        upstreamEndpoint = upstreamEndpoint,
        logAllowedQueries = logAllowedQueries,
        logRetentionDays = logRetentionDays.toLong(),
        maxLogEntries = maxLogEntries.toLong(),
        autoStartOnBoot = autoStartOnBoot,
        batteryOptimizationExempt = false, // preenchido pelo bridge via PowerManager
        apiSyncEnabled = apiSyncEnabled,
        apiEndpoint = apiEndpoint,
    )

    fun save(settings: AppSettingsDto) {
        prefs.edit()
            .putString(KEY_UPSTREAM_TYPE, when (settings.upstreamType) {
                UpstreamType.DOT -> "DOT"
                UpstreamType.UDP -> "UDP"
                else -> "DOH"
            })
            .putString(KEY_UPSTREAM_ENDPOINT, settings.upstreamEndpoint.ifBlank { UpstreamResolver.DEFAULT_DOH })
            .putBoolean(KEY_LOG_ALLOWED, settings.logAllowedQueries)
            .putInt(KEY_RETENTION_DAYS, settings.logRetentionDays.toInt().coerceIn(1, 30))
            .putInt(KEY_MAX_LOG_ENTRIES, settings.maxLogEntries.toInt().coerceIn(100, 50_000))
            .putBoolean(KEY_AUTO_START, settings.autoStartOnBoot)
            .putBoolean(KEY_API_SYNC, settings.apiSyncEnabled)
            .putString(KEY_API_ENDPOINT, settings.apiEndpoint)
            .apply()
    }

    fun setBuiltinListVersion(version: String) {
        prefs.edit().putString(KEY_BUILTIN_VERSION, version).apply()
    }

    fun setLastLogPruneMs(timestampMs: Long) {
        prefs.edit().putLong(KEY_LAST_PRUNE_MS, timestampMs).apply()
    }

    companion object {
        private const val KEY_UPSTREAM_TYPE = "upstream_type"
        private const val KEY_UPSTREAM_ENDPOINT = "upstream_endpoint"
        private const val KEY_LOG_ALLOWED = "log_allowed_queries"
        private const val KEY_RETENTION_DAYS = "log_retention_days"
        private const val KEY_MAX_LOG_ENTRIES = "max_log_entries"
        private const val KEY_AUTO_START = "auto_start_on_boot"
        private const val KEY_API_SYNC = "api_sync_enabled"
        private const val KEY_API_ENDPOINT = "api_endpoint"
        private const val KEY_BUILTIN_VERSION = "builtin_list_version"
        private const val KEY_LAST_PRUNE_MS = "last_log_prune_ms"
    }
}
