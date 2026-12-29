package ai.espalha.elook.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "dns_log",
    indices = [
        Index(value = ["timestamp_ms"]),
        Index(value = ["action"]),
        Index(value = ["package_name"]),
    ],
)
data class DnsLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long,
    val domain: String,
    val qtype: String,
    val action: String,
    val uid: Long? = null,
    @ColumnInfo(name = "package_name")
    val packageName: String? = null,
    @ColumnInfo(name = "app_label")
    val appLabel: String? = null,
    @ColumnInfo(name = "matched_rule_id")
    val matchedRuleId: Long? = null,
    @ColumnInfo(name = "latency_ms")
    val latencyMs: Long = 0L,
    val detail: String? = null,
)
