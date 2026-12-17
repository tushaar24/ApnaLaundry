package com.dailyworks.apnalaundry.ui.screens.staff

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.dailyworks.apnalaundry.domain.StaffAccess

// iOS port: staff accounts aren't on iOS yet, so the person is always the owner.
val LocalStaffAccess = androidx.compose.runtime.compositionLocalOf { StaffAccess.OWNER }

@Composable fun OwnerOnlyPage(title: String, onBack: () -> Unit) = Unit
@Composable fun StaffStrip(access: StaffAccess, modifier: Modifier = Modifier) = Unit
@Composable fun StaffHomeTop() = Unit

/** A staff member as the Settings row lists them (iOS: never any). */
data class StaffMember(val id: String, val name: String)
