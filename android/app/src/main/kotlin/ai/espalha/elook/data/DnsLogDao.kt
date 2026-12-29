package ai.espalha.elook.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface DnsLogDao {
    @Query(
        """
        SELECT * FROM dns_log
        WHERE (:action IS NULL OR action = :action)
          AND (:query IS NULL OR domain LIKE '%' || :query || '%'
               OR app_label LIKE '%' || :query || '%'
               OR package_name LIKE '%' || :query || '%')
          AND (:packageName IS NULL OR package_name = :packageName)
        ORDER BY timestamp_ms DESC, id DESC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun queryPage(
        limit: Int,
        offset: Int,
        action: String?,
        query: String?,
        packageName: String?,
    ): List<DnsLogEntity>

    @Query("SELECT COUNT(*) FROM dns_log")
    suspend fun countAll(): Int

    @Query("SELECT COUNT(*) FROM dns_log WHERE timestamp_ms >= :sinceMs")
    suspend fun countSince(sinceMs: Long): Int

    @Query("SELECT COUNT(*) FROM dns_log WHERE timestamp_ms >= :sinceMs AND action = 'BLOCKED'")
    suspend fun countBlockedSince(sinceMs: Long): Int

    @Insert
    suspend fun insert(entry: DnsLogEntity): Long

    @Query("DELETE FROM dns_log")
    suspend fun deleteAll()

    @Query("DELETE FROM dns_log WHERE timestamp_ms < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long): Int

    /// Mantém apenas os `maxEntries` registros mais recentes.
    @Query(
        """
        DELETE FROM dns_log WHERE id IN (
            SELECT id FROM dns_log ORDER BY timestamp_ms DESC, id DESC LIMIT -1 OFFSET :maxEntries
        )
        """,
    )
    suspend fun pruneToMax(maxEntries: Int): Int
}
