package com.hermes.android.database.dao

import androidx.room.Dao
import androidx.room.Transaction

@Dao
interface TransactionDao {
    @Transaction
    suspend fun runInTransaction(block: suspend () -> Unit) {
        block()
    }
}
