// Sends one encrypted alert the same way the shop does.
const webpush = require("/tmp/push/node_modules/web-push"), fs = require("fs");
const read = (f) => JSON.parse(fs.readFileSync(f)), k = read("/tmp/vapid.json"), s = read("/tmp/subscription.json");
webpush.sendNotification({ endpoint: s.endpoint, keys: { p256dh: s.p256dh, auth: s.auth } },
  JSON.stringify({ id: "check", title: "הזמנה לבדיקה", body: "דנה לקוחה · ₪120", url: "/admin?tab=confirmations" }),
  { TTL: 600, urgency: "high", vapidDetails: { subject: "mailto:support@zoom-out.co.il", ...k } }).then((r) => console.log(r.statusCode), (e) => console.log("failed", e.statusCode, e.body));
