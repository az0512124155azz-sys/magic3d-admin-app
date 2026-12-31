"""Runs the app on an emulator against the pretend shop: sign in, real fingerprint lock, and every screen."""
import subprocess, time, re, sys, os
import xml.etree.ElementTree as ET
OUT = sys.argv[1]; PKG = "il.co.magic3d.admin"; fails = []
def adb(*a, t=60):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=t).stdout
def sh(c): return adb("shell", c)
def ui():
    for _ in range(4):
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml"); x = adb("exec-out", "cat", "/sdcard/u.xml")
        try: return list(ET.fromstring(x[x.index("<?xml"):]).iter("node"))
        except Exception: time.sleep(1)
    return []
def at(n):
    a = list(map(int, re.findall(r"\d+", n.get("bounds")))); return (a[0] + a[2]) // 2, (a[1] + a[3]) // 2
def clean(t): return (t or "").replace("\u2066","").replace("\u2067","").replace("\u2068","").replace("\u2069","")
def texts(): return " | ".join(n.get("text") or n.get("content-desc") for n in ui() if n.get("text") or n.get("content-desc")).replace("\u2066","").replace("\u2067","").replace("\u2068","").replace("\u2069","")
def tap(*want):
    for n in ui():
        if (n.get("text") or n.get("content-desc") or "").strip().lower() in [w.lower() for w in want]:
            x, y = at(n); sh(f"input tap {x} {y}"); return True
    return False
def wait(text, t=25):
    end = time.time() + t
    while time.time() < end:
        s = texts()
        if text in s: return True
        time.sleep(1)
    return False
def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f: f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def check(ok, what): print("OK  " if ok else "FAIL", what, flush=True); (None if ok else fails.append(what))
def finger(n): adb("emu", "finger", "touch", str(n)); time.sleep(.6); adb("emu", "finger", "remove"); time.sleep(.8)

sh("settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0")
sh("settings put global hide_error_dialogs 1"); time.sleep(20); tap("Wait")
sh("svc power stayon true; settings put system screen_off_timeout 1800000")
def start(extra): sh(f"am force-stop {PKG}"); sh(f"am start -W -n {PKG}/.MainActivity {extra}"); time.sleep(4)
BASE = "--es base http://10.0.2.2:8099"
# The owner's phone has three buttons at the bottom; whatever can be tapped must stay above them.
sh("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton; cmd overlay disable com.android.internal.systemui.navbar.gestural; settings put secure navigation_mode 0"); time.sleep(4)
def clear(name):
    "Nothing in the open sheet may reach under the phone's own buttons, with the keyboard open as well."
    time.sleep(1.5); shot(name); info = sh("dumpsys window"); m = re.search(r"mNavigationBar.*|type=navigationBars.*?frame=\[\d+,(\d+)\]", info)
    tops = [int(y) for y in re.findall(r"type=navigationBars[^\n]*?frame=\[\d+,(\d+)\]", info) if int(y) > 0]; limit = min(tops) if tops else 2274
    if "mInputShown=true" in sh("dumpsys input_method"):
        k = [int(y) for y in re.findall(r"type=ime[^\n]*?frame=\[\d+,(\d+)\]", info) if int(y) > 0]; limit = min([limit] + k)
    low = max([int(re.findall(r"\d+", n.get("bounds"))[3]) for n in ui() if n.get("package") == PKG and n.get("clickable") == "true" and (n.get("text") or n.get("content-desc") or n.get("class") == "android.widget.EditText")] + [0])
    words = [(n.get("text"), int(re.findall(r"\d+", n.get("bounds"))[3])) for n in ui() if n.get("package") == PKG and n.get("text")]; low = max([low] + [b for _, b in words]); check(0 < low <= limit, f"{name} is above the phone's buttons ({low} of {limit})")
sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
QUICK = os.path.exists(os.path.join(os.path.dirname(os.path.abspath(__file__)), "QUICK"))
start(f"{BASE} --ez unlocked true"); wait("להכין עכשיו"); time.sleep(3); shot("06-today"); sh("input swipe 500 1700 500 700 400"); time.sleep(2); shot("07-today-scrolled")
PAGES = [("orders", "דנה לקוחה"), ("order:00000001-1111-4111-8111-111111111111", "מה הוזמן"), ("reviews", "נועם"), ("products", "מעמד לטלפון"), ("product:00000050-1111-4111-8111-111111111111", "החלפת תמונה|הוספת תמונה"), ("product:", "הוספת תמונה"),
    ("more", "כספים"), ("customers", "דנה לקוחה"), ("finance", "רווח נקי"), ("colors", "כחול"), ("materials", "PLA"), ("sale", "המבצע פעיל"), ("suggestion", "חיפוש הצעה"), ("calculator", "משקל"), ("settings", "סל ההזמנות"), ("promote", "לשעה"), ("pickup", "ימים סגורים|ראשון"), ("busy", "מצב עמוס פועל"), ("printer", "מדבקת ניסיון"), ("neworder", "שם הלקוח"), ("bin", "עומר מהסל"), ("customer:0501234567", "כל ההזמנות"), ("order:00000005-1111-4111-8111-111111111111", "צריך|מה הוזמן"), ("item:00000005-1111-4111-8111-111111111111:0", "מה הלקוח בחר"), ("item:00000001-1111-4111-8111-111111111111:0", "מודל תלת־ממד")]
for i, (tab, expect) in enumerate([] if QUICK else PAGES):
    start(f"{BASE} --ez unlocked true --es tab {tab}"); check(any(wait(e, 8) for e in expect.split("|")), f"screen {tab.split('-')[0]}"); shot(f"{10+i}-{tab.split(':')[0]}{'-new' if tab == 'product:' else ''}")
OPEN = f"{BASE} --ez unlocked true --es tab"; ID = "-1111-4111-8111-111111111111"
def down(n=1):
    for _ in range(n): sh("input swipe 500 1700 500 600 300"); time.sleep(2.5)
def press(text, tries=6):
    "Scrolls until the button is on the screen, above the bottom edge, and taps its last match."
    for _ in range(tries):
        hit = [n for n in ui() if clean(n.get("text") or n.get("content-desc")) == text and at(n)[1] < 2250]
        if hit: x, y = at(hit[-1]); sh(f"input tap {x} {y}"); time.sleep(1.5); return True
        down()
    return False
def write(label, text):
    "Types into the field with this label: the one that carries it, or the one on the same line or just around it."
    every = ui(); edits = [n for n in every if n.get("class") == "android.widget.EditText"]
    hit = [n for n in edits if label in (n.get("content-desc") or "") + "|" + (n.get("text") or "")]
    if not hit:
        for l in [n for n in every if n.get("text") == label or n.get("content-desc") == label]:
            box = lambda n: list(map(int, re.findall(r"\d+", n.get("bounds")))); y = at(l)[1]
            hit = [n for n in edits if box(n)[1] - 40 <= y <= box(n)[3] + 40]
            if hit: break
    if not hit: print("no field", label, "| fields:", [(n.get("content-desc"), n.get("text"), n.get("bounds")) for n in edits][:8], flush=True); return False
    x, y = at(hit[0]); sh(f"input tap {x} {y}"); time.sleep(2)
    if not any(n.get("focused") == "true" and n.get("class") == "android.widget.EditText" for n in ui()): print("no focus", label, hit[0].get("bounds"), flush=True)
    sh("input keyevent 123"); sh("input keyevent " + "67 " * 24); sh(f"input text {text}"); time.sleep(1)
    if "mInputShown=true" in sh("dumpsys input_method"): sh("input keyevent 4"); time.sleep(1)
    return True
