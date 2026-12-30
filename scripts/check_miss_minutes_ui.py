"""Resource-level navigation, accessibility and contrast checks; no device claims."""
from pathlib import Path
from xml.etree import ElementTree as ET

R = Path(__file__).resolve().parents[1] / "app/src/main/res"
A = "{http://schemas.android.com/apk/res/android}"


def layout(name):
    return ET.parse(R / "layout" / (name + ".xml")).getroot()


def widget(root, name):
    hits = [x for x in root.iter() if x.get(A + "id") == "@+id/" + name]
    assert len(hits) == 1, (name, len(hits))
    return hits[0]


def contains(root, name):
    return any(x.get(A + "id") == "@+id/" + name for x in root.iter())


def contrast(fg, bg):
    def lum(color):
        nums = [int(color[i:i+2], 16) / 255 for i in (1, 3, 5)]
        return sum(k * (v / 12.92 if v <= .04045 else ((v + .055) / 1.055) ** 2.4)
                   for k, v in zip((.2126, .7152, .0722), nums))
    lo, hi = sorted([lum(fg), lum(bg)])
    return (hi + .05) / (lo + .05)


main = layout("activity_main")
mast = widget(main, "home_masthead")
front = widget(main, "home_standard_front")
tools = widget(main, "home_tools_panel")
assert all(contains(mast, key) for key in ("home_modes", "settings_button"))
assert not contains(widget(main, "layout_standard_ui"), "home_modes")
assert not contains(widget(main, "layout_production_mode"), "home_modes")
assert widget(mast, "settings_button").get(A+"contentDescription")
assert widget(mast, "settings_button").get(A+"layout_width") == "48dp"
assert tools.get(A + "visibility") == "gone"
assert all(contains(front, key) for key in ("skydive_container_standard", "task_prompt_container_standard", "btn_connect_cloud"))
assert all(contains(tools, key) for key in ("toggle_overlay", "offset_slider", "enable_keyboard_button",
                                            "enable_file_access_button", "logs_link", "endpoints_content"))
settings = layout("activity_settings")
for key in ("settings_device_tools", "row_assistant", "row_language"):
    widget(settings, key)
assert not contains(settings, "settings_dock_appearance"), "notification controls replace the floating dock"
overlay = R.parents[0] / "java/com/mobilerun/portal/skydive/SkydiveOverlay.kt"
source = overlay.read_text()
assert source.count("wm.addView(") == 1 and "wm.addView(layer, params)" in source
assert "FLAG_NOT_TOUCHABLE" in source and "FLAG_NOT_FOCUSABLE" in source
assert all(name not in source for name in ("ControlBar(", "DraggableDock", "dockParams", "setDockTouchable", "persistent: String"))
assert "then(!closed)" in source
for key in ("reverse", "permissions", "updates", "automation"):
    widget(settings, "section_" + key)
    assert widget(settings, "panel_" + key).get(A+"visibility") == "gone"
modes = layout("activity_assistant_modes")
for key in ("mode_new", "mode_list", "mode_status"):
    widget(modes, key)
widget(layout("activity_skydive_say"), "say_open_modes")
widget(layout("dialog_assistant_mode"), "mode_edit_game_toggle")
assert widget(layout("view_task_prompt_card"), "task_prompt_history_button").get(A+"contentDescription")
for variant in ("values", "values-night"):
    colors = {c.get("name"): c.text for c in ET.parse(R / variant / "colors.xml").getroot()}
    for fg, bg in (("mobilerun_foreground","mobilerun_background"), ("mobilerun_muted_foreground","mobilerun_card"),
                   ("mm_brand_title","mm_brand_ground"), ("mobilerun_primary","mobilerun_secondary"),
                   ("mobilerun_primary_foreground","mobilerun_primary"),
                   ("mobilerun_muted_foreground","mobilerun_accent")):
        ratio = contrast(colors[fg], colors[bg])
        assert ratio >= 4.5, (variant, fg, bg, ratio)
print("Launcher/modes/settings/tools/task routes and 12 day/night text contrast pairs verified in resources.")
