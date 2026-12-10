package com.masum.cipher.core.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.masum.cipher.core.data.local.entity.CustomParserRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomParserRuleDao {
    @Query("SELECT * FROM custom_parser_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<CustomParserRuleEntity>>

    @Query("SELECT * FROM custom_parser_rules ORDER BY createdAt DESC")
    suspend fun getAll(): List<CustomParserRuleEntity>

    @Query("SELECT * FROM custom_parser_rules WHERE isEnabled = 1 ORDER BY createdAt ASC")
    suspend fun getEnabled(): List<CustomParserRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: CustomParserRuleEntity): Long

    @Delete
    suspend fun delete(rule: CustomParserRuleEntity)
}
