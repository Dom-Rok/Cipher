package com.masum.cipher.ui.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.masum.cipher.R
import com.masum.cipher.core.data.local.entity.TransactionEntity
import com.masum.cipher.core.domain.habits.HabitBucket
import com.masum.cipher.core.domain.habits.HabitInsight
import com.masum.cipher.core.domain.habits.HabitSubject
import com.masum.cipher.core.domain.habits.HabitSubjectType
import com.masum.cipher.core.domain.habits.HabitsData
import com.masum.cipher.core.domain.habits.HabitsPeriod
import com.masum.cipher.core.domain.model.CategoryHelper
import com.masum.cipher.core.util.AppFormatters
import com.masum.cipher.core.util.performVibrate
import com.masum.cipher.ui.components.SlimBarChart
import com.masum.cipher.ui.components.VaultCard
import com.masum.cipher.ui.theme.EmeraldIncome
import com.masum.cipher.ui.theme.Lato
import com.masum.cipher.ui.theme.RoseExpense
import com.masum.cipher.ui.theme.Typography
import compose.icons.LucideIcons
import compose.icons.lucideicons.ArrowLeft
import compose.icons.lucideicons.TrendingDown
import compose.icons.lucideicons.TrendingUp
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_SUBJECT_CHIPS = 30
private const val MAX_RECENT = 15

