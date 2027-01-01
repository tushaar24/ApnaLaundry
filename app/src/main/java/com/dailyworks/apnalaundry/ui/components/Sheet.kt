package com.dailyworks.apnalaundry.ui.components

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import android.content.res.Configuration
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import com.dailyworks.apnalaundry.domain.CountInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.ui.theme.Tokens

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    // Optional badge left of the title (e.g. a warning icon).
    leading: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Material 1.3.1: a sheet that opens while the keyboard is closing (a name typed in the search box, then "Add as
    // new customer") can end its animation a few pixels off, and then counts as hidden although it is on the screen. The
    // next move of the keyboard puts it below the screen, where it still takes every tap: the app looks frozen.
    // So finish opening it; and one that had been open and is hidden without onDismissRequest is really closed.
    val dismissNow by rememberUpdatedState(onDismiss)
    LaunchedEffect(sheetState) {
        var opened = false
        snapshotFlow { sheetState.currentValue }.collectLatest { now ->
            if (now != SheetValue.Hidden) { opened = true; return@collectLatest }
            while (true) {
                delay(500) // the normal opening and closing are over by then
                if (opened) { dismissNow(); return@collectLatest }
                try { sheetState.show() } catch (e: CancellationException) { currentCoroutineContext().ensureActive() }
            }
        }
    }
    // Taller lines than bric's default: a Hindi name's matras need the room when it wraps.
    val titleStyle = bric(24, FontWeight.Bold).copy(lineHeight = 30.sp)
    // The app is light only. The sheet picks its bar icons from the phone's dark
    // mode (isSystemInDarkTheme), which turned them white on our light sheet:
    // tell it the phone is in light mode.
    val cfg = LocalConfiguration.current
    val lightCfg = remember(cfg) {
        Configuration(cfg).apply { uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO }
    }
    CompositionLocalProvider(LocalConfiguration provides lightCfg) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(),
        sheetState = sheetState,
        containerColor = Tokens.Bg,
        dragHandle = null,
        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0) },
    ) {
        // Stay clear of the navigation bar and the keyboard (whichever is taller),
        // and scroll when the content doesn't fit — so a form's Save button is
        // never cut off or hidden under the keyboard.
        Column(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 28.dp),
        ) {
            Box(
                Modifier
                    .padding(bottom = 14.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .rounded(999.dp)
                    .background(Tokens.CardBorder)
                    .align(Alignment.CenterHorizontally),
            ) {}
            if (leading != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    leading()
                    Text(title, style = titleStyle, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(title, style = titleStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = fig(14, FontWeight.Normal, Tokens.Muted), modifier = Modifier.padding(top = 4.dp))
            }
            Box(Modifier.padding(top = 16.dp)) { content() }
        }
    }
    }
}

/** − [ 12 ] +: tap for a few, or tap the number and type it (Suresh, S N Laundry: 100 to 300 pieces at a time). */
@Composable
fun Stepper(
    qty: Int,
    /** What is being counted, read out by screen readers for the number box. */
    label: String,
    onDec: () -> Unit,
    onInc: () -> Unit,
    onType: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onTyping: (Boolean) -> Unit = {},
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StepButton(Icons.Filled.Remove, tr("Decrease"), bg = Tokens.NeutralFill, fg = Tokens.InkSecondary, enabled = qty > 0, onClick = onDec)
        CountBox(qty, label, onType, onTyping)
        StepButton(Icons.Filled.Add, tr("Increase"), bg = if (qty > 0) Tokens.Blue else Tokens.BlueLight, fg = if (qty > 0) Tokens.OnDark else Tokens.Blue, enabled = true, onClick = onInc)
    }
}

@Composable
private fun CountBox(qty: Int, label: String, onType: (Int) -> Unit, onTyping: (Boolean) -> Unit) {
    val focus = LocalFocusManager.current
    var typed by remember { mutableStateOf(TextFieldValue(CountInput.show(qty))) }
    var focused by remember { mutableStateOf(false) }
    // − and + change the count from outside the box: show that, with the cursor after it.
    val text = if (CountInput.count(typed.text) == qty) typed
    else CountInput.show(qty).let { TextFieldValue(it, TextRange(it.length)) }
    // The old number is selected on the way in, so typing replaces it ("1" then "150" is 150, not 1150).
    LaunchedEffect(focused) { if (focused) typed = text.copy(selection = TextRange(0, text.text.length)) }
    val style = fig(16, FontWeight.Bold)
    BasicTextField(
        value = text,
        onValueChange = { new ->
            val clean = CountInput.clean(new.text) ?: return@BasicTextField
            // A second tap only moves the cursor: select the whole number again, or 300 typed before a 1 is 3001.
            val tapped = new.text == text.text && new.selection.collapsed && new.selection != text.selection
            typed = if (tapped) new.copy(selection = TextRange(0, clean.length)) else new.copy(text = clean)
            val n = CountInput.count(clean)
            if (n != qty) onType(n)
        },
        singleLine = true,
        textStyle = style.copy(textAlign = TextAlign.Center),
        cursorBrush = SolidColor(Tokens.Blue),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier = Modifier
            .size(width = 48.dp, height = 44.dp)
            .semantics { contentDescription = label }
            .onFocusChanged { if (it.isFocused != focused) { focused = it.isFocused; onTyping(it.isFocused) } }
            .rounded(12.dp)
            .background(Tokens.Card)
            .border(1.5.dp, if (focused) Tokens.Blue else Tokens.FieldBorder, RoundedCornerShape(12.dp)),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.Center) {
                if (text.text.isEmpty()) Text("0", style = style.copy(color = Tokens.Muted), maxLines = 1)
                inner()
            }
        },
    )
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, cd: String, bg: Color, fg: Color, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .rounded(12.dp)
            .background(bg)
            .then(if (enabled) Modifier.tap(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, cd, tint = fg, modifier = Modifier.size(20.dp))
    }
}

/** Unused padding helper kept for call-site clarity. */
val ZeroPadding = PaddingValues(0.dp)
