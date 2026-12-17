package com.dailyworks.apnalaundry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.dailyworks.apnalaundry.core.tr
import com.dailyworks.apnalaundry.ui.theme.LocalAppFonts
import com.dailyworks.apnalaundry.ui.theme.Tokens

// ---------- text styles (the Android app's type scale) ----------
//   fig  (Figtree, text):     11 tag · 12 caption · 13 meta · 14 body S · 15 body · 16 title/button · 18 lead
//   bric (Bricolage, display): 18 · 20 · 22 screen title · 24 · 28 hero · 34 big number

@Composable @ReadOnlyComposable
fun bric(size: Int, weight: FontWeight = FontWeight.Bold, color: Color = Tokens.Ink): TextStyle =
    TextStyle(fontFamily = LocalAppFonts.current.bricolage, fontSize = size.sp, fontWeight = weight, color = color, letterSpacing = (-0.02).em, lineHeight = (size * 1.1f).sp)

@Composable @ReadOnlyComposable
fun fig(size: Int, weight: FontWeight = FontWeight.Normal, color: Color = Tokens.Ink): TextStyle =
    TextStyle(fontFamily = LocalAppFonts.current.figtree, fontSize = size.sp, fontWeight = weight, color = color, lineHeight = (size * 1.35f).sp)

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = Tokens.Muted) {
    Text(text.uppercase(), style = fig(12, FontWeight.Bold, color).copy(letterSpacing = 0.04.em), modifier = modifier)
}

/** Ripple-free tap. */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
}

fun Modifier.rounded(r: Dp): Modifier = clip(RoundedCornerShape(r))