@Composable
fun HabitsScreen(
    onNavigateBack: () -> Unit,
    viewModel: HabitsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val view = LocalView.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                        .clickable {
                            view.performVibrate(state.isHapticsEnabled, isLongPress = false)
                            onNavigateBack()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = LucideIcons.ArrowLeft,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.habits_title),
                    style = Typography.titleMedium.copy(fontFamily = Lato, fontWeight = FontWeight.Bold, fontSize = 18.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SegmentedRow(
                        options = listOf(
                            HabitSubjectType.CATEGORY to stringResource(R.string.habits_by_category),
                            HabitSubjectType.MERCHANT to stringResource(R.string.habits_by_merchant)
                        ),
                        selected = state.subjectType,
                        onSelect = {
                            view.performVibrate(state.isHapticsEnabled, isLongPress = false)
                            viewModel.handleIntent(HabitsContract.Intent.SetSubjectType(it))
                        }
                    )
                    SegmentedRow(
                        options = listOf(
                            HabitsPeriod.MONTHS_3 to stringResource(R.string.habits_period_3m),
                            HabitsPeriod.MONTHS_6 to stringResource(R.string.habits_period_6m),
                            HabitsPeriod.MONTHS_12 to stringResource(R.string.habits_period_12m),
                            HabitsPeriod.ALL to stringResource(R.string.habits_period_all)
                        ),
                        selected = state.period,
                        onSelect = {
                            view.performVibrate(state.isHapticsEnabled, isLongPress = false)
                            viewModel.handleIntent(HabitsContract.Intent.SetPeriod(it))
                        }
                    )
                }
            }

            if (state.subjects.isEmpty()) {
                if (!state.isLoading) {
                    item {
                        Text(
                            text = stringResource(R.string.habits_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 48.dp)
                        )
                    }
                }
                return@LazyColumn
            }

            item {
                SubjectPicker(
                    subjects = state.subjects.take(MAX_SUBJECT_CHIPS),
                    selectedKey = state.selectedKey,
                    type = state.subjectType,
                    state = state,
                    onSelect = {
                        view.performVibrate(state.isHapticsEnabled, isLongPress = false)
                        viewModel.handleIntent(HabitsContract.Intent.SelectSubject(it))
                    }
                )
            }

            val data = state.data
            if (data.count == 0) return@LazyColumn

            item { StatsCard(data, state.currencySymbol) }

            item {
                SectionLabel(stringResource(R.string.habits_monthly_trend))
                VaultCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentPadding = 4.dp
                ) {
                    MonthlyTrend(data, state.currencySymbol)
                }
            }

            if (!data.hasEnoughHistory) {
                item {
                    Text(
                        text = stringResource(R.string.habits_not_enough_history),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }

            if (data.insights.isNotEmpty()) {
                item {
                    SectionLabel(stringResource(R.string.habits_insights))
                    VaultCard(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        backgroundColor = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            data.insights.forEach { insight ->
                                Text(
                                    text = insightText(insight),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            item {
                SectionLabel(stringResource(R.string.habits_weekday))
                VaultCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentPadding = 4.dp
                ) {
                    BucketBars(
                        buckets = data.weekday,
                        labels = weekdayShortLabels(),
                        symbol = state.currencySymbol
                    )
                }
            }

            item {
                SectionLabel(stringResource(R.string.habits_day_part))
                VaultCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentPadding = 4.dp
                ) {
                    BucketBars(
                        buckets = data.dayParts,
                        labels = listOf(
                            stringResource(R.string.habits_part_night),
                            stringResource(R.string.habits_part_morning),
                            stringResource(R.string.habits_part_afternoon),
                            stringResource(R.string.habits_part_evening)
                        ),
                        symbol = state.currencySymbol
                    )
                }
            }

            item {
                SectionLabel(stringResource(R.string.habits_frequency))
                VaultCard(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    val gap = data.averageGapDays
                    Text(
                        text = if (gap == null) {
                            stringResource(R.string.habits_single_purchase)
                        } else {
                            stringResource(
                                R.string.habits_every_days,
                                String.format(Locale.getDefault(), "%.1f", gap)
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (data.outliers.isNotEmpty()) {
                item {
                    SectionLabel(stringResource(R.string.habits_outliers))
                    VaultCard(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        backgroundColor = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            data.outliers.forEach { TransactionLine(it, state.currencySymbol) }
                        }
                    }
                }
            }

            item { SectionLabel(stringResource(R.string.habits_recent)) }
            items(data.transactions.take(MAX_RECENT), key = { it.id }) { tx ->
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    VaultCard(modifier = Modifier.fillMaxWidth(), backgroundColor = MaterialTheme.colorScheme.surfaceVariant, contentPadding = 12.dp) {
                        TransactionLine(tx, state.currencySymbol)
                    }
                }
            }
        }
    }
}

// --- pieces ---------------------------------------------------------------------------------

@Composable
private fun <T> SegmentedRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = Typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SubjectPicker(
    subjects: List<HabitSubject>,
    selectedKey: String?,
    type: HabitSubjectType,
    state: HabitsContract.State,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        subjects.forEach { subject ->
            val isSelected = subject.key == selectedKey
            val color = subjectColor(subject, type, state)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) color.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface)
                    .border(
                        1.dp,
                        if (isSelected) color else MaterialTheme.colorScheme.outline.copy(alpha = 0.15f),
                        RoundedCornerShape(50)
                    )
                    .clickable { onSelect(subject.key) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
                Text(
                    text = subjectLabel(subject, type, state),
                    style = Typography.labelMedium.copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StatsCard(data: HabitsData, symbol: String) {
    val locale = Locale.getDefault()
    VaultCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        backgroundColor = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.habits_total),
                        style = Typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = AppFormatters.formatCurrency(data.total, symbol, locale),
                        style = Typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                data.changeVsPreviousPercent?.let { change ->
                    val up = change > 0
                    val tint = if (up) RoseExpense else EmeraldIncome
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            imageVector = if (up) LucideIcons.TrendingUp else LucideIcons.TrendingDown,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(
                                R.string.habits_vs_previous,
                                String.format(locale, "%+.0f%%", change)
                            ),
                            style = Typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = tint
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat(stringResource(R.string.habits_monthly_avg), AppFormatters.formatCurrency(data.monthlyAverage, symbol, locale), Modifier.weight(1f))
                Stat(stringResource(R.string.habits_purchases), data.count.toString(), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat(stringResource(R.string.habits_avg_ticket), AppFormatters.formatCurrency(data.averageTicket, symbol, locale), Modifier.weight(1f))
                Stat(stringResource(R.string.habits_median_ticket), AppFormatters.formatCurrency(data.medianTicket, symbol, locale), Modifier.weight(1f))
            }
            data.largest?.let {
                Stat(
                    stringResource(R.string.habits_largest),
                    "${AppFormatters.formatCurrency(it.amount, symbol, locale)} · ${formatDate(it.timestamp)}",
                    Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = Typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = Typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MonthlyTrend(data: HabitsData, symbol: String) {
    val months = data.monthly
    if (months.isEmpty()) return
    val locale = Locale.getDefault()
    val monthFormat = remember(locale) { SimpleDateFormat("MMM", locale) }
    val labels = months.map { monthFormat.format(Date(it.monthStart)) }

    Column {
        Text(
            text = stringResource(R.string.habits_avg_line, AppFormatters.formatCurrency(data.monthlyAverage, symbol, locale)),
            style = Typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, top = 8.dp)
        )
        SlimBarChart(
            values = months.map { it.amount },
            labels = labels,
            currencySymbol = symbol,
            averageValue = data.monthlyAverage
        )
    }
}

@Composable
private fun BucketBars(buckets: List<HabitBucket>, labels: List<String>, symbol: String) {
    SlimBarChart(
        values = buckets.map { it.amount },
        labels = labels,
        currencySymbol = symbol,
        chartHeight = 150.dp
    )
}

@Composable
private fun TransactionLine(tx: TransactionEntity, symbol: String) {
    val locale = Locale.getDefault()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tx.merchant.ifBlank { "—" },
                style = Typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = formatDate(tx.timestamp),
                style = Typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = AppFormatters.formatCurrency(tx.amount, symbol, locale, decimals = 2),
            style = Typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = Typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp)
    )
}

// --- helpers --------------------------------------------------------------------------------

@Composable
private fun subjectLabel(subject: HabitSubject, type: HabitSubjectType, state: HabitsContract.State): String {
    if (type == HabitSubjectType.MERCHANT) return subject.name
    val item = CategoryHelper.resolveCategory(subject.name, state.customCategories)
    return item.titleRes?.let { stringResource(it) } ?: item.displayName
}

private fun subjectColor(subject: HabitSubject, type: HabitSubjectType, state: HabitsContract.State): Color {
    if (type == HabitSubjectType.MERCHANT) return Color(0xFF6366F1)
    return CategoryHelper.resolveCategory(subject.name, state.customCategories).color
}

@Composable
private fun weekdayShortLabels(): List<String> {
    val locale = Locale.getDefault()
    val symbols = DateFormatSymbols(locale).shortWeekdays
    // Monday first; DateFormatSymbols is indexed by Calendar.SUNDAY (1) … SATURDAY (7).
    return (0 until 7).map { symbols.getOrNull((it + 1) % 7 + 1).orEmpty() }
}

@Composable
private fun insightText(insight: HabitInsight): String {
    val locale = Locale.getDefault()
    val weekdays = DateFormatSymbols(locale).weekdays
    return when (insight) {
        is HabitInsight.WeekendHeavy -> stringResource(R.string.habits_insight_weekend, insight.percent)
        is HabitInsight.PeakWeekday -> stringResource(
            R.string.habits_insight_peak_weekday,
            insight.percent,
            weekdays.getOrNull((insight.dayIndex + 1) % 7 + 1).orEmpty()
        )
        is HabitInsight.PeakDayPart -> stringResource(
            R.string.habits_insight_peak_part,
            insight.percent,
            stringResource(
                when (insight.partIndex) {
                    0 -> R.string.habits_part_night
                    1 -> R.string.habits_part_morning
                    2 -> R.string.habits_part_afternoon
                    else -> R.string.habits_part_evening
                }
            ).lowercase(locale)
        )
        is HabitInsight.TicketTrend -> if (insight.percent > 0) {
            stringResource(R.string.habits_insight_ticket_up, insight.percent)
        } else {
            stringResource(R.string.habits_insight_ticket_down, -insight.percent)
        }
        is HabitInsight.Outliers -> stringResource(R.string.habits_insight_outliers, insight.count)
    }
}

private fun formatDate(timestamp: Long): String =
    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, Locale.getDefault()).format(Date(timestamp))