start(f"{OPEN} printer"); shot("29a-printer"); press("הקלדת כתובת המדפסת", 5); write("כתובת המדפסת", "10.0.2.2"); start(f"{OPEN} printer"); check(wait("סרט 6", 12), "the printer says which tape is inside"); shot("29b-printer")
start(f"{OPEN} order:00000001{ID}"); shot("30-order-top"); down(); shot("30-order-lower"); press("סיימתי, לצלם ולהדפיס"); time.sleep(7); shot("31-camera")
sh("input keyevent 27"); time.sleep(5); shot("31b-shot"); took = tap("Done"); time.sleep(3)
for _ in range(4):
    if PKG in sh("dumpsys activity activities | grep -m1 -i ResumedActivity"): break
    sh("input keyevent 4"); time.sleep(2)
print("camera gave a picture:", took); shot("31c-after")
if "להמשיך בלי" in texts(): press("להמשיך בלי", 1)
time.sleep(4); shot("32-ready"); check(wait("הלקוח כאן, סריקת המדבקה", 10) or press("הלקוח כאן, סריקת המדבקה", 8), "one button prints, marks ready and emails the customer"); shot("32b-ready")
check(os.path.exists("/tmp/label-6.bin") and os.path.getsize("/tmp/label-6.bin") > 2000, "the label went to the printer")
start(f"{OPEN} handover:00000004{ID}"); check("הרשימה נפתחת כשסורקים" in texts(), "the checklist stays closed without a scan"); shot("32c-closed")
sh(f"am force-stop {PKG}"); sh(f"am start -W -n {PKG}/.MainActivity -a android.intent.action.VIEW -d magic3d://order/00000004{ID} {BASE} --ez unlocked true"); check(wait("נבדקו 0", 15), "a scanned label opens the checklist"); shot("32d-list")
for want in ("מחזיק מפתחות", "התשלום התקבל"): tap(want); time.sleep(1)
shot("32e-checked"); check(press("הכול כאן, נמסר ללקוח", 4) and wait("ביטול המסירה", 12), "after the checklist the order is handed over"); shot("32f-handed")
start(f"{OPEN} receipt:00000005{ID}"); wait("לתשלום", 8); shot("32g-receipt"); write("מחיר ליחידה ₪", "2.2"); write("כמות", "100"); shot("32h-receipt"); s = texts(); check("₪220" in s and "220.0" not in s, "100 times 2.2 is 220"); press("הנחה למוצר הזה", 2); down(4); shot("32i-receipt"); press("ביט", 3); down(2); shot("32j-receipt"); press("קבלת ניסיון", 3); wait("הפקה", 6); shot("32k-receipt"); press("הפקה", 1); check(wait("קבלת ניסיון", 8), "a test receipt is made"); shot("32l-receipt")
if os.path.exists("/tmp/paid"): os.remove("/tmp/paid")
start(f"{OPEN} reviews"); wait("הוספת ביקורת מגוגל", 10); shot("34a-reviews"); press("הוספת ביקורת מגוגל", 1); wait("שם הכותב", 8); write("שם הכותב", "Amit"); write("מה נכתב", "Great"); tap("4 כוכבים"); shot("34b-google"); clear("s-google"); press("הוספה לאתר", 1); check(wait("Amit", 10), "a Google review is added"); shot("34c-added")
start(f"{OPEN} order:00000005{ID}"); press("חיוב הלקוח", 6); wait("מחיר ההזמנה", 8); shot("33a-charge"); write("מחיר ההזמנה ₪", "120"); write("המייל של הלקוח", "buyer@example.org"); shot("33b-charge"); clear("s-charge")
press("חצי", 1); time.sleep(2); shot("33c0-half"); check(wait("חיוב של ₪60", 8), "half of the price can be charged"); press("הכול", 1); shot("33c-charge"); press("חיוב של ₪120", 1); check(wait("לשלוח ל", 6), "a charge is confirmed first"); shot("33d-ask"); press("שליחה", 1); check(wait("מחכה ל", 12), "the order waits for the payment"); shot("33e-waiting")
press("חיוב הלקוח", 6); wait("מחכים לתשלום", 8); clear("s-charge-waiting"); press("בדיקה אם שולם", 1); time.sleep(2); print("DEBUG unpaid texts:", texts()[-500:], flush=True); check(wait("עדיין לא נמצא", 8), "an unpaid charge stays"); press("ביטול הבקשה", 1); time.sleep(1); shot("33f-cancel"); press("ביטול הבקשה", 1); time.sleep(3); check("מחכה ל" not in texts(), "a charge can be cancelled")
start(f"{OPEN} order:00000005{ID}"); press("חיוב הלקוח", 6); wait("כמה לחייב", 8); write("כמה לחייב ₪", "500"); shot("33g-high"); check("הסכום גבוה" in texts(), "more than the price is refused"); write("כמה לחייב ₪", "40"); press("חיוב של ₪40", 1); wait("לשלוח ל", 6); press("שליחה", 1); wait("מחכה ל", 12)
open("/tmp/paid", "w").write("1"); start(f"{OPEN} order:00000005{ID}"); check(wait("נשאר לתשלום", 12), "a payment is found when the order is opened"); shot("33h-paid"); press("קבלה", 6); check(wait("קבלה על המקדמה", 8), "the receipt of the online payment is kept with the order"); shot("33i-receipt")
start(f"{OPEN} order:00000005{ID}"); press("מקדמה", 6); wait("כמה שולם", 8); write("כמה שולם ₪", "50"); shot("32s-deposit"); press("שמירה", 1); check(wait("₪50", 10), "a deposit is marked"); shot("32t-deposit")
open("/tmp/r.pdf","wb").write(b"%PDF-1.4\n%%EOF\n"); adb("push", "/tmp/r.pdf", "/sdcard/Download/receipt.pdf"); sh("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/receipt.pdf"); start(f"{OPEN} order:00000004{ID}"); press("קבלה", 8); press("צירוף קבלה כ־PDF", 1); time.sleep(4); shot("32u-pick"); tap("Show roots"); time.sleep(2); tap("Downloads"); time.sleep(3); shot("32u-down"); tap("receipt.pdf"); time.sleep(3); shot("32v-all"); press("על כל הסכום, הכול שולם", 1); check(wait("מצורפת", 10), "a PDF receipt is attached"); shot("32w-attached"); press("קבלה", 3); press("צירוף קבלה נוספת", 1); time.sleep(4); tap("receipt.pdf"); check(wait("2 מצורפות", 10), "a second receipt is attached"); press("קבלה", 3); time.sleep(1); shot("32x-two")
start(f"{OPEN} edit:00000005{ID}"); wait("שם הלקוח", 8); shot("32m-edit"); write("שם הלקוח", "Edited"); press("שמירת השינויים", 10); check(wait("השינויים נשמרו", 8) or "Edited" in texts(), "an order can be edited"); shot("32n-edited")
start(f"{OPEN} edit:00000002{ID}"); wait("שם הלקוח", 8); down(); shot("32o-edit-paid"); check("אי אפשר לשנות כמות" in texts() or press("ההזמנה כבר שולמה, ולכן אי אפשר לשנות כמות או מחיר.", 4), "a paid order keeps its price")
start(f"{OPEN} customer:0501234567"); tap("עריכת הלקוח"); check(wait("פרטי הלקוח", 8), "a customer can be edited"); shot("32p-customer")
start(f"{OPEN} products"); time.sleep(2); sh("input swipe 500 1500 500 1100 500"); time.sleep(1); tap("עדכון המלאי: ספינר"); check(wait("כמה נשאר?", 8), "stock is updated from the list"); shot("32q-stock"); write("כמות במלאי", "7"); press("שמירה", 1); check(wait("נשארו 7", 8), "the new stock is shown"); shot("32r-stock")
for w, by in (("12", "line"), ("24", "snmp"), ("9", "silent"), ("62", "snmp"), ("6", "snmp")):
    open("/tmp/tape", "w").write(f"{w} {by}"); start(f"{OPEN} order:00000002{ID}"); press("מדבקה לשקית", 8); time.sleep(2); shot(f"41-tape{w}"); press("הדפסת המדבקה", 1); check(wait("המדבקה נשלחה", 15), f"a label is printed on {w} mm")
