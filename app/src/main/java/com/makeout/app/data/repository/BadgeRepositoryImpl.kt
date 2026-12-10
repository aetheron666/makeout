package com.makeout.app.data.repository

import com.makeout.app.core.common.AppResult
import com.makeout.app.core.datastore.BadgeStore
import com.makeout.app.core.network.RealtimeClient
import com.makeout.app.core.network.SessionProvider
import com.makeout.app.core.network.SupabaseApi
import com.makeout.app.domain.repository.BadgeCounts
import com.makeout.app.domain.repository.BadgeRepository
import com.makeout.app.domain.repository.BadgeSection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Server-derived navigation counters.
 *
 * The server owns "new" semantics: `get_badge_counts` compares event timestamps
 * with the stored seen-watermarks, so a restart or a second device cannot show
 * stale numbers. Realtime inserts only trigger a reconciliation query — they are
 * never applied as raw increments, which keeps duplicates harmless.
 */
@Singleton
class BadgeRepositoryImpl @Inject constructor(
    private val api: SupabaseApi,
    private val sessionProvider: SessionProvider,
    private val store: BadgeStore,
    private val realtimeClient: RealtimeClient,
) : BadgeRepository {

    override val counts: Flow<BadgeCounts> = store.counts

    override suspend fun refresh(): AppResult<BadgeCounts> = try {
        if (sessionProvider.current() == null) {
            store.save(BadgeCounts())
            AppResult.Success(BadgeCounts())
        } else {
            val token = sessionProvider.accessToken()
            val root = api.rpc("get_badge_counts", buildJsonObject { }, token).jsonObject
            val counts = BadgeCounts(
                likes = root["likes"]?.jsonPrimitive?.int ?: 0,
                matches = root["matches"]?.jsonPrimitive?.int ?: 0,
                messages = root["messages"]?.jsonPrimitive?.int ?: 0,
            )
            store.save(counts)
            AppResult.Success(counts)
        }
    } catch (e: Exception) {
        AppResult.Failure(e.toAppError())
    }

    override suspend fun markSeen(section: BadgeSection) {
        if (sessionProvider.current() == null) return
        runCatching {
            api.rpc(
                "mark_badges_seen",
                buildJsonObject { put("p_section", section.apiValue) },
                sessionProvider.accessToken(),
            )
        }
        // Reconcile from the server instead of assuming what the new value is.
        runCatching { refresh() }
    }

    override fun signals(): Flow<Unit> = flow {
        val session = sessionProvider.current() ?: return@flow
        realtimeClient.badgeStream(session.userId, session.accessToken).collect { emit(Unit) }
    }
}
