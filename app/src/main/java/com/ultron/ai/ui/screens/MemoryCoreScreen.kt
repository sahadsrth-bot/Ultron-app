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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ultron.ai.data.local.MemoryFactEntity
import com.ultron.ai.ui.theme.UltronBlack
import com.ultron.ai.ui.theme.UltronCrimson
import com.ultron.ai.ui.theme.UltronGold
import com.ultron.ai.ui.theme.UltronOrange
import com.ultron.ai.ui.theme.UltronOutline
import com.ultron.ai.ui.theme.UltronSurface
import com.ultron.ai.ui.theme.UltronTextMuted
import com.ultron.ai.ui.theme.UltronTextPrimary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MemoryCoreScreen(
    facts: List<MemoryFactEntity>,
    onAddFact: (String) -> Unit,
    onDeleteFact: (Long) -> Unit
) {
    var draftFact by remember { mutableStateOf("") }
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(UltronBlack)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Memory, contentDescription = null, tint = UltronGold)
            Text(
                text = "MEMORY CORE // ${facts.size} NODES",
                color = UltronGold,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                letterSpacing = 1.6.sp
            )
        }
        Text(
            text = "Persisted locally in Room. Ultron writes here automatically via save_memory() and retrieves via recall_memories().",
            color = UltronTextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draftFact,
                onValueChange = { draftFact = it },
                placeholder = { Text("Inject manual memory fact...", color = UltronTextMuted, fontSize = 13.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = UltronOrange,
                    unfocusedBorderColor = UltronOutline,
                    focusedTextColor = UltronTextPrimary,
                    unfocusedTextColor = UltronTextPrimary,
                    cursorColor = UltronGold,
                    focusedContainerColor = UltronSurface,
                    unfocusedContainerColor = UltronSurface
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (draftFact.isNotBlank()) {
                        onAddFact(draftFact)
                        draftFact = ""
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = UltronOrange, contentColor = UltronBlack)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Save Fact")
            }
        }

        Spacer(Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (facts.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = UltronSurface,
                        border = BorderStroke(1.dp, UltronOutline)
                    ) {
                        Text(
                            text = "No memory nodes stored yet. Say \"Remember that...\" to Ultron.",
                            color = UltronTextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(facts, key = { it.id }) { fact ->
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
                                    text = fact.fact,
                                    color = UltronTextPrimary,
                                    fontSize = 14.sp
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "STORED ${dateFmt.format(Date(fact.createdAt))}",
                                    color = UltronOrange,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            }
                            IconButton(onClick = { onDeleteFact(fact.id) }) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Delete Memory",
                                    tint = UltronCrimson
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
