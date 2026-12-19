package org.koin.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlin.reflect.KClass

/**
 * iOS port: a tiny stand-in for Koin's `koinInject()` so the Android screens keep their
 * `val x: Foo = koinInject()` lines. [Di] holds the app's singletons (filled in AppRoot).
 */
object Di {
    @PublishedApi internal val singles = mutableMapOf<KClass<*>, Any>()
    fun <T : Any> put(type: KClass<T>, value: T) { singles[type] = value }
    inline fun <reified T : Any> put(value: T) = put(T::class, value)
    inline fun <reified T : Any> get(): T =
        singles[T::class] as? T ?: error("Di: no ${T::class.simpleName} registered")
}

@Composable
inline fun <reified T : Any> koinInject(): T = remember { Di.get<T>() }