@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 56.dp,
    bg: Color = Tokens.Blue,
    onClick: () -> Unit,
) {
    Box(
        modifier.fillMaxWidth().heightIn(min = height).rounded(14.dp)
            .background(if (enabled) bg else Tokens.BlueDisabled)
            .tap(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = fig(16, FontWeight.Bold, Tokens.OnDark), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun OutlineButton(
    text: String,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp,
    border: Color = Tokens.Blue,
    fg: Color = Tokens.Blue,
    bg: Color = Color.Transparent,
    onClick: () -> Unit,
) {
    Box(
        modifier.heightIn(min = height).rounded(14.dp).background(bg)
            .border(1.5.dp, border, RoundedCornerShape(14.dp))
            .tap(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = fig(16, FontWeight.Bold, fg), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Light-blue "next step" button (Mark ready, Deliver…). */
@Composable
fun NextStepButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 44.dp).rounded(12.dp).background(Tokens.BlueLight)
            .border(1.dp, Tokens.BlueBorder, RoundedCornerShape(12.dp))
            .tap(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = fig(14, FontWeight.Bold, Tokens.BlueText), maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
fun PillChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 44.dp).rounded(999.dp)
            .background(if (selected) Tokens.Ink else Tokens.Card)
            .border(1.5.dp, if (selected) Tokens.Ink else Tokens.CardBorder, RoundedCornerShape(999.dp))
            .tap(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = fig(14, FontWeight.Bold, if (selected) Tokens.OnDark else Tokens.Ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Segmented(options: List<Pair<String, Boolean>>, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(
        modifier.fillMaxWidth().rounded(12.dp).background(Tokens.SegTrack).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, (label, sel) ->
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).rounded(9.dp)
                    .background(if (sel) Tokens.Card else Color.Transparent)
                    .tap { onSelect(i) }.padding(horizontal = 6.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = fig(14, FontWeight.Bold, if (sel) Tokens.Ink else Tokens.InkSecondary), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Bordered text field: the whole box is the field, so a tap anywhere on it opens the keyboard. */
@Composable
fun FieldBox(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    prefix: String? = null,
    suffix: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    height: Dp = 52.dp,
    textAlign: TextAlign = TextAlign.Start,
    singleLine: Boolean = true,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    leading: @Composable (() -> Unit)? = null,
) {
    val textStyle = fig(16, FontWeight.SemiBold)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = singleLine,
        textStyle = textStyle.copy(textAlign = textAlign),
        cursorBrush = SolidColor(Tokens.Blue),
        keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboardType),
        modifier = modifier.height(height).rounded(12.dp).background(Tokens.Card).border(1.5.dp, Tokens.FieldBorder, RoundedCornerShape(12.dp)),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = if (singleLine) 0.dp else 12.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                leading?.invoke()
                if (prefix != null) Text(prefix, style = fig(16, FontWeight.SemiBold, Tokens.Muted))
                Box(Modifier.weight(1f), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart, propagateMinConstraints = true) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(placeholder, style = textStyle.copy(color = Tokens.Muted, textAlign = textAlign), modifier = Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
                if (suffix != null) Text(suffix, style = fig(15, FontWeight.SemiBold, Tokens.Muted))
            }
        },
    )
}

/** A labelled field (label above the box). */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    prefix: String? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    singleLine: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = fig(14, FontWeight.Bold, Tokens.InkSecondary))
        FieldBox(
            value, onValueChange, Modifier.fillMaxWidth(), placeholder = placeholder, keyboardType = keyboardType,
            prefix = prefix, capitalization = capitalization, singleLine = singleLine, height = if (singleLine) 52.dp else 96.dp,
        )
    }
}

@Composable
fun TopBar(title: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (onBack != null) {
            Box(Modifier.size(44.dp).tap(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back"), tint = Tokens.Ink, modifier = Modifier.size(24.dp))
            }
        } else Spacer(Modifier.width(4.dp))
        Text(title, style = bric(22), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke()
    }
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    borderColor: Color = Tokens.CardBorder,
    bg: Color = Tokens.Card,
    radius: Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    Box(modifier.rounded(radius).background(bg).border(1.dp, borderColor, RoundedCornerShape(radius))) { content() }
}

/** Label ……… value. */
@Composable
fun KeyValueRow(label: String, value: String, modifier: Modifier = Modifier, bold: Boolean = false, valueColor: Color = Tokens.Ink) {
    Row(modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = fig(if (bold) 16 else 14, if (bold) FontWeight.Bold else FontWeight.Medium, if (bold) Tokens.Ink else Tokens.InkSecondary), modifier = Modifier.weight(1f))
        Text(value, style = fig(if (bold) 16 else 14, FontWeight.Bold, valueColor))
    }
}

/** − n + stepper. */
@Composable
fun Stepper(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StepButton("−", enabled = value > 0) { onChange((value - 1).coerceAtLeast(0)) }
        Text(value.toString(), style = fig(16, FontWeight.Bold), modifier = Modifier.widthIn(min = 28.dp), textAlign = TextAlign.Center)
        StepButton("+") { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).rounded(10.dp).background(if (enabled) Tokens.BlueLight else Tokens.NeutralFill).tap(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = fig(20, FontWeight.Bold, if (enabled) Tokens.BlueText else Tokens.Faint)) }
}

/** The bottom toast, with Undo when the command can be undone. */
@Composable
fun ToastBar(text: String, hasUndo: Boolean, onUndo: () -> Unit, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().rounded(14.dp).background(Tokens.Ink).heightIn(min = 52.dp)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = fig(14, FontWeight.SemiBold, Tokens.OnDark), modifier = Modifier.weight(1f).padding(vertical = 8.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (actionLabel != null && onAction != null) {
            Box(Modifier.heightIn(min = 48.dp).rounded(10.dp).tap(onClick = onAction).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(actionLabel, style = fig(15, FontWeight.Bold, Tokens.GreenLight), maxLines = 1)
            }
        }
        if (hasUndo) {
            Box(Modifier.heightIn(min = 48.dp).widthIn(min = 64.dp).rounded(10.dp).tap(onClick = onUndo).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(tr("Undo"), style = fig(15, FontWeight.Bold, Tokens.BlueBar), maxLines = 1)
            }
        }
    }
}

/** A thin divider line. */
@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Tokens.Divider))
}

/** Small coloured tag ("Paid", "₹120 baaki"). */
@Composable
fun Tag(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Box(modifier.rounded(8.dp).background(bg).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, style = fig(12, FontWeight.Bold, fg), maxLines = 1)
    }
}
