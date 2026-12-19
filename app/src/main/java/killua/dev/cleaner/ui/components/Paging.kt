package killua.dev.cleaner.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import killua.dev.arsenal.core.paging.PageLoader
import killua.dev.cleaner.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Switch to the new Binder snapshot before asking PagingViewModel to refresh.
internal fun <T : Any> Flow<PageLoader<T>>.bindSnapshots(
    scope: CoroutineScope,
    refresh: () -> Unit,
): PageLoader<T> {
    val current = MutableStateFlow<PageLoader<T>?>(null)
    scope.launch {
        collect { loader ->
            val previous = current.value
            current.value = loader
            if (previous != null) refresh()
        }
    }
    return PageLoader { page, size -> current.filterNotNull().first().load(page, size) }
}

@Composable
internal fun RetryLoad(onRetry: () -> Unit) {
    TextButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.paging_retry))
    }
}
