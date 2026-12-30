package com.suki.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal fun Modifier.loadingFill() = background(Color(0xFFE4E5E7), RoundedCornerShape(8.dp))

@Composable
internal fun LoadingPlaceholder(modifier: Modifier = Modifier, cards: Int = 2) {
    Column(
        modifier.fillMaxWidth().semantics { contentDescription = "正在加载" },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.fillMaxWidth(.35f).height(16.dp).loadingFill())
        repeat(cards) {
            Spacer(Modifier.fillMaxWidth().height(94.dp).loadingFill())
            Spacer(Modifier.fillMaxWidth(.6f).height(12.dp).loadingFill())
        }
    }
}
