"""A pretend shop for the automatic check. Holds invented data only."""
import json, os, re, subprocess, sys, datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
U = lambda n: f"{n:08d}-1111-4111-8111-111111111111"
T = lambda h: (datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=h)).isoformat()
def order(n, name, status, price, hours, done=False, phone="0501234567", item=50):
    return dict(id=U(n), customer_name=name, customer_phone=phone, customer_email="buyer@example.com", order_type="catalog", items=[dict(productId=U(item), productName={50: "מחזיק מפתחות", 52: "ספינר"}[item], quantity=2, colors=["#3182ce"])],
        notes="לתאם איסוף בערב" if n == 1 else None, participants=None, total_price=price, discount_percent=0, final_price=price, created_at=T(hours), confirmation_status="confirmed" if done else "pending",
        confirmed_at=T(1) if done else None, admin_confirmation_note=None, green_invoice_status=status, green_invoice_document_id=U(90) if status == "paid" else None, order_number=str(1000 + n))
CUSTOM = dict(order(5, "אורי מותאם", None, 0, 1), order_type="custom", customer_email=None, notes="זה מתנה ליום הולדת 40 של אבא, הוא אוהב דיג", file_url="http://10.0.2.2:8099/img/gyro.jpg",
    items=[dict(kind="custom", productName="דמות מודפסת לפי תמונה", quantity=1, colors=[dict(name="כחול"), dict(name="אדום")], size="גובה 18 ס״מ", variant="כולל בסיס", customText="יום הולדת 40 שמח", imageUrl="http://10.0.2.2:8099/img/spinner.jpg")])
def stl():
    """A small vase, so that the 3D view has something round to light."""
    import math, struct
    r = lambda z: 20 + 8 * math.sin(z / 9); t = []; N = 72
    P = lambda i, z: ((r(z) + 1.6 * math.cos(6 * 2 * math.pi * i / N + z / 12)) * math.cos(2 * math.pi * i / N), (r(z) + 1.6 * math.cos(6 * 2 * math.pi * i / N + z / 12)) * math.sin(2 * math.pi * i / N), z)
    for z in range(0, 60, 2):
        for i in range(N): a, b, c, d = P(i, z), P(i + 1, z), P(i + 1, z + 2), P(i, z + 2); t += [(a, b, c), (a, c, d)]
    for i in range(N): t.append(((0, 0, 0), P(i + 1, 0), P(i, 0)))
    return b"\0" * 80 + struct.pack("<I", len(t)) + b"".join(struct.pack("<12fH", 0, 0, 0, *a, *b, *c, 0) for a, b, c in t)
DB = dict(
    user_roles=[dict(role="admin")],
    orders=[order(1, "דנה לקוחה", "paid", 120, 2), order(2, "יוסי לקוח", "paid", 45, 9, phone="", item=52), order(3, "רון לקוח", "payment_pending", 60, 12), order(4, "מיכל לקוחה", None, 80, 30, True), CUSTOM, dict(order(6, "עומר מהסל", "paid", 55, 70, True, phone="0507654321"), deleted_at=T(30))],
    products=[dict(id=U(50), name="מחזיק מפתחות", description="תיאור לדוגמה", price=60, image_url="http://10.0.2.2:8099/img/wine.jpg", category="general", in_stock=True, stock_quantity=12, discount_percent=0, colors=["#3182ce"], print_link="https://example.com", cost_price=4.5, color_slots=1, hidden=False, has_stl=True, allow_custom_text=True, allow_custom_image=False),
              dict(id=U(51), name="מעמד לטלפון", description="", price=35, image_url="http://10.0.2.2:8099/img/phone.jpg", category="general", in_stock=False, stock_quantity=0, discount_percent=0, colors=[], print_link=None, cost_price=3, color_slots=1, hidden=True, allow_custom_text=False, allow_custom_image=False),
              *[dict(id=U(n), name=nm, description="", price=pr, image_url=f"http://10.0.2.2:8099/img/{im}.jpg", category="general", in_stock=True, stock_quantity=q, discount_percent=0, colors=[], print_link=None, cost_price=1, color_slots=1, hidden=False, allow_custom_text=False, allow_custom_image=False) for n, nm, pr, im, q in [(52, "ספינר", 5, "spinner", 99), (53, "ג'יירו ספין", 10, "gyro", 53)]]],
    customer_reviews=[dict(id=U(60), customer_name="נועם", rating=5, comment="הגיע מהר ויצא מושלם, תודה!", image_url=None, created_at=T(5)), dict(id=U(61), customer_name="שירה", rating=4, comment="מאוד יפה", image_url=None, created_at=T(50))],
    admin_notifications=[dict(id=U(70), kind="order", ref_id=U(1), title="הזמנה חדשה ששולמה", body="דנה לקוחה · ₪120", created_at=T(2), read_at=None), dict(id=U(71), kind="review", ref_id=U(60), title="תגובה חדשה · 5 מתוך 5", body="נועם: הגיע מהר ויצא מושלם, תודה!", created_at=T(5), read_at=None), dict(id=U(72), kind="order", ref_id=U(2), title="הזמנה חדשה ששולמה", body="יוסי לקוח · ₪45", created_at=T(9), read_at=T(8))],
    available_colors=[dict(id=U(80), name="כחול", name_en="Blue", hex="#3182ce", sort_order=1, quantity=2, material_type="PLA"), dict(id=U(81), name="אדום", name_en="Red", hex="#e53e3e", sort_order=2, quantity=1, material_type="PLA")],
    materials=[dict(id=U(85), code="PLA", name="פי אל איי", description="חומר קשיח", care_rules=["לא לחמם"], active=True)],
    business_transactions=[dict(id=U(95), description="גלילי חומר", amount=110, type="expense", month=datetime.date.today().month, year=datetime.date.today().year, created_at=T(20))],
    sale_settings=[dict(id=U(97), is_active=False, sale_text_he="מבצע", sale_text_en="Sale", discount_percent=10, start_date=None, end_date=None, extra_days=7)], admin_settings=[dict(id=U(98), key="pickup_hours", value='{"on":true,"days":{"0":["17:00","20:00"],"2":["16:00","19:30"]},"closed":[]}')],
    product_private=[dict(product_id=U(50), print_hours=2.5), dict(product_id=U(51), print_hours=4)], order_private=[dict(order_id=U(1), note="לקוחה חוזרת, אוהבת כחול")])
