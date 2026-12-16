package com.masum.cipher.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.masum.cipher.R
import com.masum.cipher.core.domain.analytics.CashFlowTotals
import com.masum.cipher.core.domain.analytics.FixedVsVariable
import com.masum.cipher.core.domain.analytics.MonthCashFlow
import com.masum.cipher.core.domain.analytics.MonthForecast
import com.masum.cipher.core.domain.analytics.YearOverYear
import com.masum.cipher.core.util.AppFormatters
import com.masum.cipher.ui.components.VaultCard
import com.masum.cipher.ui.theme.ElectricIndigo
import com.masum.cipher.ui.theme.EmeraldIncome
import com.masum.cipher.ui.theme.Lato
import com.masum.cipher.ui.theme.RoseExpense
import com.masum.cipher.ui.theme.Typography
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Projected spending at month end against the budget (or last month when no budget is set).
 * [budget] is the effective budget, already including income when dynamic budgeting is on.
 */
@Composable
fun MonthForecastCard(
    forecast: MonthForecast,
    budget: Double,
    currencySymbol: String,
    modifier: Modifier = Modifier
) {
    val reference = if (budget > 0.0) budget else forecast.previousMonthTotal
    val percent = if (reference > 0.0) ((forecast.projectedTotal / reference) * 100).roundToInt() else null
    val overReference = percent != null && percent > 100
    val accent = if (overReference) RoseExpense else EmeraldIncome

    AnalyticsCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text(
                    text = AppFormatters.formatCompactCurrency(forecast.projectedTotal, currencySymbol = currencySymbol),
                    style = bigNumberStyle(),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (percent != null) {
                    Text(
                        text = if (budget > 0.0) {
                            stringResource(R.string.analytics_forecast_of_budget, percent)
                        } else {
                            stringResource(R.string.analytics_forecast_vs_last_month, percent)
                        },
                        style = captionStyle(),
                        color = accent
                    )
                }
            }

            // Spent so far (solid) and the projected rest (faded), with a tick at the reference.
            val scale = maxOf(forecast.projectedTotal, reference).takeIf { it > 0.0 } ?: 1.0
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((forecast.projectedTotal / scale).toFloat().coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(accent.copy(alpha = 0.35f))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth((forecast.spentSoFar / scale).toFloat().coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(accent)
                )
                if (reference > 0.0 && reference < scale) {
                    Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                        Spacer(modifier = Modifier.weight((reference / scale).toFloat().coerceAtLeast(0.001f)))
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.onSurface)
                        )
                        Spacer(modifier = Modifier.weight((1f - (reference / scale).toFloat()).coerceAtLeast(0.001f)))
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                StatColumn(
                    label = stringResource(R.string.analytics_forecast_spent_so_far),
                    value = AppFormatters.formatCompactCurrency(forecast.spentSoFar, currencySymbol = currencySymbol),
                    modifier = Modifier.weight(1f)
                )
                StatColumn(
                    label = stringResource(R.string.analytics_forecast_daily_pace),
                    value = "${AppFormatters.formatCompactCurrency(forecast.variableDailyPace, currencySymbol = currencySymbol)}/${stringResource(R.string.day_unit)}",
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                StatColumn(
                    label = stringResource(R.string.analytics_forecast_upcoming),
                    value = AppFormatters.formatCompactCurrency(forecast.upcomingTotal, currencySymbol = currencySymbol),
                    modifier = Modifier.weight(1f)
                )
                StatColumn(
                    label = stringResource(R.string.analytics_forecast_days_left),
                    value = forecast.daysRemaining.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** Savings rate for the selected range, with what went into savings accounts. */
@Composable
fun SavingsRateCard(
    totals: CashFlowTotals,
    averageRate: Float?,
    currencySymbol: String,
    modifier: Modifier = Modifier
) {
    val rate = totals.savingsRate
    AnalyticsCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text(
                    text = rate?.let { "${(it * 100).roundToInt()}%" } ?: "—",
                    style = bigNumberStyle(),
                    color = when {
                        rate == null -> MaterialTheme.colorScheme.onSurface
                        rate < 0f -> RoseExpense
                        else -> EmeraldIncome
                    }
                )
                Text(
                    text = if (rate != null) stringResource(R.string.analytics_savings_subtitle) else stringResource(R.string.analytics_savings_no_income),
                    style = captionStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                StatColumn(
                    label = stringResource(R.string.analytics_income),
                    value = AppFormatters.formatCompactCurrency(totals.income, currencySymbol = currencySymbol),
                    modifier = Modifier.weight(1f)
                )
                StatColumn(
                    label = stringResource(R.string.analytics_spent),
                    value = AppFormatters.formatCompactCurrency(totals.expense, currencySymbol = currencySymbol),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                StatColumn(
                    label = stringResource(R.string.analytics_kept),
                    value = AppFormatters.formatCompactCurrency(totals.net, currencySymbol = currencySymbol),
                    modifier = Modifier.weight(1f)
                )
                StatColumn(
                    label = stringResource(R.string.analytics_moved_to_savings),
                    value = AppFormatters.formatCompactCurrency(totals.movedToSavings, currencySymbol = currencySymbol),
                    modifier = Modifier.weight(1f)
                )
            }

            if (averageRate != null) {
                Text(
                    text = stringResource(R.string.analytics_savings_average, (averageRate * 100).roundToInt()),
                    style = captionStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Income, spending and net per month (newest first) plus year to date against last year. */
@Composable
fun MonthlyComparisonCard(
    months: List<MonthCashFlow>,
    yearOverYear: YearOverYear?,
    currencySymbol: String,
    modifier: Modifier = Modifier
) {
    val locale = LocalConfiguration.current.locales[0] ?: java.util.Locale.getDefault()
    val monthFormat = remember(locale) { AppFormatters.getMonthYearShortFormat(locale) }
    // Skip the empty months before the first recorded one.
    val visible = remember(months) {
        months.dropWhile { it.totals.income == 0.0 && it.totals.expense == 0.0 }.reversed()
    }
    val maxValue = remember(visible) {
        visible.maxOfOrNull { maxOf(it.totals.income, it.totals.expense) }?.takeIf { it > 0.0 } ?: 1.0
    }

    AnalyticsCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (visible.isEmpty()) {
                Text(
                    text = stringResource(R.string.analytics_no_data),
                    style = captionStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            visible.forEach { month ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = monthFormat.format(Date(month.monthStart)),
                            style = labelStyle(),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${stringResource(R.string.analytics_net)} ${AppFormatters.formatCompactCurrency(month.totals.net, currencySymbol = currencySymbol)}",
                            style = labelStyle(),
                            color = if (month.totals.net < 0) RoseExpense else EmeraldIncome
                        )
                    }
                    AmountBar(month.totals.income, maxValue, EmeraldIncome, currencySymbol)
                    AmountBar(month.totals.expense, maxValue, RoseExpense, currencySymbol)
                }
            }

            if (visible.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    LegendDot(EmeraldIncome, stringResource(R.string.analytics_income))
                    LegendDot(RoseExpense, stringResource(R.string.analytics_spent))
                }
            }

            if (yearOverYear != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                )
                Text(
                    text = stringResource(R.string.analytics_yoy_title, yearOverYear.year),
                    style = labelStyle(),
                    color = MaterialTheme.colorScheme.onSurface
                )
                YearOverYearRow(
                    label = stringResource(R.string.analytics_income),
                    current = yearOverYear.current.income,
                    previous = yearOverYear.previous.income,
                    higherIsGood = true,
                    currencySymbol = currencySymbol
                )
                YearOverYearRow(
                    label = stringResource(R.string.analytics_spent),
                    current = yearOverYear.current.expense,
                    previous = yearOverYear.previous.expense,
                    higherIsGood = false,
                    currencySymbol = currencySymbol
                )
            }
        }
    }
}

/** Fixed obligations (bills, rent, recurring payments) against everything else in the selected range. */
@Composable
fun FixedVsVariableCard(
    data: FixedVsVariable,
    currencySymbol: String,
    modifier: Modifier = Modifier
) {
    val fixedColor = ElectricIndigo
    val variableColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    AnalyticsCard(modifier) {
        if (data.total <= 0.0) {
            Text(
                text = stringResource(R.string.analytics_no_data),
                style = captionStyle(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            FixedVsVariableContent(data, fixedColor, variableColor, currencySymbol)
        }
    }
}

@Composable
private fun FixedVsVariableContent(
    data: FixedVsVariable,
    fixedColor: Color,
    variableColor: Color,
    currencySymbol: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
        ) {
            if (data.fixedTotal > 0.0) {
                Box(Modifier.weight(data.fixedTotal.toFloat()).fillMaxHeight().background(fixedColor))
            }
            if (data.variableTotal > 0.0) {
                Box(Modifier.weight(data.variableTotal.toFloat()).fillMaxHeight().background(variableColor))
            }
        }

        val fixedPercent = (data.fixedShare * 100).roundToInt()
        Row(modifier = Modifier.fillMaxWidth()) {
            StatColumn(
                label = "${stringResource(R.string.analytics_fixed)} · $fixedPercent%",
                value = AppFormatters.formatCompactCurrency(data.fixedTotal, currencySymbol = currencySymbol),
                modifier = Modifier.weight(1f),
                dotColor = fixedColor
            )
            StatColumn(
                label = "${stringResource(R.string.analytics_variable)} · ${100 - fixedPercent}%",
                value = AppFormatters.formatCompactCurrency(data.variableTotal, currencySymbol = currencySymbol),
                modifier = Modifier.weight(1f),
                dotColor = variableColor
            )
        }

        data.topFixed.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (item.count > 1) "${item.label} ×${item.count}" else item.label,
                    style = captionStyle(),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
                Text(
                    text = AppFormatters.formatCompactCurrency(item.amount, currencySymbol = currencySymbol),
                    style = labelStyle(),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Text(
            text = stringResource(R.string.analytics_fixed_hint),
            style = captionStyle(),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AnalyticsCard(modifier: Modifier, content: @Composable () -> Unit) {
    VaultCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
        contentPadding = 18.dp,
        content = content
    )
}

@Composable
private fun StatColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    dotColor: Color? = null
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dotColor != null) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label.uppercase(),
                style = Typography.labelSmall.copy(
                    fontFamily = Lato,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    letterSpacing = 0.5.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = Typography.titleMedium.copy(fontFamily = Lato, fontWeight = FontWeight.Bold, fontSize = 15.sp),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AmountBar(amount: Double, max: Double, color: Color, currencySymbol: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((amount / max).toFloat().coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(color)
            )
        }
        Text(
            text = AppFormatters.formatCompactCurrency(amount, currencySymbol = currencySymbol),
            style = captionStyle(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.width(76.dp).padding(start = 8.dp)
        )
    }
}

@Composable
private fun YearOverYearRow(
    label: String,
    current: Double,
    previous: Double,
    higherIsGood: Boolean,
    currencySymbol: String
) {
    val change = if (previous > 0.0) ((current - previous) / previous * 100).roundToInt() else null
    val good = change != null && (change >= 0) == higherIsGood
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = captionStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${AppFormatters.formatCompactCurrency(current, currencySymbol = currencySymbol)} / ${AppFormatters.formatCompactCurrency(previous, currencySymbol = currencySymbol)}",
                style = captionStyle(),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (change != null) {
                Text(
                    text = "  ${if (change >= 0) "+" else "−"}${abs(change)}%",
                    style = labelStyle(),
                    color = if (change == 0) MaterialTheme.colorScheme.onSurfaceVariant else if (good) EmeraldIncome else RoseExpense
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text = label, style = captionStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun bigNumberStyle() = Typography.titleLarge.copy(
    fontFamily = Lato,
    fontWeight = FontWeight.Bold,
    fontSize = 24.sp,
    letterSpacing = (-0.3).sp
)

private fun captionStyle() = Typography.bodySmall.copy(fontFamily = Lato, fontSize = 12.5.sp)

private fun labelStyle() = Typography.labelMedium.copy(fontFamily = Lato, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