import glob
for l in glob.glob("/tmp/label-*.bin"): open(f"{OUT}/{os.path.basename(l)}", "wb").write(open(l, "rb").read())
if QUICK:
    for tag, row in (("message", "הודעה ללקוח"), ("label", "מדבקה לשקית"), ("note", "הערה פרטית")): start(f"{OPEN} order:00000002{ID}"); press(row, 5); clear("s-" + tag)
    start(f"{OPEN} order:00000004{ID}"); press("קבלה", 5); clear("s-receipt"); start(f"{OPEN} order:00000001{ID}"); press("מייל ותמונה", 5); clear("s-mail")
    start(f"{OPEN} order:00000005{ID}"); press("מקדמה", 8); clear("s-deposit"); f = [n for n in ui() if n.get("class") == "android.widget.EditText"]
    if f: x, y = at(f[-1]); sh(f"input tap {x} {y}"); time.sleep(3); clear("s-deposit-keys")
    start(f"{OPEN} products"); time.sleep(2); sh("input swipe 500 1500 500 1100 500"); time.sleep(1); tap("עדכון המלאי: ספינר"); wait("כמה נשאר?", 8); clear("s-stock"); start(f"{OPEN} customer:0501234567"); tap("עריכת הלקוח"); clear("s-customer")
    start(f"{OPEN} finance"); tap("רשומה חדשה"); clear("s-finance"); start(f"{OPEN} colors"); press("כחול", 1); clear("s-color"); start(f"{OPEN} materials"); press("PLA", 1); clear("s-material")
    for t in ("more", "settings", "printer", "pickup", "neworder", "product:00000050-1111-4111-8111-111111111111", "receipt:00000005-1111-4111-8111-111111111111"):
        start(f"{OPEN} {t}"); [down() for _ in range(5)]; clear("p-" + t.split(":")[0]) if t not in ("more",) else shot("p-more")
    for t in ("order:00000001", "order:00000002", "order:00000005"): start(f"{OPEN} {t}{ID}"); time.sleep(2); shot("q-" + t.split(":")[1]); down(); shot("q-" + t.split(":")[1] + "b")
    sh("cmd uimode night yes"); start(f"{OPEN} order:00000002{ID}"); time.sleep(2); shot("q-dark")
    open(f"{OUT}/result.txt", "w").write("QUICK\n" + "\n".join(fails)); print("QUICK DONE"); sys.exit()
