package ai.espalha.elook.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface DomainRuleDao {
    @Query("SELECT * FROM domain_rules WHERE enabled = 1")
    suspend fun getEnabledRules(): List<DomainRuleEntity>

    @Query(
        """
        SELECT * FROM domain_rules
        WHERE (:query IS NULL OR domain LIKE '%' || :query || '%')
          AND (:source IS NULL OR source = :source)
          AND (:isAllowed IS NULL OR is_allowed = :isAllowed)
          AND (:onlyEnabled = 0 OR enabled = 1)
        ORDER BY is_allowed DESC, domain ASC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun queryPage(
        limit: Int,
        offset: Int,
        query: String?,
        source: String?,
        isAllowed: Boolean?,
        onlyEnabled: Boolean,
    ): List<DomainRuleEntity>

    @Query(
        """
        SELECT COUNT(*) FROM domain_rules
        WHERE (:query IS NULL OR domain LIKE '%' || :query || '%')
          AND (:source IS NULL OR source = :source)
          AND (:isAllowed IS NULL OR is_allowed = :isAllowed)
          AND (:onlyEnabled = 0 OR enabled = 1)
        """,
    )
    suspend fun countPage(
        query: String?,
        source: String?,
        isAllowed: Boolean?,
        onlyEnabled: Boolean,
    ): Int

    @Query("SELECT COUNT(*) FROM domain_rules WHERE is_allowed = 0")
    suspend fun countBlocked(): Int

    @Query("SELECT COUNT(*) FROM domain_rules WHERE is_allowed = 1")
    suspend fun countAllowed(): Int

    @Query("SELECT COUNT(*) FROM domain_rules WHERE source = :source")
    suspend fun countBySource(source: String): Int

    @Query("SELECT * FROM domain_rules WHERE domain = :domain AND is_allowed = :isAllowed LIMIT 1")
    suspend fun findByDomain(domain: String, isAllowed: Boolean): DomainRuleEntity?

    @Query("SELECT * FROM domain_rules WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): DomainRuleEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rules: List<DomainRuleEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(rule: DomainRuleEntity): Long

    @Update
    suspend fun update(rule: DomainRuleEntity)

    @Query("DELETE FROM domain_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM domain_rules WHERE source = :source")
    suspend fun deleteBySource(source: String)
}
