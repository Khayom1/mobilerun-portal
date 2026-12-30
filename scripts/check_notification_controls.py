#!/usr/bin/env python3
"""Static source/resource gates for notification-only Skydive controls."""
import pathlib
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
app = ROOT / "app/src/main"
p = app / "java/com/mobilerun/portal/skydive"
android = "{http://schemas.android.com/apk/res/android}"
layout = ET.parse(app / "res/layout/skydive_notification_controls.xml")
ids = {}
for element in layout.iter("ImageView"):
    ids[element.attrib[android+"id"]] = element
assert set(ids) == {"@+id/notification_control_mic", "@+id/notification_control_keyboard",
                   "@+id/notification_control_record", "@+id/notification_control_stop"}
assert all(e.attrib[android+"layout_height"] == "48dp" for e in ids.values())
notification = (p / "SkydiveNotification.kt").read_text()
assert "Notification.DecoratedCustomViewStyle()" in notification
assert ".setCustomContentView(views(false))" in notification
assert ".setCustomBigContentView(views(true))" in notification
assert ".setDeleteIntent(pending(context, token, NotificationControl.END))" in notification
assert "PendingIntent.FLAG_IMMUTABLE" in notification
assert "PendingIntent.getActivity" in notification and "PendingIntent.getService" in notification
service = (p / "SkydiveService.kt").read_text()
for removed in ("overlay?.setRecording", "overlay?.setMic", "overlay?.setStatus", "onToggleRecording ="):
    assert removed not in service, removed
assert "NotificationControlState.accepts" in service
assert "NotificationControl.RECORD_START -> worker.post { changeRecording(start = true) }" in service
assert "NotificationControl.RECORD_STOP -> worker.post { changeRecording(start = false) }" in service
assert "worker.postDelayed(notificationWatch, 5_000L)" in service
activities = (p / "SkydiveActivities.kt").read_text()
assert "Manifest.permission.POST_NOTIFICATIONS" in activities
assert "SkydiveNotification.available(this)" in activities
manifest = ET.parse(app / "AndroidManifest.xml")
for name in (".skydive.SkydiveService", ".skydive.SkydiveSayActivity"):
    matching = [e for e in manifest.iter() if e.attrib.get(android+"name") == name]
    assert len(matching) == 1 and matching[0].attrib[android+"exported"] == "false"
print("Four 48dp notification controls; distinct actions, session nonce, permission gate and non-exported targets verified.")
