package il.co.magic3d.admin

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/** A discount in percent or in shekels. */
private data class Cut(val text: String = "", val percent: Boolean = true) {
  val value get() = text.amount()?.let(::cents)
  val wrong get() = text.isNotBlank() && (value == null || value!! < 0 || percent && value!! > 100)
  /** In agorot, by the same rule as the server (custom-receipt/lines.ts). */
  fun off(amount: Long): Long { val v = value ?: return 0; val a = Math.round(v * 100); return minOf(amount, if (percent) Math.round(amount * a / 10000.0) else a) }
  fun json(): Any = value?.takeIf { it > 0 }?.let { json("type" to if (percent) "percent" else "sum", "value" to it) } ?: JSONObject.NULL
}
private data class Item(val name: String, val detail: String, val price: String, val count: Int, val picture: String, val shop: Boolean, val cut: Cut = Cut(), val open: Boolean = false) {
  val before get() = Math.round((price.amount() ?: 0.0) * 100) * count
  val after get() = before - cut.off(before)
  val ok get() = name.isNotBlank() && (price.amount() ?: -1.0) >= 0 && !cut.wrong
}
private val PAY = listOf("cash" to "מזומן", "bit" to "ביט", "paybox" to "פייבוקס", "transfer" to "העברה")

@Composable
private fun CutField(label: String, cut: Cut, onChange: (Cut) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
  Field(label, cut.text, Modifier.weight(1f), number = true, error = cut.wrong) { onChange(cut.copy(text = it.take(9))) }
  Box(Modifier.width(120.dp)) { Filters(listOf("p" to "%", "s" to "₪"), if (cut.percent) "p" else "s") { onChange(cut.copy(percent = it == "p")) } }
}

/** The receipt of a custom job: what was ordered is already in, and everything can be changed before it goes out. */
@Composable
fun ReceiptScreen(store: Store, id: String) {
  val o = store.orders.find { it.id == id } ?: return Empty("ההזמנה לא נמצאה")
  val context = LocalContext.current
  val lines = remember { mutableStateListOf<Item>().apply {
    val items = o.rows("items")
    items.forEach { i ->
      val p = store.products.find { it.id.isNotEmpty() && it.id == i.s("productId") }; val count = maxOf(1, i.i("quantity"))
      val price = unitOf(i).takeIf { it > 0 } ?: p?.let(::shelf) ?: if (items.size == 1) o.n("final_price") / count else 0.0
      add(Item(i.itemName(), (i.colors(store) + listOf(i.s("size"), i.s("customText"))).filter { it.isNotBlank() }.joinToString(", "), if (price > 0) num(price) else "", count, i.picture(store), p != null))
    }
  } }
  var whole by remember { mutableStateOf(Cut()) }; var pay by remember { mutableStateOf("") }; var query by remember { mutableStateOf("") }; var ask by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) { store.loadLive() }
  val sum = lines.sumOf { it.after }; val total = (sum - whole.off(sum)) / 100.0; val full = lines.sumOf { it.before } / 100.0
  val test = store.live == false
  if (ask) Confirm(if (test) "להפיק קבלת ניסיון על ${money(total)}? היא לא תישמר ולא תישלח." else "להפיק קבלה על ${money(total)}, שולם ב${PAY.first { it.first == pay }.second}? אחרי שקבלה יצאה אי אפשר למחוק אותה.", "הפקה", { ask = false }) {
    store.makeReceipt(o, json("pay" to pay, "total" to total, "discount" to whole.json()).put("lines", JSONArray(lines.map { l -> json("name" to listOf(l.name.trim(), l.detail.trim()).filter { it.isNotEmpty() }.joinToString(", "), "quantity" to l.count, "price" to cents(l.price.amount() ?: 0.0), "discount" to l.cut.json()) }))) { context.open(it) }
  }
  Page {
    if (test) item { Panel { Text("התשלומים עוד במצב בדיקות", style = MaterialTheme.typography.titleMedium, color = Warn); Quiet("אפשר לנסות. תצא קבלת ניסיון בלבד, בלי לשמור ובלי לשלוח ללקוח.") } }
    item { Panel { Line("לקוח", o.s("customer_name")); Line("הזמנה", ltr(o.number)); if (o.n("final_price") > 0) Line("סוכם בהזמנה", money(o.n("final_price"))) } }
    items(lines.size) { i -> val l = lines[i]
      Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Photo(l.picture, 46, 12)
          Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { if (l.shop) Text(l.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(money(l.after / 100.0), color = Accent, style = MaterialTheme.typography.titleSmall); if (l.after < l.before) Text(money(l.before / 100.0), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, textDecoration = TextDecoration.LineThrough) }
          Quantity(l.count, { lines.removeAt(i) }) { lines[i] = lines[i].copy(count = it) }
        }
        if (!l.shop) Field("מה הוזמן", l.name) { lines[i] = lines[i].copy(name = it.take(200)) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Field("מחיר ליחידה ₪", l.price, Modifier.weight(1f), number = true, error = l.price.isNotBlank() && l.price.amount() == null) { lines[i] = lines[i].copy(price = it.take(12)) }; Field("פרטים", l.detail, Modifier.weight(1.4f)) { lines[i] = lines[i].copy(detail = it.take(180)) } }
        if (l.open || l.cut.text.isNotBlank()) CutField("הנחה למוצר", l.cut) { lines[i] = lines[i].copy(cut = it) } else TextButton({ lines[i] = lines[i].copy(open = true) }) { Text("הנחה למוצר הזה") }
      }
    }
    item { SearchBox(query, "הוספת מוצר מהחנות") { query = it } }
    val hits = if (query.isBlank()) emptyList() else store.products.filter { query.trim().lowercase() in it.s("name").lowercase() }.take(6)
    if (hits.isNotEmpty()) item { Group(hits.map { p -> { Cell({ lines.add(Item(p.s("name"), "", num(shelf(p)), 1, p.s("image_url"), true)); query = "" }, false) { Photo(p.s("image_url"), 46, 12); Text(p.s("name"), Modifier.weight(1f).padding(horizontal = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis); Quiet(money(shelf(p))) } } }, 78) }
    item { Second("שורה מותאמת אישית", Modifier.fillMaxWidth(), Icons.Rounded.Add) { lines.add(Item("", "", "", 1, "", false)) } }
    item { Panel {
      Heading("הנחה על כל הקבלה"); CutField("הנחה (לא חובה)", whole) { whole = it }
    } }
    item { Panel { Heading("איך שולם"); Filters(PAY, pay) { pay = it }; if (pay.isEmpty()) Quiet("בוחרים אחד, כדי שיופיע נכון בקבלה.") } }
    item { Panel {
      if (total < full) { Line("לפני הנחה", money(full)); Line("הנחה", money(cents(full - total)), Good) }
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("לתשלום", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(money(total), style = MaterialTheme.typography.headlineMedium, color = Accent) }
      Quiet("המחירים כוללים מע״מ.")
    } }
    item { Main(if (store.busy) "מפיק..." else if (test) "קבלת ניסיון" else "הפקת הקבלה", !store.busy && store.live != null && lines.isNotEmpty() && lines.all { it.ok } && !whole.wrong && pay.isNotEmpty() && total > 0, Icons.AutoMirrored.Rounded.ReceiptLong) { ask = true } }
    if (!test) item { Caption(if (o.s("customer_email").isBlank()) "להזמנה אין מייל, ולכן הקבלה לא תישלח ללקוח לבד." else "הקבלה תישלח ל־${ltr(o.s("customer_email"))}.") }
  }
}
