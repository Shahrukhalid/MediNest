#!/usr/bin/env python3
"""Drives the debug app on the CI emulator with adb + uiautomator and saves screenshots (preview only)."""
import os, re, subprocess, time, xml.etree.ElementTree as ET

OUT = "screens"; os.makedirs(OUT, exist_ok=True)
PKG = "com.medinest.professional"

def adb(*a, capture=False):
    return subprocess.run(["adb", *a], capture_output=capture, timeout=60).stdout

def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", capture=True)
    raw = adb("exec-out", "cat", "/sdcard/ui.xml", capture=True)
    try: root = ET.fromstring(raw)
    except Exception: return []
    out = []
    for n in root.iter("node"):
        m = re.findall(r"\d+", n.get("bounds", ""))
        if len(m) == 4:
            x1, y1, x2, y2 = map(int, m)
            out.append((n.get("text", ""), n.get("content-desc", ""), n.get("class", ""), (x1 + x2) // 2, (y1 + y2) // 2))
    return out

def find(label, exact=True):
    for t, d, c, x, y in nodes():
        for v in (t, d):
            if v and ((v == label) if exact else (label.lower() in v.lower())):
                return x, y
    return None

def swipe_up(): adb("shell", "input", "swipe", "540", "1700", "540", "700", "300"); time.sleep(1)

def tap(label, exact=True, scroll=4):
    for _ in range(scroll + 1):
        p = find(label, exact)
        if p:
            adb("shell", "input", "tap", str(p[0]), str(p[1])); time.sleep(1.5); return True
        swipe_up()
    print("not found:", label); return False

def hide_keyboard():
    shown = adb("shell", "dumpsys", "input_method", capture=True) or b""
    if b"mInputShown=true" in shown:
        adb("shell", "input", "keyevent", "4")  # BACK closes only the keyboard
    time.sleep(0.8)

def type_into(label, value):
    if tap(label):
        adb("shell", "input", "text", value.replace(" ", "%s")); time.sleep(0.5)
        hide_keyboard()

n = 0
def shot(name):
    global n; n += 1
    time.sleep(2)
    with open(f"{OUT}/{n:02d}_{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", capture=True))
    print("saved", name)

def step(fn):
    try: fn()
    except Exception as e: print("step failed:", e)

adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity"); time.sleep(8)
shot("onboarding_1")
step(lambda: (tap("Next"), shot("onboarding_2")))
step(lambda: (tap("Next"), shot("onboarding_3")))
step(lambda: (tap("Get started"), shot("setup")))

def setup():
    type_into("Clinic name", "Al Shifa Family Clinic")
    type_into("Full name", "Dr Ayesha Khan")
    type_into("Username", "ayesha")
    type_into("Password", "Clinic2026!")
    type_into("Confirm password", "Clinic2026!")
    shot("setup_filled")
    tap("Create clinic and sign in"); time.sleep(5)
    shot("dashboard")
step(setup)

def walk():
    adb("shell", "input", "swipe", "540", "700", "540", "1700", "300")
    for label, name in [("Patients", "patients"), ("Calendar", "calendar"), ("Analytics", "analytics"), ("More", "settings")]:
        if tap(label, scroll=0): shot(name)
    swipe_up(); shot("settings_security"); swipe_up(); shot("settings_theme")
step(walk)

def dark():
    if tap("Dark"):
        tap("Home", scroll=0); shot("dashboard_dark")
        tap("Patients", scroll=0); shot("patients_dark")
step(dark)

def register_patient():
    tap("Home", scroll=0)
    if tap("Add Patient", scroll=1):
        shot("patient_form")
step(register_patient)
