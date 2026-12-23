package com.mawlida.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth as fillW
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/**
 * Every pop-up in the app is a sheet that rises from the bottom and covers about half of the screen.
 * Same-package function: it takes the place of the stock AlertDialog for every call site.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    containerColor: Color = Color.Unspecified,
    scroll: Boolean = true
) {
    val half = (LocalConfiguration.current.screenHeightDp * 0.46f).dp
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        containerColor = if (containerColor == Color.Unspecified) MaterialTheme.colorScheme.surface else containerColor
    ) {
        Column(
            modifier.fillMaxWidth().heightIn(min = half).navigationBarsPadding().imePadding()
                .padding(horizontal = 20.dp).padding(bottom = 12.dp)
        ) {
            if (title != null) {
                ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
                Spacer(Modifier.height(12.dp))
            }
            if (text != null) {
                Box(Modifier.weight(1f, fill = false).fillMaxWidth().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() }
                }
            }
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (dismissButton != null) CompositionLocalProvider(LocalBigBtn provides 2) { dismissButton() }
                CompositionLocalProvider(LocalBigBtn provides 1) { confirmButton() }
            }
        }
    }
}

/** 0 = ordinary text button, 1 = main action of a pop-up (filled, big, oval), 2 = secondary action (outlined, big, oval). */
val LocalBigBtn = compositionLocalOf { 0 }

/** Same-package stand-in for the stock TextButton: inside a pop-up it becomes a big oval button, elsewhere it stays a text button. */
@Composable
fun TextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold)
    val m = modifier.fillW().height(54.dp)
    val shape = RoundedCornerShape(28.dp)
    when (LocalBigBtn.current) {
        1 -> androidx.compose.material3.Button(onClick, m, enabled, shape = shape) { ProvideTextStyle(style) { content() } }
        2 -> androidx.compose.material3.OutlinedButton(onClick, m, enabled, shape = shape) { ProvideTextStyle(style) { content() } }
        else -> androidx.compose.material3.TextButton(onClick, modifier, enabled, content = content)
    }
}
