package app.farma.android.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.farma.android.FarmaStore
import app.farma.android.data.Categories
import app.farma.android.domain.Numbers

@Composable
fun StockScreen(store: FarmaStore, onOpenModal: (FarmaModal) -> Unit) {
    val canRecord = store.canRecord
    val items = store.items.filter { !it.archived }
    val feedItems = items.filter { it.category == Categories.FEED }
    var filter by rememberSaveable { mutableStateOf("All") }
    var message by rememberSaveable { mutableStateOf("") }
    val filters = listOf("All", "Low stock") + Categories.ALL
    val balances = store.balances
    val lowItems = items.filter { isLowStock(balances[it.id] ?: 0.0, it.reorderLevel) }
    val filtered = when (filter) {
        "All" -> items
        "Low stock" -> lowItems
        else -> items.filter { it.category == filter }
    }.sortedWith(
        compareBy<app.farma.android.data.Item> { Categories.ALL.indexOf(it.category).let { i -> if (i < 0) 99 else i } }
            .thenBy { it.createdAt }.thenBy { it.name.lowercase() }
    )

    TabPage {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 26.dp)
        ) {
            ScreenTitle(
                "Stock",
                subtitle = "${items.size} item${if (items.size == 1) "" else "s"}" + if (lowItems.isNotEmpty()) " · ${lowItems.size} need restocking" else ""
            ) {
                if (canRecord) {
                    SoftButton(
                        "Add", onClick = {
                            val preset = if (filter in Categories.ALL) filter else Categories.FEED
                            onOpenModal(FarmaModal.ItemSheet(null, preset))
                        }, icon = Icons.Rounded.Add, modifier = Modifier.width(108.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (message.isNotBlank()) {
                InfoBanner(message, tone = BannerTone.GOOD)
                Spacer(Modifier.height(10.dp))
            }

            if (items.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.Card, border = null, padding = 0.dp) {
                    EmptyState(
                        emoji = "📦", title = "Stock that counts itself",
                        body = "Add feed, medicines, chemicals, seeds or products. Every feeding, mix and treatment takes stock out automatically, so balances stay true."
                    )
                }
                if (canRecord) {
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton("Add common piggery feeds", onClick = {
                        val result = store.quickAddCommonFeeds()
                        message = result.fold(
                            onSuccess = { added -> "Added $added feed items. Open one to add stock and set a reorder level." },
                            onFailure = { it.message ?: "Could not add feed items" }
                        )
                    }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(9.dp))
                    SoftButton("Add a different item", onClick = { onOpenModal(FarmaModal.ItemSheet(null, Categories.FEED)) }, icon = Icons.Rounded.Add, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(16.dp))
                Text("Common feeds are Maize, No. 3, Weaner, Grower and W. Pellet. You can rename or archive any of them.", fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint)
                return@Column
            }

            if (canRecord && feedItems.isEmpty()) {
                PresetChip("＋ Add common piggery feeds", onClick = {
                    val result = store.quickAddCommonFeeds()
                    message = result.fold(
                        onSuccess = { added -> "Added $added common feed items. Set a reorder level on each item to get low-stock reminders." },
                        onFailure = { it.message ?: "Could not add feed items" }
                    )
                })
                Spacer(Modifier.height(9.dp))
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { f ->
                    val label = when (f) {
                        "Low stock" -> if (lowItems.isNotEmpty()) "Low stock (${lowItems.size})" else "Low stock"
                        "All" -> "All"
                        else -> f
                    }
                    PresetChip(label, selected = filter == f, onClick = { filter = f })
                }
            }
            Spacer(Modifier.height(12.dp))

            if (filtered.isEmpty()) {
                FarmaCard(containerColor = FarmaColors.Card, border = null) {
                    Text(
                        when (filter) {
                            "Low stock" -> "Nothing is low right now."
                            else -> "No $filter items yet."
                        },
                        style = MaterialTheme.typography.bodyLarge, color = FarmaColors.Ink
                    )
                    if (canRecord && filter == "Low stock") {
                        Spacer(Modifier.height(3.dp))
                        Text("Set a reorder level on an item to be reminded before it runs out.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    filtered.forEach { item ->
                        val balance = balances[item.id] ?: 0.0
                        val badge = stockBadge(balance, item.reorderLevel)
                        val low = isLowStock(balance, item.reorderLevel)
                        FarmaCard(
                            onClick = { onOpenModal(FarmaModal.ItemSheet(item.id, "")) },
                            padding = 13.dp, shape = RoundedCornerShape(20.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                EmojiBadge(categoryEmoji(item.category), size = 48.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(item.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = FarmaColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        listOfNotNull(
                                            item.category,
                                            if (item.batchNo.isNotBlank()) "Batch ${item.batchNo}" else null,
                                            if (item.expiryDate.isNotBlank()) "Exp ${app.farma.android.domain.Dates.short(item.expiryDate)}" else null
                                        ).joinToString(" · "),
                                        fontSize = 12.sp, color = FarmaColors.Quiet
                                    )
                                    if (item.reorderLevel > 0.0) {
                                        Spacer(Modifier.height(4.dp))
                                        Text("Reorder at ${Numbers.qty(item.reorderLevel)} ${item.unit}", fontSize = 11.sp, color = if (low) FarmaColors.Amber else FarmaColors.Faint, fontWeight = if (low) FontWeight.SemiBold else FontWeight.Normal)
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        "${Numbers.qty(balance)}", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                                        color = when { balance < 0.0 -> FarmaColors.Red; low -> FarmaColors.Amber; item.reorderLevel == 0.0 && balance <= 0.0 -> FarmaColors.Faint; else -> FarmaColors.Ink },
                                        lineHeight = 26.sp
                                    )
                                    Text(item.unit, fontSize = 11.sp, color = FarmaColors.Quiet)
                                    if (badge != null) {
                                        Spacer(Modifier.height(4.dp))
                                        StatusBadge(
                                            badge,
                                            if (balance < 0.0) FarmaColors.RedSoft else FarmaColors.AmberSoft,
                                            if (balance < 0.0) FarmaColors.Red else FarmaColors.Amber
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Stock changes are kept as a ledger. Feedings, medicine and mixes deduct automatically; tap an item to add stock or make a correction.",
                fontSize = 12.sp, lineHeight = 17.sp, color = FarmaColors.Faint
            )
        }
    }
}