start(f"{OPEN} item:00000001{ID}:0"); press("מודל תלת־ממד"); check(wait("אצבע אחת מסובבת", 15), "the 3D model opens"); shot("33-model"); sh("input swipe 300 1000 800 1200 300"); time.sleep(1); shot("34-model-turned")
start(f"{OPEN} item:00000005{ID}:0"); down(); shot("35-custom"); down(); shot("36-prompt"); check(press("העתקת הפרומפט", 12) and wait("הועתק", 6), "the prompt is copied")
start(f"{OPEN} order:00000005{ID}"); down(2); shot("37-quote"); f = [n for n in ui() if n.get("class") == "android.widget.EditText"]; print("quote fields", len(f))
for _ in range(3):
    if len(f) >= 3: break
    down(); f = [n for n in ui() if n.get("class") == "android.widget.EditText"]
if len(f) >= 3:
    for n, v in ((0, "265"), (2, "buyer@example.org")): x, y = at(f[n]); sh(f"input tap {x} {y}"); time.sleep(1); sh(f"input text {v}"); sh("input keyevent 4"); time.sleep(1); f = [n for n in ui() if n.get("class") == "android.widget.EditText"] or f
press("אישור הצעת מחיר"); wait("ביטול", 8); shot("38-quote-ask"); press("שליחה", 1); shot("39-quoted"); ok = wait("מחכים לתשובה", 10); check(ok, "a quote is sent to the customer")
start(f"{OPEN} order:00000003{ID}"); tap("מחיקת ההזמנה"); wait("ביטול", 8); shot("40-delete"); press("מחיקה", 1); shot("40b-deleted"); time.sleep(3); check("רון לקוח" not in texts(), "an order can be deleted")
start(f"{OPEN} order:00000004{ID}"); down(); shot("40c-done"); down(2); shot("40d-label"); check(press("מדבקה לשקית", 8) and press("הדפסת המדבקה", 1) and wait("המדבקה נשלחה", 12), "a bag label can be printed again"); shot("40e-print")
start(f"{OPEN} neworder"); f = [n for n in ui() if n.get("class") == "android.widget.EditText"]
if f:
    x, y = at(f[0]); sh(f"input tap {x} {y}"); time.sleep(1); sh("input text Danny"); sh("input keyevent 4"); time.sleep(1)
    press("עבודה מותאמת אישית"); f = [n for n in ui() if n.get("class") == "android.widget.EditText"]; print("new order fields", len(f))
    for want, v in (("מה להכין", "Lamp"), ("מחיר ליחידה ₪", "90")):
        for n in ui():
            if n.get("text") == want: x, y = at(n); sh(f"input tap {x} {y}"); time.sleep(1); sh(f"input text {v}"); sh("input keyevent 4"); time.sleep(1); break
    shot("40g-new"); down(); shot("40h-new"); press("שמירת ההזמנה"); check(wait("Danny", 10), "an order can be added by hand"); shot("40i-added")
