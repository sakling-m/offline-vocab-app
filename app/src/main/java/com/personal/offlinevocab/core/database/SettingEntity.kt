package com.personal.offlinevocab.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 键值设置表（A00 最小验证实体，A03 负责扩展为完整数据库）。
 */
@Entity(tableName = "setting")
data class SettingEntity(
    @PrimaryKey @ColumnInfo(name = "key") val key: String,
    @ColumnInfo(name = "value") val value: String,
)
