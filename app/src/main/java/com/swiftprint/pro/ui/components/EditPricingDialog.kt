package com.swiftprint.pro.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.prefs.BusinessSettings
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import java.util.Locale

fun sanitizeDecimalInput(raw: String): String {
    val cleaned = raw.replace(",", ".").filter { it.isDigit() || it == '.' }
    val firstDot = cleaned.indexOf('.')
    return if (firstDot == -1) {
        cleaned
    } else {
        cleaned.substring(0, firstDot + 1) + cleaned.substring(firstDot + 1).replace(".", "")
    }
}

fun formatRateField(value: Double): String {
    return if (value % 1.0 == 0.0) value.toInt().toString()
    else String.format(Locale.US, "%.2f", value)
}

@Composable
fun EditPricingDialog(
    settings: BusinessSettings,
    onSave: (currency: String, bwCost: Double, colorCost: Double, bwSell: Double, colorSell: Double) -> Unit,
    onDismiss: () -> Unit
) {
    var currency by remember(settings) { mutableStateOf(settings.currencySymbol) }
    var bwCost by remember(settings) { mutableStateOf(formatRateField(settings.bwCostPerPage)) }
    var colorCost by remember(settings) { mutableStateOf(formatRateField(settings.colorCostPerPage)) }
    var bwSell by remember(settings) { mutableStateOf(formatRateField(settings.bwSellPricePerPage)) }
    var colorSell by remember(settings) { mutableStateOf(formatRateField(settings.colorSellPricePerPage)) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val bwCostNum = bwCost.toDoubleOrNull()
    val colorCostNum = colorCost.toDoubleOrNull()
    val bwSellNum = bwSell.toDoubleOrNull()
    val colorSellNum = colorSell.toDoubleOrNull()
    val bwProfit = ((bwSellNum ?: 0.0) - (bwCostNum ?: 0.0)).coerceAtLeast(0.0)
    val colorProfit = ((colorSellNum ?: 0.0) - (colorCostNum ?: 0.0)).coerceAtLeast(0.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.TrendingUp, contentDescription = null, tint = EmeraldSuccess) },
        title = { Text("Set Printing Cost & Shop Rates") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = currency,
                    onValueChange = { currency = it.take(6) },
                    label = { Text("Currency Symbol (e.g. LKR, $, Rs)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = bwCost,
                        onValueChange = { bwCost = sanitizeDecimalInput(it); errorMsg = null },
                        label = { Text("B&W Cost / pg") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = bwSell,
                        onValueChange = { bwSell = sanitizeDecimalInput(it); errorMsg = null },
                        label = { Text("B&W Price / pg") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = colorCost,
                        onValueChange = { colorCost = sanitizeDecimalInput(it); errorMsg = null },
                        label = { Text("Color Cost / pg") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = colorSell,
                        onValueChange = { colorSell = sanitizeDecimalInput(it); errorMsg = null },
                        label = { Text("Color Price / pg") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = EmeraldSuccess.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val sym = currency.trim().ifEmpty { "LKR" }
                    Text(
                        text = "Profit/Page → B&W: $sym ${formatRateField(bwProfit)}  •  Color: $sym ${formatRateField(colorProfit)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldSuccess,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }

                if (errorMsg != null) {
                    Text(errorMsg!!, style = MaterialTheme.typography.labelMedium, color = CoralError)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (bwCostNum == null || colorCostNum == null || bwSellNum == null || colorSellNum == null) {
                        errorMsg = "Please enter valid numbers for all 4 cost/price fields."
                    } else {
                        onSave(
                            currency.trim().ifEmpty { "LKR" },
                            bwCostNum,
                            colorCostNum,
                            bwSellNum,
                            colorSellNum
                        )
                        onDismiss()
                    }
                }
            ) {
                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save Rates")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