start(f"{OPEN} bin"); check(wait("רון לקוח", 8), "a deleted order waits in the bin"); shot("41-bin")
if press("שחזור ההזמנה", 1): time.sleep(3); check(texts().count("שחזור ההזמנה") == 1, "an order can be restored")
start(f"{OPEN} finance"); tap("רשומה חדשה"); ok = wait("סכום ₪", 10); shot("42-finance-add"); check(ok, "adding to the finances opens a sheet")
start(f"{OPEN} colors"); press("כחול", 1); wait("קוד צבע", 8); shot("43-color"); start(f"{OPEN} materials"); press("PLA", 1); wait("הוראות שימוש", 8); shot("44-material")
start(f"{OPEN} suggestion"); press("חיפוש הצעה", 1); check(wait("מחיר מומלץ", 8), "a product suggestion appears"); shot("45-suggestion")
start(f"{OPEN} calculator"); f = [n for n in ui() if n.get("class") == "android.widget.EditText"]
if f: x, y = at(f[0]); sh(f"input tap {x} {y}"); sh("input text 85"); sh("input keyevent 4"); time.sleep(1); shot("46-calculator")
start(f"{BASE} --ez unlocked true --es tab settings"); tap("הפעלת התראות"); check(wait("פעילות בטלפון הזה", 110), "alerts turn on through Google's push service"); shot("50-alerts")
if os.path.exists("/tmp/subscription.json"):
    sh("input keyevent 3"); time.sleep(1)
    r = subprocess.run(["node", os.path.join(os.path.dirname(os.path.abspath(__file__)), "push.cjs")], capture_output=True, text=True, timeout=60); print("push:", r.stdout[-200:], r.stderr[-300:])
    time.sleep(12); seen = "הזמנה לבדיקה" in sh("dumpsys notification --noredact"); check(seen, "a pushed order shows as a phone alert while the app is in the background")
    sh("cmd statusbar expand-notifications"); time.sleep(3); shot("51-alert"); tap("הזמנה לבדיקה"); time.sleep(4); check("לטיפול" in texts() or "הזמנות" in texts(), "tapping the alert opens the app"); shot("52-from-alert")
