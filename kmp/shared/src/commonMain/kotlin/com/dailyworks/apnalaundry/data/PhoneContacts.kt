package com.dailyworks.apnalaundry.data

import com.dailyworks.apnalaundry.platform.Context

/** A phone-book entry (Android). iOS doesn't read contacts yet: lookups find nothing. */
data class PhoneContact(val name: String, val phone: String)

object PhoneContacts {
    /** The 10-digit Indian mobile number in [raw] (+91 / 0 / spaces stripped), or null. */
    fun tenDigits(raw: String): String? {
        val d = raw.filter { it.isDigit() }
        val ten = when {
            d.length == 10 -> d
            d.length == 11 && d.startsWith("0") -> d.drop(1)
            d.length == 12 && d.startsWith("91") -> d.drop(2)
            else -> return null
        }
        return ten.takeIf { it.first() in '6'..'9' }
    }
    suspend fun load(context: Context): List<PhoneContact> = emptyList()
    suspend fun isSaved(context: Context, digits: String): Boolean = false
}

/** The app config from the server (Android: the demo video link). No demo video on iOS. */
class AppConfigRepository {
    val demoVideoUrl: kotlinx.coroutines.flow.Flow<String> = kotlinx.coroutines.flow.flowOf(DEFAULT_DEMO_VIDEO)
    companion object { const val DEFAULT_DEMO_VIDEO = "https://youtu.be/Z5Si-Uw8euo" }
    suspend fun refresh() = Unit
}
