package com.smartwatering.v4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartwatering.v4.model.Freshness
import com.smartwatering.v4.ui.theme.BraunColors
import com.smartwatering.v4.ui.theme.TabularNumStyle

@Composable
fun BraunCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color = BraunColors.CardWhite,
    borderColor: Color = BraunColors.Border,
    borderWidth: Dp = 1.dp,
    cornerRadius: Dp = 14.dp,
    contentPadding: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val clickMod = if (onClick != null) Modifier.clickable { onClick() } else Modifier
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(cornerRadius))
            .then(clickMod),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
        border = BorderStroke(borderWidth, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun StatusPill(
    text: String,
    bg: Color,
    fg: Color,
    dotColor: Color? = null,
    borderColor: Color? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .then(
                if (borderColor != null) Modifier.border(1.dp, borderColor, RoundedCornerShape(999.dp))
                else Modifier
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = text,
            color = fg,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun FreshnessPill(freshness: Freshness) {
    val (bg, fg, dot) = when (freshness) {
        Freshness.FRESH -> Triple(BraunColors.PineGreenSoft, BraunColors.PineGreenDark, BraunColors.PineGreen)
        Freshness.STALE -> Triple(BraunColors.MustardSoft, BraunColors.MustardDark, BraunColors.Mustard)
        Freshness.EXPECTED_SLEEP -> Triple(BraunColors.DisabledBg, BraunColors.Ink, BraunColors.Muted)
        Freshness.OFFLINE -> Triple(BraunColors.AlertRedSoft, BraunColors.AlertRed, BraunColors.AlertRed)
    }
    StatusPill(text = freshness.label, bg = bg, fg = fg, dotColor = dot)
}

@Composable
fun MonoMetricText(
    value: String,
    unit: String = "",
    color: Color = BraunColors.Ink,
    valueSizeSp: Int = 22,
    unitSizeSp: Int = 12
) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = value,
            style = TabularNumStyle.copy(
                fontSize = valueSizeSp.sp,
                fontWeight = FontWeight.Bold,
                color = color,
                letterSpacing = (-0.5).sp
            )
        )
        if (unit.isNotEmpty()) {
            Spacer(modifier = Modifier.width(2.dp))
            Text(
                text = unit,
                modifier = Modifier.padding(bottom = 2.dp),
                style = TabularNumStyle.copy(
                    fontSize = unitSizeSp.sp,
                    fontWeight = FontWeight.Medium,
                    color = BraunColors.Muted
                )
            )
        }
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null) {
    Column(modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp)) {
        Text(
            text = title,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = BraunColors.Ink
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = BraunColors.Muted
            )
        }
    }
}
