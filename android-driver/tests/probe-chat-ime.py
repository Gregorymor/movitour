#!/usr/bin/env python3
"""Run against an emulator with the candidate debug APK and test APK installed."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

APP = "com.movitour.driver"
LOGO = "Movitour · Transporte ejecutivo y turismo"
def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=30)
def nodes():
    # UiAutomator can return a null root while the test activity is starting.
    # Delete the previous dump so no assertion can pass on stale UI.
    path = "/sdcard/viper-chat-probe.xml"
    for attempt in range(5):
        try:
            adb("shell", "rm", "-f", path)
            adb("shell", "uiautomator", "dump", path)
            return list(ET.fromstring(adb("exec-out", "cat", path)).iter("node"))
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired, ET.ParseError):
            if attempt == 4:
                raise
            time.sleep(1)

def find(label):
    for _ in range(8):
        for node in nodes():
            if label in (node.get("text"), node.get("content-desc")):
                return tuple(map(int, re.findall(r"\d+", node.attrib["bounds"])))
        time.sleep(.4)
    raise AssertionError("Control oculto: " + label)
def tap(bounds):
    a, b, c, d = bounds
    adb("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2))
def shot(name):
    with open(name, "wb") as f:
        f.write(adb("exec-out", "screencap", "-p"))
def keyboard_visible():
    state = adb("shell", "dumpsys", "input_method").decode(errors="replace")
    return "mInputShown=true" in state or "mIsInputViewShown=true" in state

adb("shell", "am", "force-stop", APP)
adb("shell", "am", "instrument", "-e", "chat", "yes", APP + ".test/" + APP + ".MapProbe")
find("Inicio")
find("Solicitante de prueba")
find("Carrera TEST-CHAT")
find("Cliente pendiente de identificar")
find("Carrera TEST-PENDIENTE")
find("WhatsApp Despacho")
shot("chat-lista-nombre-voucher.png")
tap(find("Despacho"))
find("Solo tú y Despacho")
find("Recibido, gracias.")
top = find(LOGO)[1]
composer = find("Mensaje")
bottom_before = find("Enviar mensaje")[3]
assert find("Dictar mensaje")[2] <= find("Enviar mensaje")[0], "El micrófono debe ir antes de Enviar"
shot("chat-sin-teclado.png")
tap(composer)
adb("shell", "input", "text", "Mensaje%sde%sprueba")
assert keyboard_visible(), "El teclado virtual no se abrió en el emulador"
find("Mensaje de prueba")
assert abs(find(LOGO)[1] - top) <= 3, "El encabezado se desplazó al abrir el teclado"
find("Solo tú y Despacho")
assert find("Enviar mensaje")[3] < bottom_before, "El compositor no se elevó sobre el teclado"
shot("chat-con-teclado.png")
find("Dictar mensaje")
print("OK: logo, encabezado, borrador, Dictar mensaje y Enviar visibles con teclado; no se envió ningún mensaje.")
