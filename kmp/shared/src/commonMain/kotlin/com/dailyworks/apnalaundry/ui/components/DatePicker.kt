package com.dailyworks.apnalaundry.ui.components

// iOS port: the date picker lives in com.dailyworks.apnalaundry.platform (DatePickerHost).
typealias Context = com.dailyworks.apnalaundry.platform.Context

fun showDatePicker(context: Context, seedIso: String, minIso: String?, onSet: (String) -> Unit) =
    com.dailyworks.apnalaundry.platform.showDatePicker(context, seedIso, minIso, onSet)

fun showDatePicker(context: Context, seedIso: String, minIso: String?, maxIso: String?, onSet: (String) -> Unit) =
    com.dailyworks.apnalaundry.platform.showDatePicker(context, seedIso, minIso, maxIso, onSet)