DB["orders"][3].update(pickup_at=T(-30), ready_email_at=T(1), promised_days=14)
N = 0
KEYS = json.load(open(sys.argv[1])) if len(sys.argv) > 1 else dict(publicKey="x")
class H(BaseHTTPRequestHandler):
    def out(self, o, code=200):
        b = json.dumps(o, ensure_ascii=False).encode() if o is not None else b""
        self.send_response(code); self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def handle_all(self):
        global N
        n = int(self.headers.get("Content-Length") or 0); raw = self.rfile.read(n) if n else b""; body = json.loads(raw) if raw[:1] in (b"{", b"[") else {}
        u = urlparse(self.path); q = parse_qs(u.query); print(self.command, self.path, flush=True)
        if u.path.startswith("/img/"):
            b = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "img", os.path.basename(u.path)), "rb").read()
            self.send_response(200); self.send_header("Content-Type", "image/jpeg"); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b); return
        if u.path == "/model.stl":
            b = stl(); self.send_response(200); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b); return
        if u.path == "/auth/v1/token":
            if body.get("refresh_token") and body["refresh_token"] != f"refresh{N}": return self.out(dict(message="Invalid Refresh Token"), 400)
            N += 1; return self.out(dict(access_token=f"a{N}", refresh_token=f"refresh{N}", user=dict(id=U(99))))
        if self.headers.get("Authorization") != f"Bearer a{N}": return self.out(dict(message="JWT expired"), 401)
        if u.path.startswith("/storage/v1/object/sign/"): return self.out(dict(signedURL="/../../img/wine.jpg"))
        if u.path.startswith("/storage/"): return self.out(dict(Key="x"))
        m = re.match(r"/rest/v1/rpc/admin_confirm_order", u.path)
        if m:
            for o in DB["orders"]:
                if o["id"] == body["_order_id"]: o.update(confirmation_status="confirmed", confirmed_at=T(0), admin_confirmation_note=body["_note"])
            return self.out(None, 204)
        if body.get("action") == "test": subprocess.Popen(["node", os.path.join(os.path.dirname(os.path.abspath(__file__)), "push.cjs")])
        if u.path.endswith("rpc/admin_bin_order"):
            for o in DB["orders"]:
                if o["id"] == body["_order_id"]: o["deleted_at"] = None if body.get("_restore") else T(0)
            return self.out(None, 204)
        if u.path.endswith("get-stl-url"): return self.out(dict(signedUrl="http://10.0.2.2:8099/model.stl"))
        if u.path.endswith("customer-orders"):
            if body["action"] == "status": return self.out(dict(mail=True))
            if body["action"] == "ready":
                for o in DB["orders"]:
                    if o["id"] == body["order_id"]: o["ready_email_at"] = T(0)
            print("MAIL", body["action"], flush=True)
            if body["action"] in ("charge", "uncharge"):
                for o in DB["orders"]:
                    if o["id"] == body["order_id"]: o.update(dict(charge_amount=body["amount"], charge_at=T(0), customer_email=body["email"], **({} if o.get("quote_status") == "accepted" else dict(quote_status="accepted", final_price=body["price"], total_price=body["price"]))) if body["action"] == "charge" else dict(charge_amount=None, charge_at=None))
                if body["action"] == "uncharge": return self.out(dict(ok=True))
            if body["action"] == "quote":
                for o in DB["orders"]:
                    if o["id"] == body["order_id"]: o.update(quote_status="sent", quote_price=body["price"], quote_note=body["note"], quote_sent_at=T(0), customer_email=body["email"])
            return self.out(dict(sent=True))
        if u.path.endswith("custom-receipt"): print("RECEIPT", raw.decode()[:900], flush=True); return self.out(dict(live=False) if body["action"] == "mode" else dict(test=True, number=7, url=None))
        if u.path.endswith("daily-model-suggestion"): return self.out(dict(suggestion=dict(name="Spiral Desk Organizer", kind_he="מארגן לשולחן", author="Dana Maker", image_url="http://10.0.2.2:8099/img/phone.jpg", recommended_price=39, estimated_cost=12.6, estimated_profit=26.4, estimated_print_hours=3.5, estimated_grams=90, license_name="CC BY", source_url="https://example.com", reason="המעצב מתיר להדפיס ולמכור, בתנאי שמציינים את שמו.")))
        if u.path.endswith("morning-checkout") and body.get("action") == "admin_sync":
            for o in DB["orders"]:
                if o["id"] == body["order_id"] and os.path.exists("/tmp/paid"): o.update(charge_amount=None, charge_at=None, deposit_amount=40, receipt_files=[dict(n=1, at=T(0), what="deposit")]); return self.out(dict(status="paid"))
            return self.out(dict(error="payment attempt not found"), 404)
        if u.path.startswith("/functions/"): return self.out(dict(publicKey=KEYS["publicKey"], ok=True))
        rows = DB.get(u.path.split("/")[-1], [])
        if self.command == "PATCH":
            hit = [r for r in rows if q.get("key", [""])[0] == "eq." + str(r.get("key")) or q.get("id", [""])[0] in ("eq." + r["id"],) or r["id"] in q.get("id", [""])[0]]
            for r in hit: r.update(body)
            return self.out([dict(id=r["id"]) for r in hit])
        if self.command == "GET": return self.out(rows if q.get("offset", ["0"])[0] == "0" else [])
        if u.path.endswith("/orders"): DB["orders"].insert(0, {**order(30, "", None, 0, 0), **body}); return self.out(None, 201)
        if u.path.endswith("google_reviews"): DB.setdefault("google_reviews", []).insert(0, dict(body, id=U(66))); return self.out(None, 201)
        if u.path.endswith("_private"):
            k = "order_id" if "order_id" in body else "product_id"; rows[:] = [r for r in rows if r[k] != body[k]] + [body]; return self.out(None, 201)
        if u.path.endswith("admin_push_subscriptions"): json.dump(body, open("/tmp/subscription.json", "w"))
        self.out(None, 201)
    do_GET = do_POST = do_PATCH = do_DELETE = handle_all
    def log_message(self, *a): pass