sh("cmd statusbar collapse"); sh("cmd uimode night yes"); time.sleep(2)
for i, tab in enumerate(["home", "orders", "products", "promote", "pickup", "neworder", "receipt:00000005-1111-4111-8111-111111111111", "calculator", "busy", "finance", "reviews", "colors", "product:00000050-1111-4111-8111-111111111111", "item:00000005-1111-4111-8111-111111111111:0"]): start(f"{BASE} --ez unlocked true --es tab {tab}"); time.sleep(2); shot(f"{60+i}-dark-{tab.split(':')[0]}")
sh("cmd uimode night no")
sh("input keyevent 3"); sh(f"pm clear {PKG}"); sh(f"pm grant {PKG} android.permission.POST_NOTIFICATIONS")
sh("locksettings set-pin 1111"); time.sleep(2)
def unlock():
    "Gets past the emulator's own lock screen, which has nothing to do with the app."
    for _ in range(4):
        if "isKeyguardShowing=true" not in sh("dumpsys window") and not any(w in texts() for w in ("Device locked", "PIN area")): return
        sh("input keyevent 224; wm dismiss-keyguard"); time.sleep(3); sh("input keyevent 67 67 67 67 67 67 67 67 67 67"); sh("input text 1111"); time.sleep(1); sh("input keyevent 66"); time.sleep(4)
unlock()
sh("am start -a android.settings.FINGERPRINT_ENROLL"); time.sleep(8)
for step in range(45):
    s = texts(); print("enrol", step, s[:160], flush=True)
    if "added" in s.lower(): break
    if "Device locked" in s or "PIN area" in s: unlock(); sh("am start -a android.settings.FINGERPRINT_ENROLL"); time.sleep(5); continue
    if "isn't responding" in s: tap("Wait"); time.sleep(4); continue
    if "PIN" in s and ("enter" in s.lower() or "confirm" in s.lower()): sh("input text 1111"); sh("input keyevent 66"); time.sleep(4); continue
    if not tap("More", "I agree", "Agree", "Next", "Start", "Continue", "OK"): finger(1)
    time.sleep(2)
shot("00-enrol"); tap("Done"); time.sleep(1); sh("input keyevent 3")

start(BASE); shot("01-sign-in"); check("מתחברים כאן פעם אחת" in texts(), "sign-in page explains it is one time")
f = [n for n in ui() if n.get("class") == "android.widget.EditText"]
if len(f) == 2:
    x, y = at(f[0]); sh(f"input tap {x} {y}"); time.sleep(1); sh("input text demo@example.com"); sh("input keyevent 4"); time.sleep(1)
    x, y = at([n for n in ui() if n.get("class") == "android.widget.EditText"][1]); sh(f"input tap {x} {y}"); time.sleep(1); sh("input text secret"); sh("input keyevent 4"); time.sleep(1)
    tap("התחברות"); time.sleep(4)
shot("02-finger"); check("נוגעים כאן ונכנסים" in texts(), "asks for the fingerprint after sign-in, with no window of the phone")
finger(5); shot("02b-wrong"); time.sleep(1); check("להכין עכשיו" not in texts(), "a wrong finger does not open it")
press("העיגול לא על החיישן? מזיזים כאן", 1); shot("02c-move"); sh("input swipe 540 1900 540 2060 600"); time.sleep(1); shot("02d-moved"); press("שמירה", 1); time.sleep(2); shot("02e-place"); finger(1); check(wait("להכין עכשיו"), "the right finger opens it"); shot("03-open")
start(BASE); s = texts(); check("סיסמה" not in s and "להכין עכשיו" not in s, "the next start asks for no password and shows no data"); shot("04-next-start")
finger(1); check(wait("להכין עכשיו"), "the next start opens with the finger alone")
sh("input swipe 500 700 500 1700 300"); time.sleep(3); check("להכין עכשיו" in texts(), "pulling to refresh does not lock"); shot("05-home")
sh("input keyevent 3"); time.sleep(2); sh(f"am start -n {PKG}/.MainActivity"); time.sleep(2); check("להכין עכשיו" in texts(), "a short exit does not lock")

log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); open(f"{OUT}/crashes.txt", "w").write(log); check(f"Process: {PKG}" not in log, "no crash")
open(f"{OUT}/result.txt", "w").write("ALL OK" if not fails else "FAILED:\n" + "\n".join(fails)); print(open(f"{OUT}/result.txt").read())
