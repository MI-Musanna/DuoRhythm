import os
import re
import sys
import glob
import xml.etree.ElementTree as ET

# Permanent allowlists (strictly scoped to intentional static Dark-OLED / brand / preset files)
LAYOUT_EXEMPT = {
    "widget_academic_hub.xml",
    "widget_exam_glance.xml",
    "widget_schedule_dashboard.xml",
    "widget_timetable_glance.xml",
    "item_bank_card.xml",
}
LAYOUT_DANGER_TEXT_ALLOWLIST = {
    "bottom_sheet_export_history.xml",  # btnDeleteBatch white text on @color/accent_rose_danger
    "fragment_calendar.xml",            # btnLogAllAbsent white text on #DC2626
}
DRAWABLE_EXEMPT = {
    "ic_stat_duorhythm.xml",
    "ic_app_logo.xml",
    "bg_card_dark_elevated.xml",
    "bg_bank_card_navy.xml",
    "bg_bank_card_emerald.xml",
    "bg_bank_card_chip_dark.xml",
    "bg_nav_tab_ripple.xml",
}
KT_EXEMPT_FILES = {
    "CrashActivity.kt",
    "ScheduleExportHelper.kt",
    "ConfettiOverlayView.kt",
    "ColorPickerHelper.kt",
    "DeterministicAvatarHelper.kt",
    "AppIconRegistry.kt",
    "NotificationHelper.kt",
    "CategoryDropdownAdapter.kt",
}
NEUTRAL_HEX_SET = {
    "0A0B0E", "0A1322", "0F172A", "14171F", "1C2230", "1E222D", "1E293B",
    "2B303E", "181C26", "334155", "475569", "64748B", "94A3B8", "CBD5E1",
    "E2E8F0", "F1F5F9", "F8FAFC", "FFFFFF", "000000",
    "13263A", "162E29", "192A45", "4C0519", "064E3B", "172033", "1F2F4D",
    "0B111E", "0D1424", "14243B", "14292B", "161F34", "18233C", "1A2844",
    "1C2742", "13233A", "17223B", "0F2847", "2A1F0A", "0F2922", "131B2E",
    "11182B", "1E2A47", "232F48", "23324D", "1A1E29",
}
XML_COLOR_ATTR_RE = re.compile(
    r'(android:textColor|android:textColorHint|app:titleTextColor|android:background|'
    r'app:cardBackgroundColor|app:boxBackgroundColor|app:chipBackgroundColor|'
    r'app:trackColor|app:strokeColor|app:boxStrokeColor|app:tint|app:navigationIconTint)='
    r'"(#[0-9A-Fa-f]{6,8}|@(?:android:)?color/(?:white|black))"'
)
KT_COLOR_RE = re.compile(
    r'Color\.parseColor\("#?([0-9A-Fa-f]{6,8})"\)'
    r'|\bColor\.(WHITE|BLACK|LTGRAY|DKGRAY)\b'
    r'|\b0x[0-9A-Fa-f]{2}(0A0B0E|0A1322|0F172A|14171F|1C2230|1E222D|1E293B|2B303E|181C26|334155|475569|F8FAFC|FFFFFF|000000)\b',
    re.IGNORECASE,
)


def scan_colors_parity(day_path, night_path):
    errs = []
    if not (os.path.exists(day_path) and os.path.exists(night_path)):
        return [f"[THEME-PARITY] Missing colors.xml pair: {day_path} / {night_path}"]
    day_keys = {el.attrib["name"] for el in ET.parse(day_path).getroot().findall("color")}
    night_keys = {el.attrib["name"] for el in ET.parse(night_path).getroot().findall("color")}
    missing_night = sorted(day_keys - night_keys)
    missing_day = sorted(night_keys - day_keys)
    if missing_night:
        errs.append(f"[THEME-PARITY] Keys missing in values-night/colors.xml: {missing_night}")
    if missing_day:
        errs.append(f"[THEME-PARITY] Keys missing in values/colors.xml: {missing_day}")
    return errs


