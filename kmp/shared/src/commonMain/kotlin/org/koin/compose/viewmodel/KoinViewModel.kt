package org.koin.compose.viewmodel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import org.koin.compose.Di

/** iOS port: Koin's `koinViewModel()` — the app keeps one instance of each view model (see [Di]). */
@Composable
inline fun <reified T : Any> koinViewModel(): T = remember { Di.get<T>() }
