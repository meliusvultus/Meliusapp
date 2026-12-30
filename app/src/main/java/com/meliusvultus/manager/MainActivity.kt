package com.meliusvultus.manager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.meliusvultus.manager.core.*
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

private fun today() = LocalDate.now().toString()
private fun now() = Instant.now().toString()
private fun newId() = UUID.randomUUID().toString().replace("-", "").take(12)

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFFC9A266), background = Color(0xFF14120E), surface = Color(0xFF14120E))
            else lightColorScheme(primary = Color(0xFF17140F), background = Color(0xFFF6F4EE), surface = Color(0xFFF6F4EE))
            MaterialTheme(colorScheme = colors) { Surface(Modifier.fillMaxSize()) { App(vm) } }
        }
    }
}

@Composable
private fun App(vm: MainViewModel) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) { vm.message?.let { snack.showSnackbar(it); vm.message = null } }
    var tab by rememberSaveable { mutableStateOf("Home") }
    var orderId by rememberSaveable { mutableStateOf<String?>(null) }
    var clientId by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(vm.signedIn && (orderId != null || clientId != null || tab != "Home")) {
        if (orderId != null) orderId = null else if (clientId != null) clientId = null else tab = "Home"
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (vm.signedIn) NavigationBar {
                listOf("Home" to "⌂", "Orders" to "≡", "Clients" to "☺").forEach { (name, icon) ->
                    NavigationBarItem(selected = tab == name, onClick = { tab = name; orderId = null; clientId = null },
                        icon = { Text(icon) }, label = { Text(name) })
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val books = vm.books
            when {
                !vm.signedIn -> SignIn(vm)
                books == null -> Column(Modifier.padding(16.dp)) {
                    Text(if (vm.busy) "Loading your books…" else "Your books are not loaded.")
                    Button({ vm.refresh() }, enabled = !vm.busy) { Text("Try again") }
                    TextButton({ vm.signOut() }) { Text("Sign out") }
                }
                else -> {
                    val o = orderId?.let(books::order)
                    val c = clientId?.let(books::client)
                    when {
                        o != null -> OrderScreen(vm, books, o)
                        c != null -> ClientScreen(vm, books, c) { orderId = it }
                        tab == "Orders" -> Orders(books) { orderId = it }
                        tab == "Clients" -> Clients(vm, books) { clientId = it }
                        else -> Home(vm, books) { orderId = it }
                    }
                }
            }
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Text, secret: Boolean = false) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
}

@Composable
private fun SignIn(vm: MainViewModel) {
    var url by rememberSaveable { mutableStateOf(vm.savedUrl) }
    var key by rememberSaveable { mutableStateOf(vm.savedKey) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Melius Vultus", style = MaterialTheme.typography.headlineMedium)
        Text("Sign in with the same Supabase details as the web app.")
        Field(url, { url = it }, "Project URL", KeyboardType.Uri)
        Field(key, { key = it }, "Publishable (anon) key")
        Field(email, { email = it }, "Email", KeyboardType.Email)
        Field(password, { password = it }, "Password", KeyboardType.Password, secret = true)
        Button({ vm.signIn(url, key, email, password) }, Modifier.fillMaxWidth(), enabled = !vm.busy) { Text("Sign in") }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 16.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

@Composable
private fun OrderRow(b: Books, o: Obj, open: (String) -> Unit) {
    val late = o.str("stage") != "Delivered" && o.str("due").isNotEmpty() && o.str("due") < today()
    val bal = b.balance(o)
    ListItem(
        modifier = Modifier.clickable { open(o.str("id")) },
        headlineContent = { Text("#${o.str("no")} ${b.title(o)}") },
        supportingContent = { Text("${b.client(o.str("client"))?.str("name") ?: ""} · ${if (o.flag("cancelled")) "Cancelled" else o.str("stage")} · due ${o.str("due")}" + if (late) " (overdue)" else "") },
        trailingContent = { if (!o.flag("cancelled") && bal > 0) Text(b.money(bal), color = MaterialTheme.colorScheme.error) })
    HorizontalDivider()
}

@Composable
private fun Home(vm: MainViewModel, b: Books, open: (String) -> Unit) {
    val active = b.liveOrders.filter { it.str("stage") != "Delivered" }.sortedBy { it.str("due").ifEmpty { "9999" } }
    val owed = b.liveOrders.sumOf { maxOf(b.balance(it), 0.0) }
    val soon = LocalDate.now().plusDays(7).toString()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item {
            Text(b.biz.str("name"), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.headlineSmall)
            Row { TextButton({ vm.refresh() }) { Text("Refresh") }; TextButton({ vm.signOut() }) { Text("Sign out") } }
            listOf("Orders in progress" to "${active.size}", "Ready" to "${active.count { it.str("stage") == "Ready" }}",
                "Overdue" to "${active.count { it.str("due").isNotEmpty() && it.str("due") < today() }}", "Owed to you" to b.money(owed)).forEach { (label, value) ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), Arrangement.SpaceBetween) { Text(label); Text(value, fontWeight = FontWeight.Bold) }
                }
            }
            Heading("Due within a week")
        }
        items(active.filter { it.str("due") <= soon }, key = { it.str("id") }) { OrderRow(b, it, open) }
    }
}