def is_dark_fill_hex(hx):
    h = hx.lstrip("#")
    if len(h) == 8:
        if int(h[0:2], 16) < 0x80:
            return False
        rgb = h[2:]
    elif len(h) == 6:
        rgb = h
    else:
        return False
    r, g, b = int(rgb[0:2], 16), int(rgb[2:4], 16), int(rgb[4:6], 16)
    def ch(c):
        s = c / 255.0
        return s / 12.92 if s <= 0.03928 else ((s + 0.055) / 1.055) ** 2.4
    return (0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)) < 0.09


def scan_xml_colors(path, content, is_layout=True):
    errs = []
    base = os.path.basename(path)
    if is_layout and base in LAYOUT_EXEMPT:
        return errs
    if not is_layout:
        if base in DRAWABLE_EXEMPT or base.startswith(("ic_launcher", "bg_widget_", "bg_emv_chip", "bg_rainbow_hue")):
            return errs
        if base.startswith("ic_"):
            return errs

    # Prevent dark-only card drawables paired with semantic text_primary_white (CURRENT BALANCE regression)
    if is_layout and re.search(r'@drawable/bg_bank_card_(?:navy|emerald|purple)\b', content):
        if '@color/text_primary_white' in content or '@color/text_primary"' in content:
            errs.append(f"[DARK-CARD-TEXT] {path}: Layout uses dark bg_bank_card_* drawable with semantic text_primary* (flips dark in Light Mode!). Use explicit #FFFFFF / #CBD5E1.")

    # Prevent @color/text_primary_white icon tint or text inside solid accent/primary tinted containers
    if is_layout:
        try:
            et_root = ET.fromstring(content)
            accent_tints = {"@color/primary", "@color/accent_cyan_primary", "@color/accent_emerald_work"}
            ns_android = "{http://schemas.android.com/apk/res/android}"
            ns_app = "{http://schemas.android.com/apk/res-auto}"
            def walk_accent(node, in_accent_bg):
                bg_tint = node.attrib.get(f"{ns_android}backgroundTint") or node.attrib.get(f"{ns_app}backgroundTint")
                now_accent = in_accent_bg or (bg_tint in accent_tints)
                if now_accent:
                    fg_tint = node.attrib.get(f"{ns_app}tint")
                    fg_text = node.attrib.get(f"{ns_android}textColor")
                    if fg_tint == "@color/text_primary_white" or fg_text == "@color/text_primary_white":
                        tag = node.tag.split(".")[-1]
                        node_id = node.attrib.get(f"{ns_android}id", "")
                        errs.append(f"[ACCENT-FG-MISMATCH] {path}: <{tag} {node_id}> uses text_primary_white inside a solid accent/primary backgroundTint container (flips dark in Light Mode!). Use @color/on_primary.")
                for ch in node:
                    walk_accent(ch, now_accent)
            walk_accent(et_root, False)
        except ET.ParseError:
            pass

    lines = content.splitlines()
    in_ignored_tag = False
    for idx, line in enumerate(lines, start=1):
        if "theme-ignore:" in line:
            in_ignored_tag = True
            continue
        if in_ignored_tag:
            if "/>" in line or "</" in line:
                in_ignored_tag = False
            continue
        if is_layout:
            if "bg_widget_pill_badge" in line:
                errs.append(f"[WIDGET-DRAWABLE-LEAK] {path}:{idx}: Non-widget layout uses Dark-OLED @drawable/bg_widget_pill_badge. Use @drawable/bg_pill_blue_subtle instead.")
            for m in XML_COLOR_ATTR_RE.finditer(line):
                attr, val = m.group(1), m.group(2)
                if attr == "android:textColorHint" and base == "dialog_custom_color_picker.xml" and val == "#000000":
                    continue
                if attr == "android:textColor" and base in LAYOUT_DANGER_TEXT_ALLOWLIST and val.lower() in ("@color/white", "#ffffff"):
                    continue
                if val.startswith("#"):
                    rgb = val.lstrip("#")[-6:].upper()
                    is_bg_attr = attr in ("android:background", "android:backgroundTint", "app:backgroundTint", "app:cardBackgroundColor", "app:boxBackgroundColor", "app:chipBackgroundColor", "app:trackColor")
                    if rgb not in NEUTRAL_HEX_SET and not (is_bg_attr and is_dark_fill_hex(val)):
                        continue
                errs.append(f"[THEME-XML] {path}:{idx}: Hardcoded {attr}=\"{val}\". Use a semantic @color/ token (or add <!-- theme-ignore: reason -->).")
        else:
            if any(k in line for k in ("<solid", "startColor=", "centerColor=", "endColor=")):
                for m in re.finditer(r'android:(?:color|startColor|centerColor|endColor)="(#[0-9A-Fa-f]{6,8})"', line):
                    hx = m.group(1)
                    if len(hx) == 9 and hx[1:3].upper() == "00":
                        continue
                    rgb = hx.lstrip("#")[-6:].upper()
                    if rgb in NEUTRAL_HEX_SET or is_dark_fill_hex(hx):
                        if base == "bg_ambient_canvas.xml" and rgb in ("F8FAFC", "F1F5F9"):
                            continue
                        errs.append(f"[THEME-DRAWABLE] {path}:{idx}: Hardcoded dark/neutral color \"{hx}\" in Day drawable. Use a semantic @color/ token or add a drawable-night/ pair.")
    return errs


