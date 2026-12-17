package com.dailyworks.apnalaundry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.StateFlow

/** collectAsState for the app's StateFlows (one place, in case it moves to a lifecycle-aware collector). */
@Composable
fun <T> StateFlow<T>.collectAsStateCompat(): State<T> = collectAsState()