@Composable
private fun Orders(b: Books, open: (String) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    val list = b.orders.sortedWith(compareBy({ it.flag("cancelled") }, { it.str("stage") == "Delivered" }, { it.str("due").ifEmpty { "9999" } }))
        .filter { q.isBlank() || "${it.str("no")} ${b.title(it)} ${b.client(it.str("client"))?.str("name")} ${it.str("stage")}".contains(q.trim(), true) }
    Column(Modifier.padding(horizontal = 12.dp)) {
        Field(q, { q = it }, "Search orders")
        LazyColumn { items(list, key = { it.str("id") }) { OrderRow(b, it, open) } }
    }
}

@Composable
private fun OrderScreen(vm: MainViewModel, b: Books, o: Obj) {
    val id = o.str("id")
    var amount by rememberSaveable { mutableStateOf("") }
    var method by rememberSaveable { mutableStateOf(METHODS.first()) }
    var payId by rememberSaveable { mutableStateOf(newId()) }
    var confirmStage by remember { mutableStateOf<String?>(null) }
    var confirmPay by remember { mutableStateOf(false) }
    val closed = o.flag("cancelled") || o.str("stage") == "Delivered"
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("#${o.str("no")} ${b.title(o)}", style = MaterialTheme.typography.headlineSmall)
        Text("${b.client(o.str("client"))?.str("name") ?: ""} · due ${o.str("due")}")
        b.staffName(o.str("tailor")).let { if (it.isNotEmpty()) Text("Tailor: $it") }
        Heading("Items")
        o.list("items").forEach { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("${it.str("desc")} × ${it.str("qty")}"); Text(b.money(it.num("price") * it.num("qty"))) } }
        Heading("Money")
        listOf("Total" to b.total(o), "Paid" to b.paid(o), "Balance" to b.balance(o)).forEach { (k, v) -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(k); Text(b.money(v)) } }
        Heading("Stage: ${if (o.flag("cancelled")) "Cancelled" else o.str("stage")}")
        if (!closed) b.stages(o).filter { it != o.str("stage") }.forEach { s ->
            OutlinedButton({ confirmStage = s }, Modifier.fillMaxWidth(), enabled = !vm.busy) { Text("Move to $s") }
        }
        if (!o.flag("cancelled")) {
            Heading("Record a payment")
            Field(amount, { amount = it }, "Amount", KeyboardType.Decimal)
            METHODS.forEach { m -> Row(Modifier.clickable { method = m }, verticalAlignment = Alignment.CenterVertically) { RadioButton(method == m, { method = m }); Text(m) } }
            Button({ confirmPay = true }, Modifier.fillMaxWidth(), enabled = !vm.busy && (amount.toDoubleOrNull() ?: 0.0) > 0) { Text("Record payment") }
        }
    }
    confirmStage?.let { s ->
        Confirm("Move order #${o.str("no")} to $s?", { confirmStage = null }) { vm.change { it.setStage(id, s, today(), now()) } }
    }
    if (confirmPay) {
        val value = amount.toDoubleOrNull() ?: 0.0
        val over = if (value > b.balance(o)) " This is more than the ${b.money(maxOf(b.balance(o), 0.0))} still owed." else ""
        Confirm("Record ${b.money(value)} by $method?$over", { confirmPay = false }) {
            val pid = payId
            vm.change({ amount = ""; payId = newId() }) { it.addPayment(id, pid, value, method, today(), now()) }
        }
    }
}