def scan_kotlin_colors(path, content):
    errs = []
    base = os.path.basename(path)
    if "/widget/" in path.replace("\\", "/") or base in KT_EXEMPT_FILES:
        return errs
    if base.endswith(("Receiver.kt", "Scheduler.kt")):
        return errs

    for idx, line in enumerate(content.splitlines(), start=1):
        stripped = line.strip()
        if stripped.startswith("//") or "theme-ignore:" in line:
            continue
        if base == "UpdateManager.kt" and "setTextColor" in line and ("#FCD34D" in line.upper() or "#38BDF8" in line.upper()):
            errs.append(f"[THEME-KT] {path}:{idx}: Hardcoded update pill text color in UpdateManager.kt. Use R.color.accent_amber_exam / R.color.accent_cyan_primary.")
        for m in KT_COLOR_RE.finditer(line):
            raw_hex, named, lit = m.group(1), m.group(2), m.group(3)
            if raw_hex:
                # Allow fully transparent #00000000
                if len(raw_hex) == 8 and raw_hex[:2].upper() == "00":
                    continue
                rgb = raw_hex[-6:].upper()
                if rgb not in NEUTRAL_HEX_SET:
                    continue
                errs.append(f"[THEME-KT] {path}:{idx}: Hardcoded Color.parseColor(\"#{raw_hex}\"). Use ContextCompat.getColor(context, R.color.<semantic>) or add // theme-ignore: reason.")
            elif named:
                errs.append(f"[THEME-KT] {path}:{idx}: Hardcoded Color.{named}. Use ContextCompat.getColor(context, R.color.<semantic>) or add // theme-ignore: reason.")
            elif lit:
                errs.append(f"[THEME-KT] {path}:{idx}: Hardcoded neutral hex literal 0xFF{lit}. Use ContextCompat.getColor(context, R.color.<semantic>) or add // theme-ignore: reason.")
    return errs


