package il.co.magic3d.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One line of the checklist. The whole row is the button. */
@Composable
private fun Tick(on: Boolean, title: String, about: String, picture: String?, count: Int, onClick: () -> Unit) = Box(Modifier.semantics { stateDescription = if (on) "נבדק" else "לא נבדק" }) {
  Cell(onClick, false) {
    if (picture != null) { Photo(picture, 58); Spacer(Modifier.width(14.dp)) }
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
      if (about.isNotBlank()) Quiet(about)
    }
    if (count > 1) Text(ltr("×$count"), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.headlineSmall, color = Accent)
    Box(Modifier.size(32.dp).background(if (on) Mint else MaterialTheme.colorScheme.surfaceVariant, CircleShape), Alignment.Center) { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), Color.White) }
  }
}

/** Opens only from a scanned label: everything is checked in front of the customer, and then the order is handed over. */
@Composable
fun HandoverScreen(store: Store, id: String) {
  val o = store.orders.find { it.id == id }
  if (o == null || store.handing != id) return Empty("הרשימה נפתחת כשסורקים את המדבקה שעל השקית.", Icons.Rounded.QrCodeScanner)
  val haptic = LocalHapticFeedback.current; val items = o.rows("items")
  val keys = items.indices.map { "$it" } + listOfNotNull("money".takeIf { !o.paid && o.left > 0 }, "deposit".takeIf { o.deposit > 0 && o.left <= 0 }, "receipt".takeIf { o.paid })
  var done by rememberSaveable { mutableStateOf(listOf<String>()) }
  fun flip(k: String) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); done = if (k in done) done - k else done + k }
  Page {
    item { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { Initial(o.s("customer_name"), 84); Text(o.s("customer_name"), style = MaterialTheme.typography.headlineMedium); Quiet("הזמנה ${ltr(o.number)}") } }
    item {
      val rows = items.mapIndexed<Row, @Composable () -> Unit> { i, item -> {
        Tick("$i" in done, item.itemName(), (item.colors(store) + listOf(item.s("size"), item.s("customText"))).filter { it.isNotBlank() }.joinToString(" · "), item.picture(store), maxOf(1, item.i("quantity"))) { flip("$i") }
      } }
      val more = listOfNotNull<@Composable () -> Unit>(
        if ("money" in keys) { { Tick("money" in done, if (o.deposit > 0) "שאר התשלום התקבל: ${money(o.left)}" else "התשלום התקבל", if (o.deposit > 0) "מקדמה של ${money(o.deposit)} כבר שולמה" else money(o.n("final_price")), null, 1) { flip("money") } } } else null,
        if ("deposit" in keys) { { Tick("deposit" in done, "שולם מראש", money(o.deposit), null, 1) { flip("deposit") } } } else null,
        if ("receipt" in keys) { { Tick("receipt" in done, "שולם", "${money(o.n("final_price"))} · הקבלה תצורף למייל התודה", null, 1) { flip("receipt") } } } else null)
      Group(rows + more, 18)
    }
    if (o.s("notes").isNotBlank()) item { Panel { Heading("הערות הלקוח"); Text(o.s("notes")) } }
    store.notesOf[o.id]?.takeIf { it.isNotBlank() }?.let { mine -> item { Panel { Heading("ההערה שלי"); Text(mine) } } }
    item { Main(if (store.busy) "רגע..." else if (keys.all { it in done }) "הכול כאן, נמסר ללקוח" else "נבדקו ${done.size} מתוך ${keys.size}", !store.busy && keys.all { it in done }, Icons.Rounded.Check) { store.handed(o) } }
    item { Caption("אחרי האישור ההזמנה מסומנת כנמסרה, והלקוח מקבל מייל תודה.") }
  }
}
