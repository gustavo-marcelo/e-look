package ai.espalha.elook.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "domain_rules",
    indices = [
        // Permite coexistir bloqueio embutido e exceção do usuário para o mesmo domínio.
        Index(value = ["domain", "is_allowed"], unique = true),
        Index(value = ["source"]),
        Index(value = ["enabled"]),
    ],
)
data class DomainRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val domain: String,
    @ColumnInfo(name = "match_type")
    val matchType: String = "SUBDOMAIN",
    val category: String = "",
    val source: String = "BUILTIN",
    @ColumnInfo(name = "is_allowed")
    val isAllowed: Boolean = false,
    val enabled: Boolean = true,
    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long = 0L,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long = 0L,
)