def run_audit():
    errors = []
    warnings = []

    # 0. Exact Day/Night color key parity
    errors.extend(scan_colors_parity("app/src/main/res/values/colors.xml", "app/src/main/res/values-night/colors.xml"))

    # 1. Audit all XML layouts for contrast, missing input textColor, and hardcoded neutral/static colors
    for xml_path in sorted(glob.glob("app/src/main/res/layout/*.xml")):
        with open(xml_path, "r", encoding="utf-8") as f:
            content = f.read()

        if os.path.basename(xml_path).startswith("dialog_"):
            for match in re.finditer(r'<(?:com\.google\.android\.material\.textfield\.TextInputEditText|EditText|AutoCompleteTextView)\b([^>]*)/?>', content, re.DOTALL):
                attrs = match.group(1)
                if "android:textColor=" not in attrs:
                    errors.append(f"[UI-CONTRAST] {xml_path}: Input field missing explicit android:textColor (causes unreadable text in themed dialogs).")

        for bad_hex in ["#475569", "#334155", "#1E293B"]:
            if f'android:textColor="{bad_hex}"' in content:
                errors.append(f"[WCAG-CONTRAST] {xml_path}: Hardcoded low-contrast textColor '{bad_hex}'. Use semantic Day/Night tokens (@color/text_primary_white, @color/text_secondary_slate, or @color/text_on_canvas_muted).")

        errors.extend(scan_xml_colors(xml_path, content, is_layout=True))

    # 1b. Audit Day drawables (non-icon, non-widget) for hardcoded dark/light neutral fills
    for drw_path in sorted(glob.glob("app/src/main/res/drawable/*.xml")):
        with open(drw_path, "r", encoding="utf-8") as f:
            content = f.read()
        errors.extend(scan_xml_colors(drw_path, content, is_layout=False))

    # 2. Audit Kotlin UI & Scheduler files for known crash, layout, & theme regressions
    for kt_path in sorted(glob.glob("app/src/main/java/com/duorhythm/app/**/*.kt", recursive=True)):
        with open(kt_path, "r", encoding="utf-8") as f:
            code = f.read()

        if "layoutAnimation = null" in code:
            errors.append(f"[CRASH-RISK] {kt_path}: Setting RecyclerView.layoutAnimation = null at runtime causes NullPointerException during draw().")

        if "AssessmentAlarmScheduler.kt" in kt_path and "pref_exam_reminders_enabled" not in code:
            errors.append(f"[ALARM-LEAK] {kt_path}: Missing opt-in preference guard (causes unsolicited 8:00 AM exam alarms).")

        if "WormDotsIndicatorView.kt" in kt_path and "observedAdapter" not in code:
            errors.append(f"[CRASH-RISK] {kt_path}: Missing tracked observedAdapter reference (causes IllegalStateException on mode switch).")

        if "/ui/" in kt_path.replace("\\", "/"):
            for line_no, line in enumerate(code.splitlines(), start=1):
                if "density" in line or "dp" in line.lower():
                    continue
                pad_match = re.search(r'\.setPadding\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*\)', line)
                if pad_match and any(int(v) >= 16 for v in pad_match.groups()):
                    errors.append(f"[RAW-PX] {kt_path}:{line_no}: Hardcoded raw pixel padding detected ({pad_match.group(0)}). Convert to density-scaled dp.")
                lp_match = re.search(r'LayoutParams\(\s*(\d+)\s*,\s*(\d+)', line)
                if lp_match and any(int(v) >= 16 for v in lp_match.groups()):
                    errors.append(f"[RAW-PX] {kt_path}:{line_no}: Hardcoded raw pixel LayoutParams detected ({lp_match.group(0)}). Convert to density-scaled dp.")

        if "SettingsActivity.kt" in kt_path and "!buttonView.isPressed" in code:
            errors.append(f"[UX-SWITCH-BUG] {kt_path}: '!buttonView.isPressed' blocks full-row switch taps from persisting.")

        errors.extend(scan_kotlin_colors(kt_path, code))

    return errors, warnings


if __name__ == "__main__":
    errors, warnings = run_audit()
    print("=== DUORHYTHM STATIC GATEKEEPER AUDIT REPORT ===")
    for w in warnings:
        print("WARN:", w)
    if errors:
        for e in errors:
            print("FAIL:", e)
        print(f"\nGatekeeper FAILED with {len(errors)} critical issue(s). Fix these before building APK.")
        sys.exit(1)
    print("PASS: Zero structural, contrast, theme-parity, hardcoded-color, alarm-leak, or crash regressions detected across all XML & Kotlin files.")
    sys.exit(0)
