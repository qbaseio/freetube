package io.qbase.freetube.core.util

import javax.inject.Qualifier

/** Injected [kotlinx.coroutines.CoroutineDispatcher] for blocking I/O (extractor calls, disk). Replace it in tests. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher
