package com.ultron.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ultron.ai.data.local.UpiContactEntity
import com.ultron.ai.payments.UpiPaymentLauncher
import com.ultron.ai.ui.theme.UltronBlack
import com.ultron.ai.ui.theme.UltronCrimson
import com.ultron.ai.ui.theme.UltronGold
import com.ultron.ai.ui.theme.UltronOrange
import com.ultron.ai.ui.theme.UltronOutline
import com.ultron.ai.ui.theme.UltronSurface
import com.ultron.ai.ui.theme.UltronTextMuted
import com.ultron.ai.ui.theme.UltronTextPrimary

@Composable
fun UpiVaultScreen(
    contacts: List<UpiContactEntity>,
    preferredUpiApp: String,
    onSelectPreferredUpiApp: (String) -> Unit,
    onAddContact: (String, String) -> Boolean,
    onDeleteContact: (Long) -> Unit,
    onPayContact: (UpiContactEntity, Double, String) -> Unit
) {
    val context = LocalContext.current
    val upiApps = remember(context) { UpiPaymentLauncher.getSelectableUpiApps(context) }

    var name by remember { mutableStateOf("") }
    var upiId by remember { mutableStateOf("") }
    var payTarget by remember { mutableStateOf<UpiContactEntity?>(null) }
    var payAmount by remember { mutableStateOf("") }
    var payAppOverride by remember(preferredUpiApp) { mutableStateOf(preferredUpiApp) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(UltronBlack)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.AccountBalanceWallet, contentDescription = null, tint = UltronGold)
            Text(
                text = "UPI DIRECTORY // ALL UPI APPS",
                color = UltronGold,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                letterSpacing = 1.5.sp
            )
        }
        Text(
            text = "Save any UPI handle (@okaxis, @ybl, @paytm, @fam). Say \"Pay 250 to Rahul via GPay/PhonePe/Paytm\" or pick a default app.",
            color = UltronTextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
        )

        // Preferred UPI Handler Strip (GPay, PhonePe, Paytm, BHIM, FamPay, CRED, Any/Ask)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 10.dp)
        ) {
            items(upiApps, key = { it.id }) { appOpt ->
                val targetValue = appOpt.packageName.orEmpty()
                val isSelected = if (targetValue.isEmpty()) {
                    preferredUpiApp.isBlank()
                } else {
                    preferredUpiApp.equals(targetValue, ignoreCase = true) ||
                        preferredUpiApp.equals(appOpt.label, ignoreCase = true)
                }
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectPreferredUpiApp(targetValue) },
                    label = {
                        Text(
                            text = appOpt.label,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = UltronOrange,
                        selectedLabelColor = UltronBlack,
                        containerColor = UltronSurface,
                        labelColor = UltronTextPrimary
                    )
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = UltronSurface,
            border = BorderStroke(1.dp, UltronOutline)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Contact Name (e.g. Rahul)", color = UltronTextMuted, fontSize = 12.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = UltronOrange,
                        unfocusedBorderColor = UltronOutline,
                        focusedTextColor = UltronTextPrimary,
                        unfocusedTextColor = UltronTextPrimary,
                        cursorColor = UltronGold
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = upiId,
                    onValueChange = { upiId = it },
                    label = { Text("UPI ID (e.g. rahul@okicici, @ybl, @fam)", color = UltronTextMuted, fontSize = 12.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = UltronOrange,
                        unfocusedBorderColor = UltronOutline,
                        focusedTextColor = UltronTextPrimary,
                        unfocusedTextColor = UltronTextPrimary,
                        cursorColor = UltronGold
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (onAddContact(name, upiId)) {
                            name = ""
                            upiId = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = UltronOrange, contentColor = UltronBlack),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.PersonAdd, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("SAVE UPI CONTACT", fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(contacts, key = { it.id }) { contact ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = UltronSurface,
                    border = BorderStroke(1.dp, UltronOutline)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = contact.name,
                                color = UltronGold,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = contact.upiId,
                                color = UltronTextMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                payTarget = contact
                                payAmount = ""
                                payAppOverride = preferredUpiApp
                            },
                            border = BorderStroke(1.dp, UltronOrange)
                        ) {
                            Icon(Icons.Default.Send, contentDescription = null, tint = UltronOrange)
                            Spacer(Modifier.width(4.dp))
                            Text("PAY", color = UltronOrange, fontSize = 12.sp)
                        }
                        IconButton(onClick = { onDeleteContact(contact.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = UltronCrimson)
                        }
                    }
                }
            }
        }
    }

    payTarget?.let { contact ->
        AlertDialog(
            onDismissRequest = { payTarget = null },
            containerColor = UltronSurface,
            title = { Text("Pay ${contact.name}", color = UltronGold, fontFamily = FontFamily.Monospace) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(contact.upiId, color = UltronTextMuted, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    OutlinedTextField(
                        value = payAmount,
                        onValueChange = { payAmount = it },
                        label = { Text("Amount (INR)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = UltronOrange,
                            unfocusedBorderColor = UltronOutline,
                            focusedTextColor = UltronTextPrimary,
                            unfocusedTextColor = UltronTextPrimary
                        )
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(upiApps, key = { "dlg_${it.id}" }) { appOpt ->
                            val targetValue = appOpt.packageName.orEmpty()
                            val isSelected = if (targetValue.isEmpty()) {
                                payAppOverride.isBlank()
                            } else {
                                payAppOverride.equals(targetValue, ignoreCase = true) ||
                                    payAppOverride.equals(appOpt.label, ignoreCase = true)
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = { payAppOverride = targetValue },
                                label = {
                                    Text(
                                        text = appOpt.label,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = UltronGold,
                                    selectedLabelColor = UltronBlack,
                                    containerColor = UltronBlack,
                                    labelColor = UltronTextPrimary
                                )
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amt = payAmount.toDoubleOrNull() ?: 0.0
                        if (amt > 0.0) {
                            onPayContact(contact, amt, payAppOverride)
                            payTarget = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = UltronOrange, contentColor = UltronBlack)
                ) {
                    Text("PAY VIA UPI", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { payTarget = null }) {
                    Text("CANCEL", color = UltronTextMuted)
                }
            }
        )
    }
}
