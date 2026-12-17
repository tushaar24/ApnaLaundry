package com.dailyworks.apnalaundry.core

// The Android AppLanguage's `speech` / `script` columns (the assistant: Sarvam's speech code and
// the script its answers are written in), kept beside the enum so I18n.kt stays as it is.

/** Sarvam's language code for speech-to-text / text-to-speech (e.g. ta-IN). */
val AppLanguage.speech: String
    get() = when (this) {
        AppLanguage.EN -> "en-IN"
        AppLanguage.HI -> "hi-IN"
        AppLanguage.MR -> "mr-IN"
        AppLanguage.GU -> "gu-IN"
        AppLanguage.BN -> "bn-IN"
        AppLanguage.TA -> "ta-IN"
        AppLanguage.TE -> "te-IN"
        AppLanguage.KN -> "kn-IN"
        AppLanguage.ML -> "ml-IN"
        AppLanguage.PA -> "pa-IN"
        AppLanguage.OR -> "od-IN"
    }

/** The script the language is written in (told to the assistant). */
val AppLanguage.script: String
    get() = when (this) {
        AppLanguage.EN -> "Latin"
        AppLanguage.HI, AppLanguage.MR -> "Devanagari"
        AppLanguage.GU -> "Gujarati"
        AppLanguage.BN -> "Bengali"
        AppLanguage.TA -> "Tamil"
        AppLanguage.TE -> "Telugu"
        AppLanguage.KN -> "Kannada"
        AppLanguage.ML -> "Malayalam"
        AppLanguage.PA -> "Gurmukhi"
        AppLanguage.OR -> "Odia"
    }
