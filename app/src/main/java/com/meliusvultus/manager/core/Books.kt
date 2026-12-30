package com.meliusvultus.manager.core

import java.math.BigDecimal

/* The same records and the same money rules as the web app (index.html). */

@Suppress("UNCHECKED_CAST")
fun Obj.obj(k: String): Obj? = this[k] as? LinkedHashMap<String, Any?>
@Suppress("UNCHECKED_CAST")
fun Obj.list(k: String): List<Obj> = (this[k] as? List<*>)?.filterIsInstance<LinkedHashMap<*, *>>() as List<Obj>? ?: emptyList()
@Suppress("UNCHECKED_CAST")
fun Obj.arr(k: String): ArrayList<Any?> = (this[k] as? ArrayList<Any?>) ?: ArrayList<Any?>().also { this[k] = it }
fun Obj.str(k: String): String = this[k]?.toString() ?: ""
fun Obj.num(k: String): Double = when (val v = this[k]) { is Number -> v.toDouble(); is String -> v.toDoubleOrNull() ?: 0.0; else -> 0.0 }
fun Obj.flag(k: String): Boolean = when (val v = this[k]) { null -> false; is Boolean -> v; is Number -> v.toDouble() != 0.0; is String -> v.isNotEmpty(); else -> true }
fun obj(vararg p: Pair<String, Any?>): Obj = Obj().also { o -> p.forEach { o[it.first] = it.second } }
fun number(d: Double): BigDecimal = if (d == Math.floor(d)) BigDecimal.valueOf(d.toLong()) else BigDecimal.valueOf(d)

val MEASURES_TOP = listOf("shoulder", "chest", "stomach", "bicep", "sleeve length", "neck", "top length", "chest width", "back width")
val MEASURES_LOW = listOf("waist", "hip", "thigh", "calf point", "calf", "length", "ankle")
val METHODS = listOf("Cash", "Bank transfer", "Card", "Mobile money", "Paystack")

class Books(val root: Obj) {
    val biz: Obj get() = root.obj("biz") ?: Obj()
    val orders get() = root.list("orders")
    val clients get() = root.list("clients")
    val liveOrders get() = orders.filter { !it.flag("cancelled") }
    fun order(id: String) = orders.firstOrNull { it.str("id") == id }
    fun client(id: String) = clients.firstOrNull { it.str("id") == id }
    fun staffName(id: String) = root.list("staff").firstOrNull { it.str("id") == id }?.str("name") ?: ""

    fun title(o: Obj) = o.list("items").map { it.str("desc") }.filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { "Order" }
    private fun preVat(o: Obj) = o.list("items").sumOf { it.num("price") * it.num("qty") } - o.num("discount") + o.num("logistics")
    private fun vatOn(o: Obj) = Math.round(preVat(o) * o.num("vat")) / 100.0
    private fun credits(o: Obj) = if (o.flag("cancelled")) 0.0 else
        o.list("pay").filter { it.flag("credit") }.sumOf { -it.num("amt") } + o.list("back").sumOf { it.num("off") }
    fun total(o: Obj) = preVat(o) + vatOn(o) - credits(o)
    fun paid(o: Obj) = o.list("pay").sumOf { it.num("amt") }
    fun balance(o: Obj) = total(o) - paid(o)

    fun stages(o: Obj): List<String> {
        val type = if (o.str("type") == "RTW") "RTW" else "MTM"
        val own = (biz.obj("stages")?.get(type) as? List<*>)?.map { it.toString() }
        if (own != null && own.size > 1) return own.filter { it != "Delivered" } + "Delivered"
        return if (type == "RTW") listOf("Enquiry", "Cutting", "Sewing", "Finishing", "Ready", "Delivered")
        else listOf("Enquiry", "Measured", "Pattern", "Toile", "Fitting", "Finishing", "Ready", "Delivered")
    }

    fun money(n: Double): String {
        val f = java.text.DecimalFormat("#,##0", java.text.DecimalFormatSymbols(java.util.Locale.US)).apply { roundingMode = java.math.RoundingMode.HALF_UP }
        val cur = biz.str("cur").ifEmpty { "\u20A6" }
        return if (biz.str("curpos") == "after") "${f.format(n)} $cur" else "$cur${f.format(n)}"
    }

    /* ---- changes. Each returns null, or the reason nothing was changed ---- */

    private fun log(act: String, what: String, detail: String, now: String) {
        val l = root.arr("log")
        l.add(0, obj("t" to now, "act" to act, "what" to what, "detail" to detail))
        while (l.size > 500) l.removeAt(l.size - 1)
    }

    fun setStage(id: String, stage: String, today: String, now: String): String? {
        val o = order(id) ?: return "That order no longer exists"
        if (o.flag("cancelled")) return "That order is cancelled"
        if (o.str("stage") == "Delivered") return "That order is already delivered"
        if (stage !in stages(o)) return "That stage does not exist"
        o["stage"] = stage
        if ((stage == "Ready" || stage == "Delivered") && !o.flag("readyAt")) o["readyAt"] = today
        if (stage == "Delivered") {
            val d = o.obj("delivery") ?: obj("mode" to "Pickup").also { o["delivery"] = it }
            d["status"] = "Delivered"; d["date"] = today
        }
        log("Edited", "Order #${o.str("no")}", "Stage: $stage (Android)", now)
        return null
    }

    /* payId is made once by the caller, so a retry can never record the same payment twice */
    fun addPayment(id: String, payId: String, amount: Double, method: String, today: String, now: String): String? {
        val o = order(id) ?: return "That order no longer exists"
        if (o.flag("cancelled")) return "That order is cancelled"
        if (!(amount > 0)) return "Enter a payment amount"
        if (o.list("pay").any { it.str("id") == payId }) return null
        o.arr("pay").add(obj("id" to payId, "date" to today, "amt" to number(amount), "method" to method))
        log("Payment", "#${o.str("no")} by $method", "${money(amount)} (Android)", now)
        return null
    }

    fun addClient(id: String, name: String, phone: String, notes: String, now: String): String? {
        if (name.isBlank()) return "Enter a name"
        if (clients.any { it.str("id") == id }) return null
        if (clients.any { it.str("name").trim().equals(name.trim(), true) && it.str("phone").filter(Char::isDigit) == phone.filter(Char::isDigit) })
            return "That client is already saved"
        root.arr("clients").add(obj("id" to id, "name" to name.trim(), "phone" to phone.trim(), "handle" to "", "notes" to notes.trim(),
            "bday" to "", "email" to "", "meas" to ArrayList<Any?>()))
        log("Added", "Client ${name.trim()}", "Android", now)
        return null
    }

    fun addMeasurements(clientId: String, values: Map<String, Double>, today: String, now: String): String? {
        val c = client(clientId) ?: return "That client no longer exists"
        if (values.isEmpty()) return "Enter at least one measurement"
        val v = Obj(); values.forEach { (k, x) -> v[k] = number(x) }
        val entry = obj("date" to today, "v" to v)
        if (c.list("meas").none { Json.write(it) == Json.write(entry) }) c.arr("meas").add(entry)
        log("Added", "Measurements for ${c.str("name")}", "Android", now)
        return null
    }
}
