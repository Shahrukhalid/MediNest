package com.medinest.professional.core.designsystem.component

import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.ValidationException

@Composable
fun FormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        trailingIcon = trailing,
        isError = error != null,
        supportingText = error?.let { { Text(it, color = MediNestTheme.scheme.error) } },
        singleLine = singleLine,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboardType, imeAction = ImeAction.Next),
        shape = MediNestTheme.shapes.medium,
        colors = glassFieldColors(),
        modifier = modifier.fillMaxWidth().focusGlow(error != null),
    )
}

/**
 * Focus feedback for text fields: the focused field lifts slightly and gains a soft accent glow; when an error
 * appears it gives a short side-to-side shake. Skipped with reduced motion.
 */
@Composable
fun Modifier.focusGlow(hasError: Boolean): Modifier {
    if (MediNestTheme.reducedMotion) return this
    var focused by androidx.compose.runtime.remember { mutableStateOf(false) }
    val glow by androidx.compose.animation.core.animateDpAsState(if (focused) 14.dp else 0.dp, androidx.compose.animation.core.spring(0.7f, androidx.compose.animation.core.Spring.StiffnessMediumLow), label = "glow")
    val lift by androidx.compose.animation.core.animateFloatAsState(if (focused) 1.015f else 1f, androidx.compose.animation.core.spring(0.55f, androidx.compose.animation.core.Spring.StiffnessMediumLow), label = "lift")
    val shake = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(hasError) {
        if (hasError) for (x in listOf(10f, -8f, 6f, -4f, 0f)) shake.animateTo(x, androidx.compose.animation.core.tween(45))
    }
    val color = if (hasError) MediNestTheme.scheme.error else MediNestTheme.scheme.primary
    return this
        .graphicsLayer { scaleX = lift; scaleY = lift; translationX = shake.value * density }
        .shadow(glow, MediNestTheme.shapes.medium, ambientColor = color, spotColor = color, clip = false)
        .onFocusChanged { focused = it.isFocused }
}

@Composable
fun PasswordField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = error?.let { { Text(it, color = MediNestTheme.scheme.error) } },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = { TextButton(onClick = { visible = !visible }) { Text(if (visible) "Hide" else "Show") } },
        shape = MediNestTheme.shapes.medium,
        colors = glassFieldColors(),
        modifier = modifier.fillMaxWidth().focusGlow(error != null),
    )
}

/** Field-level and form-level error produced from a failed operation. Never shows a fake success. */
data class FormError(val field: String?, val message: String)

fun Throwable.toFormError(): FormError = when (this) {
    is ValidationException -> FormError(field, message ?: "Invalid value")
    is ConflictException -> FormError(null, message ?: "Conflict")
    is AccessDeniedException -> FormError(null, "You do not have permission for this action.")
    else -> FormError(null, "Something went wrong. Nothing was saved.")
}

/** Colours for glass text fields: a frosted fill, a hairline edge and an Ocean focus ring. */
@Composable
fun glassFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MediNestTheme.colors.glassFill,
    unfocusedContainerColor = MediNestTheme.colors.glassFill,
    disabledContainerColor = MediNestTheme.colors.glassFill.copy(alpha = 0.3f),
    focusedBorderColor = MediNestTheme.scheme.primary,
    unfocusedBorderColor = MediNestTheme.scheme.outlineVariant,
)

/** Material's OutlinedTextField with the glass look; same leading parameters, so call sites only swap the import. */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = false,
    shape: androidx.compose.ui.graphics.Shape = MediNestTheme.shapes.medium,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
    maxLines: Int = Int.MAX_VALUE,
) = OutlinedTextField(
    value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, label = label, placeholder = placeholder,
    leadingIcon = leadingIcon, trailingIcon = trailingIcon, supportingText = supportingText, isError = isError,
    visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, singleLine = singleLine, shape = shape,
    keyboardActions = keyboardActions, maxLines = if (singleLine) 1 else maxLines,
    colors = glassFieldColors(),
)
