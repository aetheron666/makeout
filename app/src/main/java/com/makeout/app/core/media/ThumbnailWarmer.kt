package com.makeout.app.core.media

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.makeout.app.domain.model.DiscoveryProfile
import com.makeout.app.domain.model.MediaVariant
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Warms the existing Coil memory/disk cache with a profile's primary thumbnail.
 *
 * Only the small `thumb` variant is requested: full-resolution photographs are
 * loaded on demand by the detail screen, never for a whole batch.
 */
fun interface ThumbnailWarmer {
    suspend fun warm(profiles: List<DiscoveryProfile>)
}

@Singleton
class CoilThumbnailWarmer @Inject constructor(
    @ApplicationContext private val context: Context,
) : ThumbnailWarmer {

    override suspend fun warm(profiles: List<DiscoveryProfile>) {
        if (profiles.isEmpty()) return
        withContext(Dispatchers.IO) {
            val loader = SingletonImageLoader.get(context)
            profiles.forEach { profile ->
                val photo = profile.primaryPhoto ?: return@forEach
                val url = photo.url(MediaVariant.THUMB) ?: return@forEach
                if (url.isBlank()) return@forEach
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .size(THUMB_WIDTH_PX, THUMB_HEIGHT_PX)
                        .build(),
                )
            }
        }
    }

    private companion object {
        /** Roughly a 2x card thumbnail; Coil downsamples to this on fetch. */
        const val THUMB_WIDTH_PX = 360
        const val THUMB_HEIGHT_PX = 480
    }
}
