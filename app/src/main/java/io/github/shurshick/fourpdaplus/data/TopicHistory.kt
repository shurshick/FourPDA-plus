package io.github.shurshick.fourpdaplus.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "topic_history", primaryKeys = ["owner", "topic"])
internal data class TopicVisit(
    val owner: String,
    val topic: String,
    val title: String,
    val url: String,
    val openedAt: Long,
)

@Dao
internal interface TopicHistory {
    @Query("SELECT * FROM topic_history WHERE owner = :owner ORDER BY openedAt DESC LIMIT 100")
    fun observe(owner: String): Flow<List<TopicVisit>>

    @Query("SELECT * FROM topic_history WHERE owner = :owner AND topic = :topic")
    suspend fun get(owner: String, topic: String): TopicVisit?

    @Upsert
    suspend fun put(visit: TopicVisit)

    @Query("DELETE FROM topic_history WHERE owner = :owner")
    suspend fun clear(owner: String)

    @Query("DELETE FROM topic_history WHERE owner = :owner AND topic = :topic")
    suspend fun remove(owner: String, topic: String)

    @Query("DELETE FROM topic_history WHERE owner = :owner AND topic IN (SELECT topic FROM topic_history WHERE owner = :owner ORDER BY openedAt DESC LIMIT -1 OFFSET 100)")
    suspend fun trim(owner: String)
}
