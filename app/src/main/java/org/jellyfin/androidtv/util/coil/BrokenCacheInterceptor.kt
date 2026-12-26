package org.jellyfin.androidtv.util.coil

import coil3.disk.DiskCache
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import java.util.concurrent.ConcurrentHashMap

/**
 * A picture that was cut off on its way is stored like any other, and could never be shown again. When a stored picture
 * can't be shown it is thrown away and downloaded once more.
 */
class BrokenCacheInterceptor(
	private val diskCache: () -> DiskCache?,
) : Interceptor {
	private val removed = ConcurrentHashMap.newKeySet<String>()

	override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
		val result = chain.proceed()
		if (result !is ErrorResult) return result

		// Nothing is stored when the download itself failed, so that isn't tried again
		val key = chain.request.diskCacheKey ?: chain.request.data.toString()
		if (diskCache()?.remove(key) == true) removed.add(key)

		// Cards that show the same picture all fail together, and only one of them gets to remove it
		return if (key in removed) chain.proceed() else result
	}
}
