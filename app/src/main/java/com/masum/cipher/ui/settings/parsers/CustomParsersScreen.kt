package com.masum.cipher.ui.settings.parsers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.masum.cipher.R
import com.masum.cipher.core.data.local.entity.CustomParserRuleEntity
import com.masum.cipher.core.sms.CustomParserPresets
import com.masum.cipher.core.sms.CustomRuleParser
import compose.icons.LucideIcons
import compose.icons.lucideicons.ArrowLeft
import compose.icons.lucideicons.Plus
import compose.icons.lucideicons.Trash2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomParsersScreen(
    viewModel: CustomParsersViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var editing by remember { mutableStateOf<CustomParserRuleEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    val deletedMessage = stringResource(R.string.custom_parser_deleted)
    val undoLabel = stringResource(R.string.custom_parser_undo)

    LaunchedEffect(Unit) {
        viewModel.effect.collect { effect ->
            if (effect is CustomParsersContract.Effect.ShowUndoDelete) {
                val result = snackbarHostState.showSnackbar(
                    message = deletedMessage,
                    actionLabel = undoLabel,
                    duration = SnackbarDuration.Short
                )
                if (result == SnackbarResult.ActionPerformed) {
                    viewModel.handleIntent(CustomParsersContract.Intent.Restore(effect.rule))
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.custom_parsers_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(LucideIcons.ArrowLeft, contentDescription = null)
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = null; showEditor = true }) {
                Icon(LucideIcons.Plus, contentDescription = stringResource(R.string.custom_parser_add))
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = stringResource(R.string.custom_parsers_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!state.isLoading) {
                val ruleNames = state.rules.map { it.name }.toSet()
                val missingPresets = CustomParserPresets.ALL.filter { preset ->
                    preset.rules().any { it.name !in ruleNames }
                }
                if (missingPresets.isNotEmpty()) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            missingPresets.forEach { preset ->
                                AssistChip(
                                    onClick = {
                                        viewModel.handleIntent(CustomParsersContract.Intent.AddPreset(preset))
                                    },
                                    label = { Text(stringResource(R.string.custom_parser_add_preset, preset.name)) },
                                    leadingIcon = { Icon(LucideIcons.Plus, contentDescription = null) }
                                )
                            }
                        }
                    }
                }
            }
            if (!state.isLoading && state.rules.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.custom_parsers_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            }
            items(state.rules, key = { it.id }) { rule ->
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { editing = rule; showEditor = true }
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rule.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                rule.pattern,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                        Switch(
                            checked = rule.isEnabled,
                            onCheckedChange = {
                                viewModel.handleIntent(CustomParsersContract.Intent.SetEnabled(rule, it))
                            },
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        IconButton(onClick = { viewModel.handleIntent(CustomParsersContract.Intent.Delete(rule)) }) {
                            Icon(LucideIcons.Trash2, contentDescription = stringResource(R.string.custom_parser_delete))
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        RuleEditorDialog(
            initial = editing,
            fallbackCurrency = state.currencyCode,
            onDismiss = { showEditor = false },
            onSave = {
                viewModel.handleIntent(CustomParsersContract.Intent.Save(it))
                showEditor = false
            }
        )
    }
}

@Composable
private fun RuleEditorDialog(
    initial: CustomParserRuleEntity?,
    fallbackCurrency: String,
    onDismiss: () -> Unit,
    onSave: (CustomParserRuleEntity) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var source by remember { mutableStateOf(initial?.sourceFilter.orEmpty()) }
    var pattern by remember { mutableStateOf(initial?.pattern.orEmpty()) }
    var direction by remember { mutableStateOf(initial?.direction ?: CustomParserRuleEntity.DIRECTION_AUTO) }
    var currency by remember { mutableStateOf(initial?.currency.orEmpty()) }
    var sample by remember { mutableStateOf("") }

    val patternValidation = if (pattern.isBlank()) null else CustomRuleParser.validatePattern(pattern)
    val sourceValidation = CustomRuleParser.validateSourceFilter(source)
    val patternError = (patternValidation as? CustomRuleParser.Validation.Invalid)?.reason
    val sourceError = (sourceValidation as? CustomRuleParser.Validation.Invalid)?.reason
    val canSave = name.isNotBlank() && patternValidation is CustomRuleParser.Validation.Valid && sourceError == null

    fun draft() = CustomParserRuleEntity(
        id = initial?.id ?: 0,
        name = name.trim(),
        sourceFilter = source.trim(),
        pattern = pattern.trim(),
        direction = direction,
        currency = currency.trim().uppercase(),
        isEnabled = initial?.isEnabled ?: true,
        createdAt = initial?.createdAt ?: System.currentTimeMillis()
    )

    // Live preview of what the rule extracts from the sample message. The sample has no real
    // sender, so the source filter is skipped: this tests the body regex only.
    val preview = if (canSave && sample.isNotBlank()) {
        CustomRuleParser.parseWithRule(sample, null, draft().copy(sourceFilter = ""), fallbackCurrency)
    } else null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (initial == null) R.string.custom_parser_add else R.string.custom_parser_edit))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.custom_parser_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = source,
                    onValueChange = { source = it },
                    label = { Text(stringResource(R.string.custom_parser_source)) },
                    supportingText = { Text(sourceError ?: stringResource(R.string.custom_parser_source_hint)) },
                    isError = sourceError != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text(stringResource(R.string.custom_parser_pattern)) },
                    supportingText = { Text(patternError ?: stringResource(R.string.custom_parser_pattern_hint)) },
                    isError = patternError != null,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DirectionChip(R.string.custom_parser_dir_auto, CustomParserRuleEntity.DIRECTION_AUTO, direction) { direction = it }
                    DirectionChip(R.string.custom_parser_dir_expense, CustomParserRuleEntity.DIRECTION_EXPENSE, direction) { direction = it }
                    DirectionChip(R.string.custom_parser_dir_income, CustomParserRuleEntity.DIRECTION_INCOME, direction) { direction = it }
                }
                OutlinedTextField(
                    value = currency,
                    onValueChange = { currency = it.take(3) },
                    label = { Text(stringResource(R.string.custom_parser_currency)) },
                    supportingText = { Text(stringResource(R.string.custom_parser_currency_hint, fallbackCurrency)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = sample,
                    onValueChange = { sample = it },
                    label = { Text(stringResource(R.string.custom_parser_sample)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                if (sample.isNotBlank() && canSave) {
                    Text(
                        text = if (preview != null) {
                            stringResource(
                                R.string.custom_parser_preview_match,
                                preview.amount.toString(),
                                preview.currency,
                                preview.merchant,
                                stringResource(if (preview.isIncome) R.string.custom_parser_dir_income else R.string.custom_parser_dir_expense)
                            )
                        } else {
                            stringResource(R.string.custom_parser_preview_none)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (preview != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canSave, onClick = { onSave(draft()) }) {
                Text(stringResource(R.string.custom_parser_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.custom_parser_cancel)) }
        }
    )
}

@Composable
private fun DirectionChip(
    labelRes: Int,
    value: String,
    selected: String,
    onSelect: (String) -> Unit
) {
    FilterChip(
        selected = selected == value,
        onClick = { onSelect(value) },
        label = { Text(stringResource(labelRes)) }
    )
}
