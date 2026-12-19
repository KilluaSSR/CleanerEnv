package killua.dev.cleaner.ui.storage

import android.content.Context
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Scale
import dagger.hilt.android.qualifiers.ApplicationContext
import killua.dev.arsenal.core.coroutine.DispatcherProvider
import killua.dev.cleaner.di.CurrentUser
import killua.dev.cleaner.domain.IsolatedStorageRepository
import killua.dev.cleaner.domain.model.FileEntry
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okio.FileSystem
import okio.buffer
import okio.source
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject

// A typed model keeps the relative path out of Coil's file/URI mappers.
internal data class IsolatedThumbnail(
    val userId: Int,
    val packageName: String,
    val entry: FileEntry,
    val sizePx: Int,
) {
    val cacheKey: String
        get() = "isolated:$userId:${packageName.length}:$packageName:$sizePx:${entry.lastModified}:${entry.size}:${entry.subPath}"
}

class IsolatedThumbnailRequests @Inject constructor(
    @ApplicationContext private val context: Context,
    @CurrentUser private val userId: Int,
    private val storage: IsolatedStorageRepository,
    private val dispatchers: DispatcherProvider,
) {
    private val factory = Fetcher.Factory<IsolatedThumbnail> { model, options, _ ->
        IsolatedThumbnailFetcher(options.fileSystem) {
            storage.openThumbnail(model.packageName, model.userId, model.entry.subPath)
        }
    }

    fun request(packageName: String, entry: FileEntry, sizePx: Int): ImageRequest {
        val model = IsolatedThumbnail(userId, packageName, entry, sizePx)
        return ImageRequest.Builder(context)
            .data(model)
            .size(sizePx, sizePx)
            .scale(Scale.FILL)
            .memoryCacheKey(model.cacheKey)
            .diskCachePolicy(CachePolicy.DISABLED)
            .networkCachePolicy(CachePolicy.DISABLED)
            .fetcherCoroutineContext(dispatchers.io)
            .decoderCoroutineContext(dispatchers.io)
            .fetcherFactory(factory)
            .build()
    }
}

internal class IsolatedThumbnailFetcher(
    private val fileSystem: FileSystem,
    private val open: suspend () -> InputStream?,
) : Fetcher {
    override suspend fun fetch(): SourceFetchResult {
        currentCoroutineContext().ensureActive()
        val stream = open() ?: throw IOException("Isolated image unavailable")
        try {
            currentCoroutineContext().ensureActive()
            // Coil closes the source after decoding, including errors and cancellation.
            return SourceFetchResult(
                source = ImageSource(stream.source().buffer(), fileSystem),
                mimeType = null,
                dataSource = DataSource.DISK,
            )
        } catch (failure: Throwable) {
            stream.close()
            throw failure
        }
    }
}