def tape():
    "What is loaded in the pretend printer, and whether it answers over SNMP. The check changes this file as it goes."
    try: w, by = open("/tmp/tape").read().split()
    except OSError: w, by = "6", "snmp"
    r = bytearray(32); r[0:3] = b"\x80\x20B"; r[10] = int(w); r[3], r[11] = (0x34, 0x0A) if w == "62" else (0x30, 1)
    return w, by, bytes(r)
def printer():
    "A pretend label printer: says what is inside, and keeps what it was sent."
    import socket
    s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("0.0.0.0", 9100)); s.listen()
    while True:
        c, _ = s.accept(); got = b""; told = False; w, by, r = tape()
        while True:
            try: b = c.recv(65536)
            except OSError: break
            if not b: break
            got += b
            if b"\x1biS" in got and not told and by == "line": told = True; c.sendall(r)
        c.close(); open(f"/tmp/label-{w}.bin", "wb").write(got); print("LABEL", w, by, len(got), flush=True)
def snmp():
    import socket
    oid = bytes.fromhex("060e2b06010401930303030901060100"); s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind(("0.0.0.0", 161))
    while True:
        q, who = s.recvfrom(600); w, by, r = tape(); print("SNMP", q.hex(), flush=True)
        if by != "snmp" or oid not in q or b"public" not in q: continue
        v = oid + b"\x04\x20" + r; v = bytes([0x30, len(v)]) + v; v = bytes([0x30, len(v)]) + v; p = bytes([2, 1, 1, 2, 1, 0, 2, 1, 0]) + v
        m = b"\x02\x01\x00\x04\x06public" + bytes([0xA2, len(p)]) + p; s.sendto(bytes([0x30, len(m)]) + m, who)
import threading; [threading.Thread(target=t, daemon=True).start() for t in (printer, snmp)]
ThreadingHTTPServer(("0.0.0.0", 8099), H).serve_forever()
