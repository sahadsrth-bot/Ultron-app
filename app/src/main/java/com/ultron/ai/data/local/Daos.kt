package com.ultron.ai.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC, id ASC")
    fun observeAll(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM (SELECT * FROM chat_messages ORDER BY timestamp DESC, id DESC LIMIT :limit) ORDER BY timestamp ASC, id ASC")
    suspend fun getRecentMessages(limit: Int = 12): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages")
    suspend fun clearAll()
}

@Dao
interface MemoryFactDao {
    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC, id DESC")
    suspend fun getAllOnce(): List<MemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(fact: MemoryFactEntity): Long

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM memory_facts")
    suspend fun clearAll()
}

@Dao
interface UpiContactDao {
    @Query("SELECT * FROM upi_contacts ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<UpiContactEntity>>

    @Query("SELECT * FROM upi_contacts ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllOnce(): List<UpiContactEntity>

    @Query("SELECT * FROM upi_contacts WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findExactByName(name: String): UpiContactEntity?

    @Query("SELECT * FROM upi_contacts WHERE LOWER(name) LIKE '%' || LOWER(:query) || '%' ORDER BY name ASC LIMIT 5")
    suspend fun searchByName(query: String): List<UpiContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(contact: UpiContactEntity): Long

    @Query("DELETE FROM upi_contacts WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface QueuedPaymentDao {
    @Query("SELECT * FROM queued_payments WHERE status = 'PENDING' ORDER BY createdAt DESC")
    fun observePending(): Flow<List<QueuedPaymentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(payment: QueuedPaymentEntity): Long

    @Query("UPDATE queued_payments SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)

    @Query("DELETE FROM queued_payments WHERE id = :id")
    suspend fun deleteById(id: Long)
}
