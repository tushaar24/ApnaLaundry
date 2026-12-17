package com.dailyworks.apnalaundry.data.experiments

/** The first-customer test's flows (Android). iOS always uses [LEGACY]. */
enum class CustomerFlow(val key: String?) {
    LEGACY(null),
    AUTO_SHEET("v1_auto_sheet"),
    NO_ADDRESS("v2_no_address"),
    TAP_TO_ADD("v3_tap_to_add");

    companion object {
        fun of(key: String?): CustomerFlow = entries.firstOrNull { it.key != null && it.key == key } ?: LEGACY
    }
}

/** The Android app's experiment group names (iOS runs no experiments: fixed defaults). */
object ExperimentsRepository {
    const val GUIDE = "guide"
    const val NO_GUIDE = "no_guide"
    const val SERVICES_SAMPLES = "samples"
    const val SERVICES_SCRATCH = "scratch"
    const val CONTACTS_ASK = "ask"
    const val CONTACTS_NO_ASK = "no_ask"
}