@Composable
private fun Confirm(text: String, close: () -> Unit, yes: () -> Unit) {
    AlertDialog(onDismissRequest = close, text = { Text(text) },
        confirmButton = { TextButton({ close(); yes() }) { Text("Yes") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
private fun Clients(vm: MainViewModel, b: Books, open: (String) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    val list = b.clients.sortedBy { it.str("name").lowercase() }.filter { q.isBlank() || "${it.str("name")} ${it.str("phone")}".contains(q.trim(), true) }
    Column(Modifier.padding(horizontal = 12.dp)) {
        Field(q, { q = it }, "Search clients")
        TextButton({ adding = true }) { Text("Add client") }
        LazyColumn {
            items(list, key = { it.str("id") }) {
                ListItem(modifier = Modifier.clickable { open(it.str("id")) }, headlineContent = { Text(it.str("name")) }, supportingContent = { Text(it.str("phone")) })
                HorizontalDivider()
            }
        }
    }
    if (adding) AlertDialog(onDismissRequest = { adding = false }, title = { Text("New client") },
        text = { Column { Field(name, { name = it }, "Name"); Field(phone, { phone = it }, "Phone or WhatsApp", KeyboardType.Phone); Field(notes, { notes = it }, "Style notes") } },
        confirmButton = { TextButton({
            val id = newId()
            vm.change({ name = ""; phone = ""; notes = ""; adding = false }) { it.addClient(id, name, phone, notes, now()) }
        }, enabled = !vm.busy && name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton({ adding = false }) { Text("Cancel") } })
}

@Composable
private fun ClientScreen(vm: MainViewModel, b: Books, c: Obj, open: (String) -> Unit) {
    val id = c.str("id")
    var editing by rememberSaveable { mutableStateOf(false) }
    val values = remember { mutableStateMapOf<String, String>() }
    val last = c.list("meas").lastOrNull()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(c.str("name"), style = MaterialTheme.typography.headlineSmall)
        Text(c.str("phone"))
        if (c.str("notes").isNotEmpty()) Text(c.str("notes"))
        Heading("Latest measurements (${b.biz.str("unit")})" + (last?.let { " · ${it.str("date")}" } ?: ""))
        val v = last?.obj("v")
        if (v == null) Text("None yet.") else (MEASURES_TOP + MEASURES_LOW).filter { v[it] != null }.forEach {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text(it); Text(v.str(it)) }
        }
        TextButton({ editing = !editing }) { Text(if (editing) "Close" else "New measurements") }
        if (editing) {
            (MEASURES_TOP + MEASURES_LOW).forEach { m -> Field(values[m] ?: "", { values[m] = it }, m, KeyboardType.Decimal) }
            Button({
                val typed = values.mapNotNull { (k, x) -> x.toDoubleOrNull()?.let { k to it } }.toMap()
                vm.change({ values.clear(); editing = false }) { it.addMeasurements(id, typed, today(), now()) }
            }, Modifier.fillMaxWidth(), enabled = !vm.busy) { Text("Save measurements") }
        }
        Heading("Orders")
        b.orders.filter { it.str("client") == id }.forEach { OrderRow(b, it, open) }
    }
}
