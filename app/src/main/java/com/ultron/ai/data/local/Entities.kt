package com.ultron.ai.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fact: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "upi_contacts")
data class UpiContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val upiId: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "queued_payments")
data class QueuedPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val contactName: String,
    val upiId: String,
    val amountInr: Double,
    val status: String = "PENDING",
    val createdAt: Long = System.currentTimeMillis()
)
