package com.dailyworks.apnalaundry.core

import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Wall-clock source for the sync layer's `updatedAt` stamps (last-write-wins key on the
 * server). Monotonic within the process so two writes in the same millisecond still order
 * deterministically. Port of the Android app's core/SyncClock.
 */
@OptIn(ExperimentalAtomicApi::class)
object SyncClock {
    private val last = AtomicLong(0L)

    fun now(): Long {
        while (true) {
            val prev = last.load()
            val t = maxOf(Platform.nowMs(), prev + 1)
            if (last.compareAndSet(prev, t)) return t
        }
    }
}
