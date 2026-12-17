package com.dailyworks.apnalaundry.push

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** iOS port: links into the app (push / mylaundry://) aren't on iOS yet; the hints still work in-app. */
object DeepLinks {
    data class Target(val screen: String, val id: String = "", val params: Map<String, String> = emptyMap()) {
        val label: String get() = if (id.isEmpty()) screen else "$screen/$id"
    }
    private val _pending = MutableStateFlow<Target?>(null)
    val pending: StateFlow<Target?> = _pending
    fun consume(): Target? = _pending.value.also { _pending.value = null }
    private val hints = mutableMapOf<String, String>()
    fun setHint(key: String, value: String?) { if (value.isNullOrBlank()) hints.remove(key) else hints[key] = value }
    fun takeHint(key: String): String? = hints.remove(key)
    fun setPlanHint(plan: String?) = setHint("plan", plan?.takeIf { it == "annual" || it == "monthly" })
    fun takePlanHint(): String? = takeHint("plan")
}
